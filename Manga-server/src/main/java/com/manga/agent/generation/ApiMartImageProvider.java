package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.agent.prompt.VisualPromptFormatter;
import com.manga.dto.ProjectAssetContracts;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.entity.GenerationMediaObject;
import com.manga.entity.MangaProject;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.ai.ApiMartEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.ProjectRepository;
import com.manga.service.MediaStorageService;
import com.manga.service.ProjectAssetService;
import com.manga.service.storage.GeneratedMediaFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * APIMart 异步生图协议适配器：
 * - 提交至 {@code POST /v1/images/generations}，支持文生图与最多 16 张参考图（通过 {@code /v1/uploads/images} 自动转公网 URL 后写入 {@code image_urls}）；
 * - 通过 {@code GET /v1/tasks/{task_id}?language=zh} 轮询异步进度；
 * - 成图后有界下载并归一化为 PNG 落盘。
 */
@Component
@Slf4j
public class ApiMartImageProvider implements GenerationProvider {

    /** GPT-Image 系列模型名称前缀（使用小写分辨率档位）。 */
    private static final String GPT_IMAGE_MODEL_PREFIX = "gpt-image";

    /** 图片配置校验与凭据解析服务。 */
    private final ImageGenerationConfigService imageConfigs;
    /** 出站 HTTP 有界客户端工厂。 */
    private final ExternalHttpClientFactory clients;
    /** 媒体生成治理参数。 */
    private final GenerationProperties properties;
    /** 冻结提案与配置快照编解码器。 */
    private final ChangeSetCodec codec;
    /** 资产参考图元数据查询服务。 */
    private final ProjectAssetService assets;
    /** 站内媒体读写服务。 */
    private final MediaStorageService storage;
    /** APIMart 官方参考素材上传客户端。 */
    private final ApiMartMediaUploadClient uploadClient;
    /** 可选项目仓储，用于为镜头独立生图注入项目统一画风防漂移约束。 */
    private ProjectRepository projectRepository;

    /** 注入 APIMart 异步图片提交、轮询、下载与参考图上传所需依赖。 */
    public ApiMartImageProvider(
            ImageGenerationConfigService imageConfigs,
            ExternalHttpClientFactory clients,
            GenerationProperties properties,
            ChangeSetCodec codec,
            ProjectAssetService assets,
            MediaStorageService storage,
            ApiMartMediaUploadClient uploadClient) {
        this.imageConfigs = imageConfigs;
        this.clients = clients;
        this.properties = properties;
        this.codec = codec;
        this.assets = assets;
        this.storage = storage;
        this.uploadClient = uploadClient;
    }

