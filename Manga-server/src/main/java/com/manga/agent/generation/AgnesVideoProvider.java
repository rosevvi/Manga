package com.manga.agent.generation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.prompt.VisualPromptFormatter;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.integration.ai.AgnesEndpoint;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.MediaStorageService;
import com.manga.service.storage.GeneratedMediaFormat;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/** Agnes 视频协议适配。生成提交只发一次，状态查询及结果下载可以重试。 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AgnesVideoProvider implements GenerationProvider {
    private static final String CREATE_PATH = "/v1/videos";
    private static final String QUERY_PATH = "/agnesapi";
    private static final int RESPONSE_LIMIT = 64 * 1024;
    private static final int MAX_LOCAL_IMAGE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_LOCAL_AUDIO_BYTES = 15 * 1024 * 1024;
    private static final int MAX_LOCAL_MEDIA_TOTAL_BYTES = 32 * 1024 * 1024;
    private static final Duration API_TIMEOUT = Duration.ofSeconds(90);
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final int MP4_FILE_TYPE_BOX = 0x66747970;

    private final VideoGenerationConfigService videoConfigs;
    private final ExternalHttpClientFactory clients;
    private final GenerationProperties properties;
    private final ChangeSetCodec codec;
    private final MediaStorageService mediaStorage;

    /** 注册 Agnes 视频路由。 */
    @Override
    public GenerationProviderKey key() { return GenerationProviderKey.AGNES; }

    /** 只接收已批准的视频作业。 */
    @Override
    public ChangeSetKind mediaKind() { return ChangeSetKind.VIDEO_GENERATION; }

    /** Agnes 返回 MP4 文件。 */
    @Override
    public GeneratedMediaFormat format() { return GeneratedMediaFormat.MP4; }

    /** Agnes 未声明幂等提交。超时后由作业进入人工核对。 */
    @Override
    public boolean idempotentSubmission() { return false; }

    /** 提交已审批的参数（含文生/首尾帧/多模态参考），只记录 video_id 作为轮询标识。 */
    @Override
    public GenerationSubmission submit(GenerationJob job) {
        ResolvedAiProviderConfig config = resolve(job);
        var input = codec.read(job.getRequestJson(), VideoGenerationChange.class);
        if (!input.model().equals(config.defaultModel())) throw new GenerationException(GenerationError.AUTHENTICATION);
        VideoRequest request = buildVideoRequest(input, job.getUserId());
        VideoResponse response = exchange(client(config).post().uri(CREATE_PATH)
                .contentType(MediaType.APPLICATION_JSON).bodyValue(request), job.getJobId(), true);
        if (response.videoId() == null || !VIDEO_ID.matcher(response.videoId()).matches()) {
            log.warn("Agnes video submit invalid videoId jobId={} videoIdPresent={} videoIdLength={} status={}",
                    job.getJobId(), response.videoId() != null,
                    response.videoId() == null ? 0 : response.videoId().length(), safeStatus(response.status()));
            String detail = GenerationErrorFormatter.fromProviderPayload("供应商未返回有效的 video_id",
                    response.message(), response.error());
            throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN, detail);
        }
        return new GenerationSubmission(response.videoId(), snapshot(response, job.getStatus()));
    }

    /** 用冻结模型及供应商视频 ID 读取事实，忽略供应商内部进度字段。 */
    @Override
    public GenerationSnapshot query(GenerationJob job) {
        ResolvedAiProviderConfig config = resolve(job);
        var input = codec.read(job.getRequestJson(), VideoGenerationChange.class);
        if (job.getProviderJobId() == null || !VIDEO_ID.matcher(job.getProviderJobId()).matches()) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        VideoResponse response = exchange(client(config).get().uri(builder -> builder.path(QUERY_PATH)
                .queryParam("video_id", job.getProviderJobId()).queryParam("model_name", input.model()).build()),
                job.getJobId(), false);
        return snapshot(response, job.getStatus());
    }

    /** 文档未承诺远端取消，本地只撤销产物发布。 */
    @Override
    public void cancel(GenerationJob job) { }

    /** 有界下载媒体产物，不发送 API Key、不重定向，并校验 MP4 容器标识。 */
    @Override
    public byte[] download(GenerationJob job) {
        URI uri = resultUri(job.getResultUrl());
        ResolvedAiProviderConfig config = resolve(job);
        byte[] bytes;
        try {
            bytes = clients.createBoundedWebClient(AgnesEndpoint.rootBaseUrl(config.baseUrl()),
                            proxy(config).toExternalProxySettings(), properties.httpTimeout(), properties.maxMediaBytes())
                    .get().uri(uri).retrieve().bodyToMono(byte[].class).block(properties.httpTimeout());
        } catch (WebClientResponseException exception) {
            int status = exception.getStatusCode().value();
            log.warn("Agnes video download failed jobId={} httpStatus={} error={}",
                    job.getJobId(), status, GenerationError.STORAGE.code());
            throw new GenerationException(GenerationError.STORAGE, GenerationErrorFormatter.fromHttpResponse(status, ""));
        } catch (RuntimeException exception) {
            log.warn("Agnes video download failed jobId={} exceptionType={} causeType={} error={}",
                    job.getJobId(), exception.getClass().getSimpleName(), rootCauseType(exception), GenerationError.STORAGE.code());
            throw new GenerationException(GenerationError.STORAGE, GenerationErrorFormatter.fromThrowable(exception));
        }
        if (bytes == null || bytes.length < 16 || ByteBuffer.wrap(bytes).getInt(4) != MP4_FILE_TYPE_BOX) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        return bytes;
    }

    /** 校验视频结果下载地址为合法的 HTTP/HTTPS 地址（不含凭据和锚点），下载后继续校验 MP4 容器头。 */
    static URI resultUri(String value) {
        if (value == null || value.isBlank() || value.length() > 4096) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        try {
            URI uri = URI.create(value.strip());
            boolean supportedScheme = "http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme());
            if (supportedScheme && uri.getHost() != null && !uri.getHost().isBlank()
                    && uri.getRawUserInfo() == null && uri.getRawFragment() == null) {
                return uri;
            }
            log.warn("Agnes video result URL rejected scheme={} hostPresent={} port={}",
                    uri.getScheme(), uri.getHost() != null && !uri.getHost().isBlank(), uri.getPort());
        } catch (IllegalArgumentException exception) {
            log.warn("Agnes video result URL malformed exceptionType={}", exception.getClass().getSimpleName());
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        throw new GenerationException(GenerationError.PROTOCOL);
    }

    /** 只采用已知状态，排队报告不能使运行中的平台作业倒退。 */
    static GenerationSnapshot snapshot(VideoResponse result, GenerationJobStatus current) {
        Integer progress = result.progress();
        return switch (Objects.toString(result.status(), "")) {
            case "queued", "pending", "submitted" -> new GenerationSnapshot(
                    current == GenerationJobStatus.RUNNING ? current : GenerationJobStatus.SUBMITTED, progress, null, null);
            case "in_progress", "processing", "running" -> new GenerationSnapshot(GenerationJobStatus.RUNNING, progress, null, null);
            case "completed", "succeeded" -> new GenerationSnapshot(GenerationJobStatus.MATERIALIZING, progress, null, null,
                    resultUri(result.url()).toString());
            case "failed" -> new GenerationSnapshot(GenerationJobStatus.FAILED, progress, null, GenerationError.FAILED, null,
                    GenerationErrorFormatter.fromProviderPayload("供应商视频生成失败", result.message(), result.error()));
            case "cancelled", "canceled" -> new GenerationSnapshot(GenerationJobStatus.CANCELLED, progress, null, null);
            default -> {
                log.warn("Agnes video unknown status status={}", safeStatus(result.status()));
                throw new GenerationException(GenerationError.PROTOCOL,
                        "供应商返回未知视频任务状态：" + safeStatus(result.status()));
            }
        };
    }

    /** 校验供应商端点未变，凭据允许正常轮换。 */
    private ResolvedAiProviderConfig resolve(GenerationJob job) {
        try {
            var resolved = videoConfigs.resolve(job.getConfigId(), job.getUserId());
            if (GenerationConfigSnapshot.from(resolved).equals(codec.read(job.getConfigSnapshotJson(),
                    GenerationConfigSnapshot.class))) return resolved;
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.AUTHENTICATION);
        }
        throw new GenerationException(GenerationError.AUTHENTICATION);
    }

    /** 使用当前配置对应的网关地址发送认证请求，不向媒体下载传递认证头。 */
    private WebClient client(ResolvedAiProviderConfig config) {
        return clients.createBoundedWebClient(AgnesEndpoint.rootBaseUrl(config.baseUrl()),
                        proxy(config).toExternalProxySettings(), API_TIMEOUT, RESPONSE_LIMIT)
                .mutate().defaultHeaders(headers -> headers.setBearerAuth(config.apiKey())).build();
    }

    /** 复用该用户保存的出站代理配置。 */
    private AiProviderProxySettings proxy(ResolvedAiProviderConfig config) {
        return new AiProviderProxySettings(config.proxyType(), config.proxyHost(),
                Objects.requireNonNullElse(config.proxyPort(), 0), config.proxyUsername(), config.proxyPassword());
    }

    /** 提交或查询失败时提取脱敏后的供应商原因，不再静默吞掉具体错误。 */
    private VideoResponse exchange(WebClient.RequestHeadersSpec<?> request, String jobId, boolean submitting) {
        String action = submitting ? "submit" : "query";
        GenerationError fallback = submitting ? GenerationError.SUBMISSION_UNKNOWN : GenerationError.TRANSIENT;
        try {
            VideoResponse value = request.exchangeToMono(response -> {
                int status = response.statusCode().value();
                if (response.statusCode().is2xxSuccessful()) return response.bodyToMono(VideoResponse.class);
                GenerationError error = switch (status) {
                    case 401, 403 -> GenerationError.AUTHENTICATION;
                    case 429 -> GenerationError.RATE_LIMIT;
                    case 400, 404, 422 -> submitting ? GenerationError.REJECTED : fallback;
                    default -> fallback;
                };
                log.warn("Agnes video {} failed jobId={} httpStatus={} error={}", action, jobId, status, error.code());
                return response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .onErrorReturn("")
                        .flatMap(body -> Mono.error(new GenerationException(error,
                                GenerationErrorFormatter.fromHttpResponse(status, body))));
            }).block(API_TIMEOUT);
            if (value != null) return value;
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("Agnes video {} failed jobId={} exceptionType={} causeType={} error={}",
                    action, jobId, exception.getClass().getSimpleName(), rootCauseType(exception), fallback.code());
            throw new GenerationException(fallback, GenerationErrorFormatter.fromThrowable(exception));
        }
        log.warn("Agnes video {} returned empty body jobId={} error={}", action, jobId, fallback.code());
        throw new GenerationException(fallback, "供应商返回空响应，未收到有效任务结果");
    }

    private static String rootCauseType(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getClass().getSimpleName();
    }

    private static String safeStatus(String status) {
        if (status == null) return "null";
        return status.length() <= 32 ? status : status.substring(0, 32);
    }

    /** 按生成模式拼装 Agnes 出站请求，并在提交前解析本地媒体或刷新 OSS 签名地址。 */
    private VideoRequest buildVideoRequest(VideoGenerationChange input, long userId) {
        VideoGenerationMode mode = input.resolvedMode();
        int[] remainingLocalBytes = { MAX_LOCAL_MEDIA_TOTAL_BYTES };
        String firstFrame = null;
        String lastFrame = null;
        List<String> images = null;
        List<String> audios = null;
        if (mode == VideoGenerationMode.KEYFRAME) {
            firstFrame = resolveMediaInput(input.firstFrameImage(), userId, false, remainingLocalBytes);
            lastFrame = resolveMediaInput(input.lastFrameImage(), userId, false, remainingLocalBytes);
        } else if (mode == VideoGenerationMode.REFERENCE) {
            images = resolveMediaList(input.referenceImages(), userId, false, remainingLocalBytes);
            audios = resolveMediaList(input.referenceAudios(), userId, true, remainingLocalBytes);
        }
        String compiledPrompt = VisualPromptFormatter.toVideoProviderPrompt(input.prompt());
        return new VideoRequest(
                input.model(),
                compiledPrompt.isBlank() ? input.prompt() : compiledPrompt,
                mode.apiValue(),
                Integer.toString(input.seconds()),
                AgnesVideoModel.SIZE,
                input.aspectRatio(),
                firstFrame,
                lastFrame,
                images,
                audios);
    }

    private List<String> resolveMediaList(List<String> references, long userId, boolean audio, int[] remainingLocalBytes) {
        if (references == null || references.isEmpty()) {
            return null;
        }
        List<String> resolved = new ArrayList<>(references.size());
        for (String reference : references) {
            String item = resolveMediaInput(reference, userId, audio, remainingLocalBytes);
            if (item != null) {
                resolved.add(item);
            }
        }
        return resolved.isEmpty() ? null : List.copyOf(resolved);
    }

    private String resolveMediaInput(String reference, long userId, boolean audio, int[] remainingLocalBytes) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        int perFileCap = audio ? MAX_LOCAL_AUDIO_BYTES : MAX_LOCAL_IMAGE_BYTES;
        int limit = Math.min(perFileCap, remainingLocalBytes[0]);
        if (limit <= 0) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    "本次视频提交的本地参考素材总大小超限（上限 32MB），请精简后重试");
        }
        if (mediaStorage == null) {
            if (reference.startsWith("/")) {
                throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE, "参考素材存储服务不可用");
            }
            return reference;
        }
        try {
            var resolved = mediaStorage.resolveExternalMediaForProvider(reference, userId, audio, limit);
            remainingLocalBytes[0] -= resolved.localBytes();
            if (remainingLocalBytes[0] < 0) {
                throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                        "本次视频提交的本地参考素材总大小超限（上限 32MB），请精简后重试");
            }
            return resolved.value();
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("Agnes video reference media unavailable audio={} exceptionType={}",
                    audio, exception.getClass().getSimpleName());
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    audio ? "参考音频无法读取或超过大小限制，请重新上传后重试" : "参考图片无法读取或超过大小限制，请重新选择后重试");
        }
    }

    /** 出站 JSON 只包含当前模式允许的生成参数，null 字段自动省略避免触发模式互斥校验。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record VideoRequest(
            /** 模型。 */ String model,
            /** 用户审批过的提示词。 */ String prompt,
            /** 生成模式（text / keyframe / reference）。 */ String mode,
            /** 字符串表示的输出秒数。 */ String seconds,
            /** 输出分辨率。 */ String size,
            /** 输出画幅。 */ @JsonProperty("aspect_ratio") String aspectRatio,
            /** 首帧图（仅 keyframe 模式）。 */ @JsonProperty("first_frame") String firstFrame,
            /** 尾帧图（仅 keyframe 模式）。 */ @JsonProperty("last_frame") String lastFrame,
            /** 普通参考图列表（仅 reference 模式）。 */ List<String> images,
            /** 参考音频列表（仅 reference 模式）。 */ List<String> audios) { }

    /** Agnes 提交和状态查询所需的最小响应。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record VideoResponse(
            /** 查询标识。 */ @JsonProperty("video_id") String videoId,
            /** 对外状态。 */ String status,
            /** 对外进度。 */ Integer progress,
            /** 完成后的下载地址。 */ String url,
            /** 供应商可选错误说明。 */ String message,
            /** 供应商可选错误对象或文本。 */ JsonNode error) { }
}
