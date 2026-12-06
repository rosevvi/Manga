package com.manga.agent.generation;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.entity.GenerationMediaObject;
import com.manga.integration.ai.AgnesEndpoint;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.MediaStorageService;
import com.manga.service.ProjectAssetService;
import com.manga.service.storage.GeneratedMediaFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Agnes 同步生图协议：
 * - 纯文生图继续提交 {@code size + ratio + return_base64=true}；
 * - 关联参考图时按 Agnes 官方图生图 / 多图融合契约，通过 {@code extra_body.image}（Data URI Base64 数组）与
 *   {@code extra_body.response_format="b64_json"} 提交至 {@code /v1/images/generations}，并兼容受控官方图片 URL 兜底下载。
 */
@Component
@Slf4j
public class AgnesImageProvider extends SynchronousImageProvider {
    /** 当前开放尺寸均为原生 1K。 */
    private static final String SIZE_TIER = "1K";
    /** Agnes 图生图 / 多图融合要求的 Data URI PNG 前缀。 */
    private static final String PNG_DATA_URI_PREFIX = "data:" + GeneratedMediaFormat.PNG.mimeType() + ";base64,";
    /** Agnes 图生图响应 Base64 协议值。 */
    private static final String BASE64_RESPONSE_FORMAT = "b64_json";
    /** 允许兜底下载的 Agnes 官方产物域名白名单。 */
    private static final Set<String> RESULT_HOSTS = Set.of("platform-outputs.agnes-ai.space", "apihub.agnes-ai.com");
    /** Agnes 官方文档示例使用的 Google Cloud Storage 共享域名与专用存储桶前缀。 */
    private static final String GCS_HOST = "storage.googleapis.com";
    private static final String AGNES_GCS_BUCKET_PREFIX = "/agnes-aigc/";
    /** Agnes 适配器允许接收的原始图片格式（PNG 透传，JPEG 转码为 PNG）。 */
    private static final Set<String> SUPPORTED_IMAGE_FORMATS =
            Set.of(GenerationConstants.FORMAT.toLowerCase(Locale.ROOT), "jpeg", "jpg");

    private final ImageGenerationConfigService imageConfigs;
    private final ExternalHttpClientFactory clients;
    private final GenerationProperties properties;
    private final ChangeSetCodec codec;
    private final ProjectAssetService assets;
    private final MediaStorageService storage;

    /** 注入完整的图片提交与参考图读取依赖。 */
    public AgnesImageProvider(
            ImageGenerationConfigService imageConfigs,
            ExternalHttpClientFactory clients,
            GenerationProperties properties,
            ChangeSetCodec codec,
            ObjectMapper mapper,
            ProjectAssetService assets,
            MediaStorageService storage) {
        super(imageConfigs, clients, properties, codec, mapper);
        this.imageConfigs = imageConfigs;
        this.clients = clients;
        this.properties = properties;
        this.codec = codec;
        this.assets = assets;
        this.storage = storage;
    }

    /** 注册 Agnes 图片路由。 */
    @Override
    public GenerationProviderKey key() { return GenerationProviderKey.AGNES; }

    /** 文生图返回 Base64，交给已有的 PNG 校验及产物转存流程。 */
    @Override
    protected Object requestBody(ImageGenerationChange input) {
        ImageGenerationSize size = ImageGenerationSize.require(key(), input.width(), input.height());
        return new Request(input.model(), input.prompt(), SIZE_TIER, size.agnesRatio(), true);
    }

