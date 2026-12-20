package com.manga.agent.generation;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.agent.prompt.VisualPromptFormatter;
import com.manga.common.constant.AiProviderConstants;
import com.manga.common.enums.ModelCallTimeout;
import com.manga.dto.ProjectAssetContracts;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.entity.MangaProject;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.ai.MiniMaxEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.codec.json.Jackson2JsonDecoder;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/** 同步图片提交共用凭据快照校验、有界响应读取和失败归类。 */
@RequiredArgsConstructor
abstract class SynchronousImageProvider implements GenerationProvider {
    /** 同步 HTTP 生图在“不限制”模式下使用的安全单次等待上限。 */
    static final Duration UNLIMITED_SYNC_HTTP_TIMEOUT = Duration.ofHours(2);
    private final ImageGenerationConfigService imageConfigs;
    private final ExternalHttpClientFactory clients;
    private final GenerationProperties properties;
    private final ChangeSetCodec codec;
    private final ObjectMapper mapper;
    /** 可选项目仓储，用于在镜头独立生图提交前兜底锁定项目统一画风。 */
    private ProjectRepository projectRepository;

    @Autowired(required = false)
    void setProjectRepository(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    /** 当前同步 Images 接口没有可依赖的提交去重契约。 */
    @Override
    public boolean idempotentSubmission() { return false; }

    /** 使用审批时冻结参数发出一次 POST；网络、5xx 或协议异常一律保留未知责任。 */
    @Override
    public GenerationSubmission submit(GenerationJob job) {
        ResolvedAiProviderConfig config;
        try {
            config = imageConfigs.resolve(key(), job.getConfigId(), job.getUserId());
            GenerationConfigSnapshot frozen = codec.read(job.getConfigSnapshotJson(), GenerationConfigSnapshot.class);
            if (!frozen.equals(GenerationConfigSnapshot.from(config))) throw new GenerationException(GenerationError.AUTHENTICATION);
        } catch (GenerationException exception) { throw exception; }
        catch (RuntimeException exception) { throw new GenerationException(GenerationError.AUTHENTICATION); }
        ImageGenerationChange input = codec.read(job.getRequestJson(), ImageGenerationChange.class);
        if (input.provider() != key() || !Objects.equals(input.model(), config.defaultModel())) {
            throw new GenerationException(GenerationError.AUTHENTICATION);
        }
        ImageGenerationChange effectiveInput = applyShotProjectArtStyle(job, input);
        ImageRequest request = prepareRequest(job, effectiveInput);
        AiProviderProxySettings proxy = new AiProviderProxySettings(config.proxyType(), config.proxyHost(),
                Objects.requireNonNullElse(config.proxyPort(), 0), config.proxyUsername(), config.proxyPassword());
        String base = key() == GenerationProviderKey.MINIMAX
                ? MiniMaxEndpoint.v1BaseUrl(config.baseUrl()) : config.baseUrl().replaceAll("/+$", "");
        if (!base.endsWith("/v1")) base += "/v1";
        Duration requestTimeout = resolveRequestTimeout(config.callTimeout(), properties.httpTimeout());
        ImageResponse result;
        try {
            ObjectMapper boundedMapper = mapper.copy();
            boundedMapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                    .maxStringLength(properties.maxMediaBytes() * 2).build());
            result = clients.createBoundedWebClient(base, proxy.toExternalProxySettings(), requestTimeout,
                            properties.maxMediaBytes() * 2)
                    .mutate().codecs(configurer -> configurer.defaultCodecs().jackson2JsonDecoder(new Jackson2JsonDecoder(boundedMapper))).build()
                    .post().uri(request.path())
                    .header(HttpHeaders.AUTHORIZATION, AiProviderConstants.BEARER_PREFIX + config.apiKey())
                    .header(GenerationConstants.CLIENT_REQUEST_ID, job.getJobId())
                    .contentType(request.contentType())
                    .bodyValue(request.body())
                    .exchangeToMono(response -> {
                        int status = response.statusCode().value();
                        if (response.statusCode().is2xxSuccessful()) return response.bodyToMono(ImageResponse.class);
                        GenerationError error = switch (status) {
                            case 401, 403 -> GenerationError.AUTHENTICATION;
                            case 429 -> GenerationError.RATE_LIMIT;
                            case 400, 404, 422 -> GenerationError.REJECTED;
                            default -> GenerationError.SUBMISSION_UNKNOWN;
                        };
                        return response.bodyToMono(String.class)
                                .defaultIfEmpty("")
                                .onErrorReturn("")
                                .flatMap(body -> Mono.error(new GenerationException(error,
                                        GenerationErrorFormatter.fromHttpResponse(status, body))));
                    }).block(requestTimeout);
        } catch (GenerationException exception) { throw exception; }
        catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN,
                    GenerationErrorFormatter.fromThrowable(exception));
        }
        if (Objects.isNull(result) || Objects.isNull(result.data()) || result.data().size() != 1
                || Objects.isNull(result.data().getFirst())) {
            String detail = Objects.isNull(result)
                    ? "供应商返回空响应，未收到图片结果"
                    : GenerationErrorFormatter.fromProviderPayload("供应商未返回有效的图片结果",
                            result.message(), result.error());
            throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN, detail);
        }
        return new GenerationSubmission(null, toSnapshot(result.data().getFirst()));
    }

    /** 同步接口不支持查询；未知状态由人工核对，不通过另一个生成请求猜测。 */
    @Override
    public GenerationSnapshot query(GenerationJob job) { throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN); }

    /** 把已审批参数映射为具体供应商的请求体。 */
    protected abstract Object requestBody(ImageGenerationChange input);

    /** 默认沿用文生图，支持参考图的供应商可准备专用请求。 */
    protected ImageRequest prepareRequest(GenerationJob job, ImageGenerationChange input) {
        return new ImageRequest(GenerationConstants.IMAGE_PATH, MediaType.APPLICATION_JSON, requestBody(input));
    }

    /** 镜头独立生图（非资产图）提交前，按项目统一画风做语言一致的防漂移兜底锁定。 */
    private ImageGenerationChange applyShotProjectArtStyle(GenerationJob job, ImageGenerationChange input) {
        if (job.getTargetVisualId() != null || projectRepository == null
                || job.getProjectId() == null || job.getUserId() == null || !StringUtils.hasText(input.prompt())) {
            return input;
        }
        MangaProject project = projectRepository.findAccessibleById(job.getProjectId(), job.getUserId()).orElse(null);
        ProjectArtStyleResolver.ResolvedArtStyle style = ProjectArtStyleResolver.resolve(project);
        if (style == null) {
            return input;
        }
        String flattened = VisualPromptFormatter.toProviderPrompt(input.prompt());
        String base = StringUtils.hasText(flattened) ? flattened : input.prompt().strip();
        boolean chinese = VisualPromptFormatter.isLikelyChinese(base);
        ProjectArtStyleResolver.StyledImagePrompt styled =
                ProjectArtStyleResolver.applyToImagePrompt(base, null, style, false, chinese);
        String combined = StringUtils.hasText(styled.negativePrompt())
                ? styled.prompt() + (chinese ? "\n\n严格避免：" : ProjectAssetContracts.NEGATIVE_PROMPT_JOIN_PREFIX) + styled.negativePrompt()
                : styled.prompt();
        return new ImageGenerationChange(
                input.shotId(), input.provider(), input.configId(), input.model(),
                combined, input.width(), input.height(), input.configSnapshot());
    }

    /** 将单张响应转换为平台转存快照；默认仅接受 Base64，子类可补充受控官方下载兜底。 */
    protected GenerationSnapshot toSnapshot(ImageData item) {
        String base64 = stripDataUriPrefix(item.base64());
        if (Objects.isNull(base64) || base64.isBlank()) {
            throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN);
        }
        return new GenerationSnapshot(GenerationJobStatus.MATERIALIZING, null, base64, null);
    }

    /** 按模型配置的最大调用时限计算同步图片单次请求超时；未配置时沿用全局 httpTimeout。 */
    static Duration resolveRequestTimeout(ModelCallTimeout callTimeout, Duration fallback) {
        if (Objects.isNull(callTimeout)) return fallback;
        Duration configured = callTimeout.duration();
        return configured.isZero() || configured.isNegative() ? UNLIMITED_SYNC_HTTP_TIMEOUT : configured;
    }

    /** 剥离可能附带的 Data URI Base64 前缀，保证底层只落库纯 Base64 内容。 */
    protected static String stripDataUriPrefix(String value) {
        if (Objects.isNull(value)) return null;
        String trimmed = value.strip();
        if (trimmed.regionMatches(true, 0, "data:", 0, 5)) {
            int marker = trimmed.indexOf(";base64,");
            if (marker > 0) {
                return trimmed.substring(marker + ";base64,".length()).strip();
            }
        }
        return trimmed;
    }

    protected record ImageRequest(String path, MediaType contentType, Object body) {}

    /** 只提取媒体及可选错误摘要，忽略不需要的供应商字段。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ImageResponse(
            /** 单张结果列表。 */ List<ImageData> data,
            /** 供应商可选错误说明。 */ String message,
            /** 供应商可选错误对象或文本。 */ JsonNode error) { }
    /** 图片结果不暴露给公共接口。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    protected record ImageData(
            /** 有界 Base64 内容。 */ @JsonProperty("b64_json") String base64,
            /** 可选官方图片下载地址。 */ String url) { }
}
