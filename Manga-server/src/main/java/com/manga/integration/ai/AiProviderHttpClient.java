package com.manga.integration.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.common.constant.AiProviderConstants;
import com.manga.common.constant.ExternalHttpEndpointConstants;
import com.manga.common.enums.AiProviderConfigResponseCode;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AiProviderModelOptionResponse;
import com.manga.integration.http.ExternalHttpClientFactory;
import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.codec.CodecException;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.reactive.function.UnsupportedMediaTypeException;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 统一执行 AI 服务的连接检测和模型目录查询。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AiProviderHttpClient {
    /** 连接检测与生成使用独立的超时和响应大小。 */
    private static final Duration CATALOG_PROBE_TIMEOUT = Duration.ofSeconds(10);
    private static final int CATALOG_PROBE_RESPONSE_BYTES = 256 * 1024;
    /** 限制单页响应和整个分页查询的规模。 */
    private static final int MODEL_LIST_MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int MODEL_LIST_MAX_PAGES = 20;
    private static final String GEMINI_MODEL_RESOURCE_PREFIX = "models/";
    private static final Pattern VERSIONED_BASE_PATH = Pattern.compile("/v[0-9]+(?:(?:alpha|beta)[0-9]*)?$");

    /** 外部 HTTP 客户端工厂。 */
    private final ExternalHttpClientFactory externalHttpClientFactory;

    /**
     * 执行 AI 服务连接检测请求。
     */
    public ResponseEntity<String> probe(AiProviderType providerType, String baseUrl, String apiKey,
            AiProviderProxySettings proxySettings) {
        if (providerType == AiProviderType.VECTRON_MINIMAX) {
            // 只探测任务列表，既不创建任务，也不把历史任务内容带回配置页。
            return externalHttpClientFactory.createBoundedWebClient(MiniMaxEndpoint.rootBaseUrl(baseUrl),
                            proxySettings == null ? null : proxySettings.toExternalProxySettings(),
                            CATALOG_PROBE_TIMEOUT, CATALOG_PROBE_RESPONSE_BYTES)
                    .get().uri("/v2/query/video_generation")
                    .headers(headers -> headers.setBearerAuth(apiKey))
                    .exchangeToMono(response -> {
                        // 防止网关返回登录页或前端 HTML 时误报连通。
                        if (response.statusCode().is2xxSuccessful() && response.headers().contentType()
                                .filter(MediaType.APPLICATION_JSON::isCompatibleWith).isEmpty()) {
                            return response.releaseBody().then(Mono.error(new IllegalStateException("Expected JSON")));
                        }
                        return response.releaseBody().thenReturn(ResponseEntity.status(response.statusCode()).body(""));
                    })
                    .block(CATALOG_PROBE_TIMEOUT);
        }
        if (providerType == AiProviderType.AGNES
                || providerType == AiProviderType.MINIMAX
                || providerType == AiProviderType.APIMART) {
            URI serviceUri = URI.create(resolveVersionedCatalogUrl(providerType, baseUrl));
            String rawPath = serviceUri.getRawPath() == null ? "" : serviceUri.getRawPath();
            String path = resolveCatalogPath(rawPath,
                    ExternalHttpEndpointConstants.OPENAI_MODELS_PATH, providerType);
            return externalHttpClientFactory.createBoundedWebClient(serviceUri.toString(),
                            proxySettings == null ? null : proxySettings.toExternalProxySettings(),
                            CATALOG_PROBE_TIMEOUT, CATALOG_PROBE_RESPONSE_BYTES)
                    .get().uri(builder -> builder.path(path).build())
                    .headers(headers -> headers.setBearerAuth(apiKey))
                    .exchangeToMono(response -> response.bodyToMono(String.class).defaultIfEmpty("")
                            .map(body -> ResponseEntity.status(response.statusCode()).body(body)))
                    .block(CATALOG_PROBE_TIMEOUT);
        }
        AiProviderApi api = externalHttpClientFactory.createRestService(
                AiProviderApi.class,
                baseUrl,
                proxySettings == null ? null : proxySettings.toExternalProxySettings());
        try {
            return switch (providerType) {
                case ANTHROPIC -> api.anthropicModels(anthropicHeaders(apiKey));
                case GEMINI -> api.geminiModels(apiKey);
                case NEWAPI -> api.newApiUsageStats(apiKey);
                case OLLAMA -> api.ollamaTags();
                case COMFYUI -> api.comfyuiSystemStats();
                case DASHSCOPE -> api.dashscopeModels(authorizationHeaders(apiKey));
                case VOLCENGINE -> api.volcengineModels(authorizationHeaders(apiKey));
                case CUSTOM -> api.customRoot(customHeaders(apiKey));
                default -> api.openAiModels(authorizationHeaders(apiKey));
            };
        } catch (RestClientResponseException exception) {
            HttpHeaders headers = exception.getResponseHeaders();
            return ResponseEntity.status(exception.getStatusCode())
                    .headers(headers)
                    .body(exception.getResponseBodyAsString());
        }
    }

    /** 从上游目录读取可选模型，保留目录顺序并按模型编码去重。 */
    public List<AiProviderModelOptionResponse> listModels(AiProviderType provider, URI serviceUri, String apiKey,
            AiProviderProxySettings proxySettings) {
        return listModels(provider, null, serviceUri, apiKey, proxySettings);
    }

    /** 按可选模型能力过滤读取上游目录（APIMart 支持按 chat/image/video 分类筛选，空结果自动回退全量）。 */
    public List<AiProviderModelOptionResponse> listModels(AiProviderType provider, AiModelType modelType,
            URI serviceUri, String apiKey, AiProviderProxySettings proxySettings) {
        if (provider == AiProviderType.MINIMAX || provider == AiProviderType.APIMART) {
            serviceUri = URI.create(resolveVersionedCatalogUrl(provider, serviceUri.toString()));
        }
        String catalogPath = switch (provider) {
            case OPENAI, OPENAI_COMPATIBLE, AGNES, MINIMAX, APIMART, ANTHROPIC, DEEPSEEK, NEWAPI, CUSTOM ->
                    ExternalHttpEndpointConstants.OPENAI_MODELS_PATH;
            case GEMINI -> ExternalHttpEndpointConstants.GEMINI_MODELS_PATH;
            case DASHSCOPE -> ExternalHttpEndpointConstants.DASHSCOPE_MODELS_PATH;
            case VOLCENGINE -> ExternalHttpEndpointConstants.VOLCENGINE_MODELS_PATH;
            case OLLAMA -> ExternalHttpEndpointConstants.OLLAMA_TAGS_PATH;
            case VECTRON_MINIMAX, KLING, JIMENG, COMFYUI ->
                    throw new BusinessException(AiProviderConfigResponseCode.MODEL_LIST_UNSUPPORTED);
        };
        if (provider.apiKeyRequired() && (apiKey == null || apiKey.isBlank())) {
            throw new BusinessException(AiProviderConfigResponseCode.MODEL_LIST_KEY_REQUIRED);
        }
        String path = resolveCatalogPath(serviceUri.getRawPath(), catalogPath, provider);
        Map<String, String> headers = switch (provider) {
            case ANTHROPIC -> anthropicHeaders(apiKey);
            case GEMINI -> Map.of(AiProviderConstants.GEMINI_API_KEY_HEADER, apiKey);
            default -> authorizationHeaders(apiKey);
        };
        String cursorParameter = switch (provider) {
            case ANTHROPIC -> "after_id";
            case GEMINI -> "pageToken";
            default -> null;
        };
        Duration timeout = externalHttpClientFactory.requestTimeout();
        WebClient client = externalHttpClientFactory.createBoundedWebClient(serviceUri.toString(),
                proxySettings == null ? null : proxySettings.toExternalProxySettings(),
                timeout, MODEL_LIST_MAX_RESPONSE_BYTES);
        String apiMartCategory = resolveApiMartCategory(provider, modelType);
        if (apiMartCategory != null) {
            Map<String, String> filterParams = new LinkedHashMap<>();
            filterParams.put("expand", "category");
            filterParams.put("category", apiMartCategory);
            List<AiProviderModelOptionResponse> filtered = fetchAllModelPages(
                    client, provider, path, headers, cursorParameter, filterParams, timeout);
            if (!filtered.isEmpty()) {
                return filtered;
            }
        }
        return fetchAllModelPages(client, provider, path, headers, cursorParameter, Map.of(), timeout);
    }

    /** 迭代拉取模型目录分页并按模型 ID 去重。 */
    private List<AiProviderModelOptionResponse> fetchAllModelPages(
            WebClient client,
            AiProviderType provider,
            String path,
            Map<String, String> headers,
            String cursorParameter,
            Map<String, String> extraQueryParams,
            Duration timeout) {
        Set<String> cursors = new HashSet<>();
        return fetchModelPage(client, path, headers, cursorParameter, null, extraQueryParams)
                .expand(page -> {
                    String cursor = nextCursor(provider, page);
                    if (cursor == null) {
                        return Mono.empty();
                    }
                    if (cursors.size() >= MODEL_LIST_MAX_PAGES - 1 || !cursors.add(cursor)) {
                        return Mono.error(invalidModelList());
                    }
                    return fetchModelPage(client, path, headers, cursorParameter, cursor, extraQueryParams);
                })
                .collect(LinkedHashMap<String, AiProviderModelOptionResponse>::new,
                        (models, page) -> collectModels(provider, page, models))
                .map(models -> List.copyOf(models.values()))
                .timeout(timeout, Mono.error(modelListTimeout()))
                .onErrorMap(WebClientRequestException.class, exception -> {
                    Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
                    log.warn("AI model catalog request failed provider={} cause={}",
                            provider, cause.getClass().getSimpleName());
                    return cause instanceof ConnectTimeoutException || cause instanceof ReadTimeoutException
                            ? modelListTimeout()
                            : new BusinessException(
                                    AiProviderConfigResponseCode.MODEL_LIST_REQUEST_FAILED, HttpStatus.BAD_GATEWAY);
                })
                .onErrorMap(exception -> exception instanceof CodecException
                        || exception instanceof DataBufferLimitException || exception instanceof UnsupportedMediaTypeException,
                        exception -> invalidModelList())
                .block();
    }

    /** 将平台能力类型映射为 APIMart 模型列表 category 过滤值。 */
    private String resolveApiMartCategory(AiProviderType provider, AiModelType modelType) {
        if (provider != AiProviderType.APIMART || modelType == null) {
            return null;
        }
        return switch (modelType) {
            case TEXT -> "chat";
            case IMAGE -> "image";
            case VIDEO -> "video";
        };
    }

    /** 规范化带版本路径的模型目录基础地址，避免重复拼接 /v1。 */
    private String resolveVersionedCatalogUrl(AiProviderType provider, String baseUrl) {
        if (provider == AiProviderType.MINIMAX) {
            return MiniMaxEndpoint.v1BaseUrl(baseUrl);
        }
        if (provider == AiProviderType.APIMART) {
            return ApiMartEndpoint.versionedBaseUrl(baseUrl);
        }
        return baseUrl;
    }

    /** 兼容仅填写域名、已填写 API 版本路径以及已填写完整目录路径的配置。 */
    private String resolveCatalogPath(String basePath, String catalogPath, AiProviderType provider) {
        int lastSlash = catalogPath.lastIndexOf('/');
        String resourcePath = catalogPath.substring(lastSlash);
        if (basePath.endsWith(resourcePath)) {
            return ExternalHttpEndpointConstants.EMPTY_PATH;
        }
        if (basePath.endsWith(catalogPath.substring(0, lastSlash))
                || (provider != AiProviderType.OLLAMA && VERSIONED_BASE_PATH.matcher(basePath).find())) {
            return resourcePath;
        }
        return catalogPath;
    }

    /** 请求一页目录，仅对成功响应读取和解析正文。 */
    private Mono<JsonNode> fetchModelPage(WebClient client, String path, Map<String, String> headers,
            String cursorParameter, String cursor, Map<String, String> extraQueryParams) {
        return client.get().uri(builder -> {
                    builder.path(path);
                    extraQueryParams.forEach(builder::queryParam);
                    if (cursor == null) {
                        return builder.build();
                    }
                    return builder.queryParam(cursorParameter, "{cursor}").build(cursor);
                })
                .accept(MediaType.APPLICATION_JSON)
                .headers(requestHeaders -> headers.forEach(requestHeaders::set))
                .exchangeToMono(response -> {
                    if (response.statusCode().is2xxSuccessful()) {
                        return response.bodyToMono(JsonNode.class).switchIfEmpty(Mono.error(invalidModelList()));
                    }
                    return Mono.error(switch (response.statusCode().value()) {
                        case 401, 403 -> new BusinessException(
                                AiProviderConfigResponseCode.MODEL_LIST_AUTH_FAILED, HttpStatus.BAD_GATEWAY);
                        case 429 -> new BusinessException(
                                AiProviderConfigResponseCode.MODEL_LIST_RATE_LIMITED, HttpStatus.TOO_MANY_REQUESTS);
                        case 408, 504 -> modelListTimeout();
                        default -> new BusinessException(
                                AiProviderConfigResponseCode.MODEL_LIST_REQUEST_FAILED, HttpStatus.BAD_GATEWAY);
                    });
                });
    }

    /** 读取 Anthropic 与 Gemini 目录的下一页游标。 */
    private String nextCursor(AiProviderType provider, JsonNode page) {
        if (provider == AiProviderType.GEMINI) {
            return textField(page, "nextPageToken");
        }
        if (provider == AiProviderType.ANTHROPIC && page.path("has_more").asBoolean()) {
            String cursor = textField(page, "last_id");
            if (cursor == null) {
                throw invalidModelList();
            }
            return cursor;
        }
        return null;
    }

    /** 仅从协议规定的数组和字段提取模型信息，避免误识别上游错误对象。 */
    private void collectModels(AiProviderType provider, JsonNode page, Map<String, AiProviderModelOptionResponse> models) {
        String listField = provider == AiProviderType.GEMINI || provider == AiProviderType.OLLAMA ? "models" : "data";
        JsonNode entries = page.path(listField);
        if (!entries.isArray()) {
            throw invalidModelList();
        }
        for (JsonNode entry : entries) {
            String id = switch (provider) {
                case GEMINI -> textField(entry, "name");
                case OLLAMA -> textField(entry, "model");
                default -> textField(entry, "id");
            };
            if (id == null && provider == AiProviderType.OLLAMA) {
                id = textField(entry, "name");
            }
            if (id == null) {
                throw invalidModelList();
            }
            if (provider == AiProviderType.GEMINI && id.startsWith(GEMINI_MODEL_RESOURCE_PREFIX)) {
                id = id.substring(GEMINI_MODEL_RESOURCE_PREFIX.length());
                if (id.isBlank()) {
                    throw invalidModelList();
                }
            }
            String name = switch (provider) {
                case ANTHROPIC -> textField(entry, "display_name");
                case GEMINI -> textField(entry, "displayName");
                default -> textField(entry, "name");
            };
            models.putIfAbsent(id, new AiProviderModelOptionResponse(id, name == null ? id : name));
        }
    }

    /** 读取模型目录中的非空字符串字段。 */
    private String textField(JsonNode entry, String field) {
        String value = entry.path(field).textValue();
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 返回安全的目录响应错误。 */
    private BusinessException invalidModelList() {
        return new BusinessException(AiProviderConfigResponseCode.MODEL_LIST_INVALID_RESPONSE, HttpStatus.BAD_GATEWAY);
    }

    /** 返回目录查询超时错误。 */
    private BusinessException modelListTimeout() {
        return new BusinessException(AiProviderConfigResponseCode.MODEL_LIST_TIMEOUT, HttpStatus.GATEWAY_TIMEOUT);
    }

    /** 创建 OpenAI 兼容认证请求头。 */
    private Map<String, String> authorizationHeaders(String apiKey) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (apiKey != null && !apiKey.isBlank()) {
            headers.put(HttpHeaders.AUTHORIZATION, AiProviderConstants.BEARER_PREFIX + apiKey);
        }
        return headers;
    }

    /** 创建 Anthropic 认证请求头。 */
    private Map<String, String> anthropicHeaders(String apiKey) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (apiKey != null && !apiKey.isBlank()) {
            headers.put(AiProviderConstants.ANTHROPIC_API_KEY_HEADER, apiKey);
            headers.put(AiProviderConstants.ANTHROPIC_VERSION_HEADER, AiProviderConstants.ANTHROPIC_VERSION);
        }
        return headers;
    }

    /** 创建自定义服务请求头。 */
    private Map<String, String> customHeaders(String apiKey) {
        return authorizationHeaders(apiKey);
    }
}