    /** 资产图片关联参考图时，读取最新已登记参考图并编码为 Data URI 数组放入 extra_body.image。 */
    @Override
    protected ImageRequest prepareRequest(GenerationJob job, ImageGenerationChange input) {
        if (job.getTargetVisualId() == null) {
            return super.prepareRequest(job, input);
        }
        List<GenerationMediaObject> references;
        try {
            references = assets.currentReferenceMedia(job.getProjectId(), job.getTargetVisualId());
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE);
        }
        if (references.isEmpty()) {
            return super.prepareRequest(job, input);
        }
        if (!imageConfigs.supportsReferences(input.provider(), input.configSnapshot())) {
            throw new GenerationException(GenerationError.REFERENCES_UNSUPPORTED);
        }
        List<String> encodedImages = new ArrayList<>(references.size());
        int remaining = properties.maxMediaBytes();
        try {
            for (GenerationMediaObject reference : references) {
                if (remaining <= 0) {
                    throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE);
                }
                byte[] bytes = storage.readGeneratedBytes(reference.reference(), remaining);
                remaining -= bytes.length;
                encodedImages.add(PNG_DATA_URI_PREFIX + Base64.getEncoder().encodeToString(bytes));
            }
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE);
        }
        ImageGenerationSize size = ImageGenerationSize.require(key(), input.width(), input.height());
        var body = new ReferenceRequest(
                input.model(),
                input.prompt(),
                SIZE_TIER,
                size.agnesRatio(),
                new ReferenceExtraBody(List.copyOf(encodedImages), BASE64_RESPONSE_FORMAT));
        return new ImageRequest(GenerationConstants.IMAGE_PATH, MediaType.APPLICATION_JSON, body);
    }

    /** 优先接收 Base64（若上游图生图返回 JPEG 则就地归一化为 PNG），无 Base64 时允许白名单官方地址转存兜底。 */
    @Override
    protected GenerationSnapshot toSnapshot(ImageData item) {
        String base64 = stripDataUriPrefix(item.base64());
        if (Objects.nonNull(base64) && !base64.isBlank()) {
            String normalized = normalizeJpegBase64ToPngIfNeeded(base64);
            return new GenerationSnapshot(GenerationJobStatus.MATERIALIZING, null, normalized, null);
        }
        if (Objects.nonNull(item.url()) && !item.url().isBlank()) {
            URI trusted = resultUri(item.url());
            return new GenerationSnapshot(GenerationJobStatus.MATERIALIZING, null, null, null, trusted.toString());
        }
        throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN);
    }

    /** 当上游仅返回白名单官方图片链接时，有界下载（不携带鉴权头）并确保输出为合法 PNG；明确失效链接立即终态失败。 */
    @Override
    public byte[] download(GenerationJob job) {
        URI uri = resultUri(job.getResultUrl());
        ResolvedAiProviderConfig config = resolve(job);
        AiProviderProxySettings proxy = new AiProviderProxySettings(config.proxyType(), config.proxyHost(),
                Objects.requireNonNullElse(config.proxyPort(), 0), config.proxyUsername(), config.proxyPassword());
        byte[] bytes;
        try {
            bytes = clients.createBoundedWebClient(AgnesEndpoint.BASE_URL, proxy.toExternalProxySettings(),
                            properties.httpTimeout(), properties.maxMediaBytes())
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
                        log.warn("Agnes image download failed jobId={} httpStatus={} error={}",
                                job.getJobId(), status, error.code());
                        return response.releaseBody().then(Mono.error(new GenerationException(error)));
                    })
                    .block(properties.httpTimeout());
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            GenerationError error = isPayloadLimitExceeded(exception)
                    ? GenerationError.PROTOCOL : GenerationError.STORAGE;
            log.warn("Agnes image download failed jobId={} exceptionType={} causeType={} error={}",
                    job.getJobId(), exception.getClass().getSimpleName(), rootCauseType(exception), error.code());
            throw new GenerationException(error);
        }
        return normalizeImageBytesToPng(bytes);
    }

    /** 校验结果下载地址属于 Agnes 官方白名单来源（共享 GCS 域名额外锁定专用存储桶路径），防止 SSRF 或越桶下载。 */
    private static URI resultUri(String value) {
        if (value == null || value.length() > 4096) throw new GenerationException(GenerationError.PROTOCOL);
        try {
            URI uri = URI.create(value.strip());
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getPort() != -1
                    || uri.getUserInfo() != null || uri.getFragment() != null) {
                throw new GenerationException(GenerationError.PROTOCOL);
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            String rawPath = uri.getRawPath();
            String normalizedPath = uri.normalize().getPath();
            if (rawPath == null || normalizedPath == null) {
                throw new GenerationException(GenerationError.PROTOCOL);
            }
            String lowerRawPath = rawPath.toLowerCase(Locale.ROOT);
            if (lowerRawPath.contains("..") || lowerRawPath.contains("\\")
                    || lowerRawPath.contains("%2e") || lowerRawPath.contains("%2f") || lowerRawPath.contains("%5c")) {
                throw new GenerationException(GenerationError.PROTOCOL);
            }
            String lowerPath = normalizedPath.toLowerCase(Locale.ROOT);
            boolean allowedImageExt = lowerPath.endsWith(".png") || lowerPath.endsWith(".jpg") || lowerPath.endsWith(".jpeg");
            if (!allowedImageExt) {
                throw new GenerationException(GenerationError.PROTOCOL);
            }
            if (RESULT_HOSTS.contains(host)) {
                return uri;
            }
            if (GCS_HOST.equals(host) && rawPath.startsWith(AGNES_GCS_BUCKET_PREFIX)
                    && normalizedPath.startsWith(AGNES_GCS_BUCKET_PREFIX)
                    && normalizedPath.length() > AGNES_GCS_BUCKET_PREFIX.length()) {
                return uri;
            }
        } catch (GenerationException exception) {
            throw exception;
        } catch (IllegalArgumentException exception) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        throw new GenerationException(GenerationError.PROTOCOL);
    }

    private static boolean isPayloadLimitExceeded(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof DataBufferLimitException) {
                return true;
            }
            if (current.getCause() == current) {
                break;
            }
        }
        return false;
    }

    private static String rootCauseType(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getClass().getSimpleName();
    }

    /** 若 Agnes 图生图响应以 JPEG Base64 返回，在共享有界校验后转码为 PNG 满足平台统一落盘契约。 */
    private String normalizeJpegBase64ToPngIfNeeded(String base64) {
        if (!base64.startsWith("/9j/")) {
            return base64;
        }
        byte[] decoded = GeneratedImageValidator.decodeBase64(base64, properties.maxMediaBytes());
        byte[] png = normalizeImageBytesToPng(decoded);
        return Base64.getEncoder().encodeToString(png);
    }

    /** 复用平台共享大小与像素校验：已是 PNG 直接透传，JPEG 安全转码为 PNG，其余格式拒绝。 */
    private byte[] normalizeImageBytesToPng(byte[] bytes) {
        var decoded = GeneratedImageValidator.decode(bytes, properties.maxMediaBytes(), SUPPORTED_IMAGE_FORMATS);
        try {
            if (GenerationConstants.FORMAT.equalsIgnoreCase(decoded.format())) {
                return bytes;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(decoded.image(), GenerationConstants.FORMAT, out)) {
                throw new GenerationException(GenerationError.PROTOCOL);
            }
            return GeneratedImageValidator.requireByteSize(out.toByteArray(), properties.maxMediaBytes());
        } catch (IOException exception) {
            throw new GenerationException(GenerationError.PROTOCOL);
        } finally {
            decoded.image().flush();
        }
    }

    private ResolvedAiProviderConfig resolve(GenerationJob job) {
        try {
            var resolved = imageConfigs.resolve(key(), job.getConfigId(), job.getUserId());
            if (GenerationConfigSnapshot.from(resolved).equals(codec.read(job.getConfigSnapshotJson(),
                    GenerationConfigSnapshot.class))) {
                return resolved;
            }
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.AUTHENTICATION);
        }
        throw new GenerationException(GenerationError.AUTHENTICATION);
    }

    private record Request(
            /** 当前用户配置且已批准的模型。 */ String model,
            /** 已批准的提示词。 */ String prompt,
            /** Agnes 输出分辨率档位。 */ String size,
            /** 本次输出画幅。 */ String ratio,
            /** 文生图使用供应商文档规定的 Base64 返回参数。 */ @JsonProperty("return_base64") boolean returnBase64
    ) { }

    private record ReferenceRequest(
            /** 当前用户配置且已批准的模型。 */ String model,
            /** 已批准的提示词。 */ String prompt,
            /** Agnes 输出分辨率档位。 */ String size,
            /** 本次输出画幅。 */ String ratio,
            /** Agnes 官方图生图 / 多图融合扩展参数。 */ @JsonProperty("extra_body") ReferenceExtraBody extraBody
    ) { }

    private record ReferenceExtraBody(
            /** 有序参考图 Data URI Base64 列表。 */ List<String> image,
            /** 图生图 Base64 返回协议声明。 */ @JsonProperty("response_format") String responseFormat
    ) { }
}
