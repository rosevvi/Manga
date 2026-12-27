package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.ai.ApiMartEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** 上传参考图，取得 APIMart 生图接口使用的临时地址。 */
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
        MultipartBodyBuilder form = new MultipartBodyBuilder();
        form.part(ApiMartConstants.UPLOAD_FILE_PART, new ByteArrayResource(data), resolvedType)
                .filename(safeName);
        JsonNode response;
        try {
            response = uploadClient.post()
                    .uri(builder -> builder.path(ApiMartConstants.UPLOAD_IMAGE_PATH)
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
                        log.warn("APIMart image upload failed jobId={} httpStatus={} error={}",
                                jobId, status, error.code());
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
            log.warn("APIMart image upload interrupted jobId={} exceptionType={}",
                    jobId, exception.getClass().getSimpleName());
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    GenerationErrorFormatter.fromThrowable(exception));
        }
        return ApiMartTaskParser.extractUploadedUrl(response);
    }

}
