package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.ai.ApiMartEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.MediaStorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Objects;

/**
 * 封装 APIMart 参考素材上传与公网地址解析：
 * 站内本地文件自动通过官方 /v1/uploads/images 与 /v1/uploads/audios 转为临时公网 URL，外部链接直接校验放行。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ApiMartMediaUploadClient {

    /** 创建带代理与有界缓冲的出站客户端工厂。 */
    private final ExternalHttpClientFactory clients;

    /** 创建带 Bearer 鉴权头、专用于 APIMart 上传接口的有界 WebClient。 */
    public WebClient createUploadClient(ResolvedAiProviderConfig config) {
        AiProviderProxySettings proxy = new AiProviderProxySettings(
                config.proxyType(),
                config.proxyHost(),
                Objects.requireNonNullElse(config.proxyPort(), 0),
                config.proxyUsername(),
                config.proxyPassword());
        return clients.createBoundedWebClient(
                        ApiMartEndpoint.rootBaseUrl(config.baseUrl()),
                        proxy.toExternalProxySettings(),
                        ApiMartConstants.UPLOAD_TIMEOUT,
                        ApiMartConstants.API_RESPONSE_LIMIT_BYTES)
                .mutate()
                .defaultHeaders(headers -> headers.setBearerAuth(config.apiKey()))
                .build();
    }

    /** 将参考图片字节上传至 APIMart 文件接口并返回可用于生成请求的公网 URL。 */
    public String uploadImageBytes(
            WebClient uploadClient,
            byte[] data,
            String filename,
            MediaType contentType,
            String jobId) {
        if (data == null || data.length == 0 || data.length > ApiMartConstants.MAX_UPLOAD_IMAGE_BYTES) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    "参考图片大小超过 APIMart 单文件限制（30MB）或文件为空");
        }
        String safeName = (filename == null || filename.isBlank()) ? "reference.png" : filename;
        MediaType resolvedType = contentType != null ? contentType : MediaType.IMAGE_PNG;
        return uploadMultipart(uploadClient, ApiMartConstants.UPLOAD_IMAGE_PATH, data, safeName, resolvedType, jobId, "图片");
    }

    /** 将参考音频字节上传至 APIMart 文件接口并返回可用于视频生成的公网 URL。 */
    public String uploadAudioBytes(
            WebClient uploadClient,
            byte[] data,
            String filename,
            MediaType contentType,
            String jobId) {
        if (data == null || data.length == 0 || data.length > ApiMartConstants.MAX_UPLOAD_AUDIO_BYTES) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    "参考音频大小超过 APIMart 单文件限制（15MB）或文件为空");
        }
        String safeName = (filename == null || filename.isBlank()) ? "reference.mp3" : filename;
        MediaType resolvedType = contentType != null ? contentType : MediaType.APPLICATION_OCTET_STREAM;
        return uploadMultipart(uploadClient, ApiMartConstants.UPLOAD_AUDIO_PATH, data, safeName, resolvedType, jobId, "音频");
    }

    /**
     * 将视频参考引用（本地 /uploads/... 路径、私有 OSS 链接或外部公网链接）解析为 APIMart 可访问的公网 URL。
     */
    public String resolveVideoReferenceUrl(
            WebClient uploadClient,
            GenerationJob job,
            String reference,
            boolean audio,
            MediaStorageService mediaStorage) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        String trimmed = reference.trim();
        boolean isLocal = mediaStorage != null
                ? mediaStorage.isLocalUploadPath(trimmed)
                : trimmed.startsWith("/uploads/");
        if (isLocal) {
            return uploadLocalVideoInput(uploadClient, job, trimmed, audio, mediaStorage);
        }
        if (mediaStorage != null) {
            int maxBytes = audio ? ApiMartConstants.MAX_UPLOAD_AUDIO_BYTES : ApiMartConstants.MAX_UPLOAD_IMAGE_BYTES;
            try {
                String resolved = mediaStorage.resolveExternalMediaForProvider(trimmed, job.getUserId(), audio, maxBytes).value();
                if (resolved != null && !resolved.isBlank()) {
                    return ApiMartTaskParser.validateHttpUrl(resolved, GenerationError.REFERENCE_UNAVAILABLE,
                            "APIMart 参考素材链接格式无效").toString();
                }
            } catch (GenerationException exception) {
                throw exception;
            } catch (RuntimeException exception) {
                log.warn("APIMart external reference resolution failed jobId={} audio={} exceptionType={}",
                        job.getJobId(), audio, exception.getClass().getSimpleName());
                throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                        audio ? "参考音频地址无效或无法读取" : "参考图片地址无效或无法读取");
            }
        }
        return ApiMartTaskParser.validateHttpUrl(trimmed, GenerationError.REFERENCE_UNAVAILABLE,
                "APIMart 参考素材需为有效的 HTTP/HTTPS 地址").toString();
    }

    /** 读取本地上传的图片或音频文件并上传至 APIMart 官方上传端点。 */
    private String uploadLocalVideoInput(
            WebClient uploadClient,
            GenerationJob job,
            String localRef,
            boolean audio,
            MediaStorageService mediaStorage) {
        if (mediaStorage == null) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE, "参考素材存储服务不可用");
        }
        String extension = extractExtension(localRef);
        boolean formatSupported = audio
                ? ApiMartConstants.SUPPORTED_UPLOAD_AUDIO_FORMATS.contains(extension)
                : ApiMartConstants.SUPPORTED_UPLOAD_IMAGE_FORMATS.contains(extension);
        if (!formatSupported) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    audio ? "APIMart 参考音频仅支持 MP3、WAV、M4A 格式"
                            : "APIMart 参考图片仅支持 JPG、PNG、WebP、GIF 格式");
        }
        int maxBytes = audio ? ApiMartConstants.MAX_UPLOAD_AUDIO_BYTES : ApiMartConstants.MAX_UPLOAD_IMAGE_BYTES;
        byte[] data;
        try {
            data = mediaStorage.readVideoInput(localRef, job.getUserId(), audio, maxBytes);
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    audio ? "无法读取本地参考音频或超过 15MB 限制" : "无法读取本地参考图片或超过 30MB 限制");
        }
        String filename = "input." + extension;
        MediaType contentType = MediaTypeFactory.getMediaType(filename).orElse(MediaType.APPLICATION_OCTET_STREAM);
        return audio
                ? uploadAudioBytes(uploadClient, data, filename, contentType, job.getJobId())
                : uploadImageBytes(uploadClient, data, filename, contentType, job.getJobId());
    }

    /** 执行 multipart/form-data 上传并按 APIMart 响应契约提取公网 URL。 */
    private String uploadMultipart(
            WebClient uploadClient,
            String path,
            byte[] data,
            String filename,
            MediaType contentType,
            String jobId,
            String mediaLabel) {
        MultipartBodyBuilder form = new MultipartBodyBuilder();
        form.part(ApiMartConstants.UPLOAD_FILE_PART, new ByteArrayResource(data), contentType)
                .filename(filename);
        JsonNode response;
        try {
            response = uploadClient.post()
                    .uri(builder -> builder.path(path)
                            .queryParam(ApiMartConstants.RETENTION_DAYS_PARAM, ApiMartConstants.DEFAULT_UPLOAD_RETENTION_DAYS)
                            .build())
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .bodyValue(form.build())
                    .exchangeToMono(res -> {
                        int status = res.statusCode().value();
                        if (res.statusCode().is2xxSuccessful()) {
                            return res.bodyToMono(JsonNode.class);
                        }
                        GenerationError error = switch (status) {
                            case 401, 403 -> GenerationError.AUTHENTICATION;
                            case 429 -> GenerationError.RATE_LIMIT;
                            default -> GenerationError.REFERENCE_UNAVAILABLE;
                        };
                        log.warn("APIMart {} upload failed jobId={} httpStatus={} error={}",
                                mediaLabel, jobId, status, error.code());
                        return res.bodyToMono(String.class)
                                .defaultIfEmpty("")
                                .onErrorReturn("")
                                .flatMap(body -> Mono.error(new GenerationException(error,
                                        GenerationErrorFormatter.fromHttpResponse(status, body))));
                    })
                    .block(ApiMartConstants.UPLOAD_TIMEOUT);
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("APIMart {} upload interrupted jobId={} exceptionType={}",
                    mediaLabel, jobId, exception.getClass().getSimpleName());
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    GenerationErrorFormatter.fromThrowable(exception));
        }
        return ApiMartTaskParser.extractUploadedUrl(response, mediaLabel);
    }

    /** 提取路径末尾小写文件扩展名，缺失时返回空字符串。 */
    private String extractExtension(String path) {
        int dot = path.lastIndexOf('.');
        if (dot < 0 || dot == path.length() - 1) {
            return "";
        }
        return path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