    /** 注入项目仓储以在独立镜头生图时兜底锁定项目画风。 */
    @Autowired(required = false)
    void setProjectRepository(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    /** 注册 APIMart 图片路由。 */
    @Override
    public GenerationProviderKey key() {
        return GenerationProviderKey.APIMART;
    }

    /** 异步生成接口不支持平台 jobId 幂等重提。 */
    @Override
    public boolean idempotentSubmission() {
        return false;
    }

    /** 统一归一化为 PNG 格式交由平台落盘与预览。 */
    @Override
    public GeneratedMediaFormat format() {
        return GeneratedMediaFormat.PNG;
    }

    /** 提交异步生图任务；若关联参考图，先上传至 APIMart 获取公网地址后随 image_urls 提交。 */
    @Override
    public GenerationSubmission submit(GenerationJob job) {
        ResolvedAiProviderConfig config = resolve(job);
        ImageGenerationChange input = codec.read(job.getRequestJson(), ImageGenerationChange.class);
        if (input.provider() != key() || !Objects.equals(input.model(), config.defaultModel())) {
            throw new GenerationException(GenerationError.AUTHENTICATION);
        }
        ImageGenerationSize size = ImageGenerationSize.require(key(), input.width(), input.height());
        String effectivePrompt = resolveEffectivePrompt(job, input.prompt());
        List<String> referenceUrls = resolveAndUploadReferences(job, config);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", input.model());
        body.put("prompt", effectivePrompt);
        body.put("size", size.apiMartRatio());
        body.put("resolution", resolveResolutionTier(input.model()));
        body.put("n", ApiMartConstants.DEFAULT_IMAGE_COUNT);
        if (!referenceUrls.isEmpty()) {
            body.put("image_urls", referenceUrls);
        }

        JsonNode response = exchange(
                apiClient(config).post().uri(ApiMartConstants.IMAGE_CREATE_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(body),
                job.getJobId(),
                true);
        String taskId = ApiMartTaskParser.extractSubmittedTaskId(response, "图片");
        return new GenerationSubmission(taskId, new GenerationSnapshot(GenerationJobStatus.SUBMITTED, null, null, null));
    }

    /** 轮询 APIMart 统一任务接口获取异步生图进度与成图地址。 */
    @Override
    public GenerationSnapshot query(GenerationJob job) {
        ResolvedAiProviderConfig config = resolve(job);
        if (job.getProviderJobId() == null || !ApiMartConstants.TASK_ID_PATTERN.matcher(job.getProviderJobId()).matches()) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        JsonNode response = exchange(
                apiClient(config).get().uri(builder -> builder.path(ApiMartConstants.TASK_QUERY_PATH)
                        .queryParam(ApiMartConstants.QUERY_LANGUAGE_PARAM, ApiMartConstants.QUERY_LANGUAGE_ZH)
                        .build(job.getProviderJobId())),
                job.getJobId(),
                false);
        return ApiMartTaskParser.parseTaskSnapshot(response, job.getStatus(), false, "图片");
    }

    /** 无鉴权头有界下载成图并归一化为合法 PNG 字节，失效链接直接收敛为终态失败。 */
    @Override
    public byte[] download(GenerationJob job) {
        URI uri = ApiMartTaskParser.validateHttpUrl(job.getResultUrl(), GenerationError.PROTOCOL, "APIMart 图片下载地址无效");
        ResolvedAiProviderConfig config = resolve(job);
        AiProviderProxySettings proxy = proxySettings(config);
        byte[] bytes;
        try {
            bytes = clients.createBoundedWebClient(
                            ApiMartEndpoint.rootBaseUrl(config.baseUrl()),
                            proxy.toExternalProxySettings(),
                            properties.httpTimeout(),
                            properties.maxMediaBytes())
                    .get().uri(uri)
                    .exchangeToMono(response -> {
                        int status = response.statusCode().value();
                        if (response.statusCode().is2xxSuccessful()) {
                            return response.bodyToMono(byte[].class);
                        }
                        GenerationError error = switch (status) {
                            case 400, 401, 403, 404, 410 -> GenerationError.RESULT_EXPIRED;
                            default -> GenerationError.STORAGE;
                        };
                        log.warn("APIMart image download failed jobId={} httpStatus={} error={}",
                                job.getJobId(), status, error.code());
                        String detail = error == GenerationError.RESULT_EXPIRED
                                ? "APIMart 返回的图片链接已失效（HTTP " + status + "），请重新发起生成"
                                : GenerationErrorFormatter.fromHttpResponse(status, "");
                        return response.releaseBody().then(Mono.error(new GenerationException(error, detail)));
                    })
                    .block(properties.httpTimeout());
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            GenerationError error = isPayloadLimitExceeded(exception)
                    ? GenerationError.PROTOCOL : GenerationError.STORAGE;
            log.warn("APIMart image download interrupted jobId={} exceptionType={} error={}",
                    job.getJobId(), exception.getClass().getSimpleName(), error.code());
            throw new GenerationException(error, GenerationErrorFormatter.fromThrowable(exception));
        }
        return normalizeImageBytesToPng(bytes);
    }

    /** 读取资产参考图并通过 APIMart 上传接口换取公网 URL，自动对相同对象去重。 */
    private List<String> resolveAndUploadReferences(GenerationJob job, ResolvedAiProviderConfig config) {
        if (job.getTargetVisualId() == null) {
            return List.of();
        }
        List<GenerationMediaObject> references;
        try {
            references = assets.currentReferenceMedia(job.getProjectId(), job.getTargetVisualId());
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE, "无法读取已关联的参考图片");
        }
        if (references.isEmpty()) {
            return List.of();
        }
        if (references.size() > ApiMartConstants.MAX_IMAGE_REFERENCES) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    "APIMart 图片参考数量超过上限（最多 " + ApiMartConstants.MAX_IMAGE_REFERENCES + " 张）");
        }
        WebClient uploader = uploadClient.createUploadClient(config);
        Map<String, String> uploadedCache = new LinkedHashMap<>();
        List<String> urls = new ArrayList<>(references.size());
        for (GenerationMediaObject reference : references) {
            String dedupKey = reference.getObjectName() != null ? reference.getObjectName() : String.valueOf(reference.getId());
            String publicUrl = uploadedCache.computeIfAbsent(dedupKey, ignored -> uploadSingleReference(uploader, reference, job.getJobId()));
            urls.add(publicUrl);
        }
        return List.copyOf(urls);
    }

    /** 读取单张站内参考图字节并上传至 APIMart 文件服务。 */
    private String uploadSingleReference(WebClient uploader, GenerationMediaObject reference, String jobId) {
        byte[] bytes;
        try {
            bytes = storage.readGeneratedBytes(reference.reference(), ApiMartConstants.MAX_UPLOAD_IMAGE_BYTES);
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE, "无法读取已关联的参考图片文件");
        }
        String filename = (reference.getObjectName() == null || reference.getObjectName().isBlank())
                ? "reference.png"
                : reference.getObjectName() + ".png";
        MediaType contentType = reference.getMediaFormat() != null
                ? MediaType.parseMediaType(reference.getMediaFormat().mimeType())
                : MediaType.IMAGE_PNG;
        return uploadClient.uploadImageBytes(uploader, bytes, filename, contentType, jobId);
    }

    /** 校验冻结配置快照并解析运行时凭据。 */
    private ResolvedAiProviderConfig resolve(GenerationJob job) {
        try {
            ResolvedAiProviderConfig resolved = imageConfigs.resolve(key(), job.getConfigId(), job.getUserId());
            GenerationConfigSnapshot frozen = codec.read(job.getConfigSnapshotJson(), GenerationConfigSnapshot.class);
            if (!frozen.equals(GenerationConfigSnapshot.from(resolved))) {
                throw new GenerationException(GenerationError.AUTHENTICATION);
            }
            return resolved;
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.AUTHENTICATION);
        }
    }

    /** 构造携带 Bearer 鉴权头的 APIMart 轻量 JSON API 客户端。 */
    private WebClient apiClient(ResolvedAiProviderConfig config) {
        return clients.createBoundedWebClient(
                        ApiMartEndpoint.rootBaseUrl(config.baseUrl()),
                        proxySettings(config).toExternalProxySettings(),
                        ApiMartConstants.API_TIMEOUT,
                        ApiMartConstants.API_RESPONSE_LIMIT_BYTES)
                .mutate()
                .defaultHeaders(headers -> headers.setBearerAuth(config.apiKey()))
                .build();
    }

    /** 执行提交或查询请求并统一映射 HTTP 故障与脱敏错误信息。 */
    private JsonNode exchange(WebClient.RequestHeadersSpec<?> request, String jobId, boolean submitting) {
        String action = submitting ? "submit" : "query";
        GenerationError fallback = submitting ? GenerationError.SUBMISSION_UNKNOWN : GenerationError.TRANSIENT;
        try {
            JsonNode value = request.exchangeToMono(response -> {
                int status = response.statusCode().value();
                if (response.statusCode().is2xxSuccessful()) {
                    return response.bodyToMono(JsonNode.class);
                }
                GenerationError error = switch (status) {
                    case 401, 403 -> GenerationError.AUTHENTICATION;
                    case 429 -> GenerationError.RATE_LIMIT;
                    case 400, 404, 422 -> submitting ? GenerationError.REJECTED : fallback;
                    default -> fallback;
                };
                log.warn("APIMart image {} failed jobId={} httpStatus={} error={}", action, jobId, status, error.code());
                return response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .onErrorReturn("")
                        .flatMap(body -> Mono.error(new GenerationException(error,
                                GenerationErrorFormatter.fromHttpResponse(status, body))));
            }).block(ApiMartConstants.API_TIMEOUT);
            if (value != null) {
                return value;
            }
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("APIMart image {} interrupted jobId={} exceptionType={} error={}",
                    action, jobId, exception.getClass().getSimpleName(), fallback.code());
            throw new GenerationException(fallback, GenerationErrorFormatter.fromThrowable(exception));
        }
        throw new GenerationException(fallback, "APIMart 返回空响应，未收到有效图片任务结果");
    }

    /** 独立镜头生图（非资产图）提交前按项目统一画风做语言一致的防漂移兜底锁定。 */
    private String resolveEffectivePrompt(GenerationJob job, String rawPrompt) {
        if (job.getTargetVisualId() != null || projectRepository == null
                || job.getProjectId() == null || job.getUserId() == null || !StringUtils.hasText(rawPrompt)) {
            return rawPrompt;
        }
        MangaProject project = projectRepository.findAccessibleById(job.getProjectId(), job.getUserId()).orElse(null);
        ProjectArtStyleResolver.ResolvedArtStyle style = ProjectArtStyleResolver.resolve(project);
        if (style == null) {
            return rawPrompt;
        }
        String flattened = VisualPromptFormatter.toProviderPrompt(rawPrompt);
        String base = StringUtils.hasText(flattened) ? flattened : rawPrompt.strip();
        boolean chinese = VisualPromptFormatter.isLikelyChinese(base);
        ProjectArtStyleResolver.StyledImagePrompt styled =
                ProjectArtStyleResolver.applyToImagePrompt(base, null, style, false, chinese);
        return StringUtils.hasText(styled.negativePrompt())
                ? styled.prompt() + (chinese ? "\n\n严格避免：" : ProjectAssetContracts.NEGATIVE_PROMPT_JOIN_PREFIX) + styled.negativePrompt()
                : styled.prompt();
    }

    /** 按模型家族选择 APIMart 接受的分辨率档位大小写。 */
    private String resolveResolutionTier(String model) {
        if (model != null && model.toLowerCase(Locale.ROOT).startsWith(GPT_IMAGE_MODEL_PREFIX)) {
            return ApiMartConstants.GPT_IMAGE_RESOLUTION;
        }
        return ApiMartConstants.DEFAULT_IMAGE_RESOLUTION;
    }

    /** 校验下载的图片字节，若为 JPEG 则转码为 PNG 以符合平台统一存储格式。 */
    private byte[] normalizeImageBytesToPng(byte[] rawBytes) {
        GeneratedImageValidator.DecodedImage decoded = GeneratedImageValidator.decode(
                rawBytes, properties.maxMediaBytes(), ApiMartConstants.SUPPORTED_DOWNLOAD_IMAGE_FORMATS);
        try {
            if (GenerationConstants.FORMAT.equalsIgnoreCase(decoded.format())) {
                return rawBytes;
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!ImageIO.write(decoded.image(), GenerationConstants.FORMAT, output)) {
                throw new GenerationException(GenerationError.PROTOCOL);
            }
            return GeneratedImageValidator.requireByteSize(output.toByteArray(), properties.maxMediaBytes());
        } catch (IOException exception) {
            throw new GenerationException(GenerationError.PROTOCOL);
        } finally {
            decoded.image().flush();
        }
    }

    /** 判断下载异常链是否由响应体积超过缓冲区上限触发。 */
    private boolean isPayloadLimitExceeded(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof DataBufferLimitException) {
                return true;
            }
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return false;
    }

    /** 构造用户出站代理配置对象。 */
    private AiProviderProxySettings proxySettings(ResolvedAiProviderConfig config) {
        return new AiProviderProxySettings(
                config.proxyType(),
                config.proxyHost(),
                Objects.requireNonNullElse(config.proxyPort(), 0),
                config.proxyUsername(),
                config.proxyPassword());
    }
}
