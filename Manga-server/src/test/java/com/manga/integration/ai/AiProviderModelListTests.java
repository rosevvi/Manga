package com.manga.integration.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.common.constant.AiProviderConstants;
import com.manga.common.constant.ExternalHttpEndpointConstants;
import com.manga.common.enums.AiProviderConfigResponseCode;
import com.manga.common.enums.AiProviderType;
import com.manga.common.exception.GlobalExceptionHandler;
import com.manga.common.security.AuthenticatedUser;
import com.manga.config.properties.ExternalHttpProperties;
import com.manga.controller.AiProviderConfigController;
import com.manga.entity.AiProviderConfig;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.service.AiProviderConfigService;
import com.manga.service.security.SecretCipher;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 通过设置接口和本机模拟目录验证协议、返回契约与凭据隔离。 */
class AiProviderModelListTests {
    private static final String MODEL_LIST_PATH = "/api/v1/ai-provider-configs/models";
    private static final String FIXTURE_KEY = "fixture-key";
    private static final long OWNER_ID = 7L;
    private static final long CONFIG_ID = 23L;

    private final AiProviderConfigRepository configs = mock(AiProviderConfigRepository.class);
    private final SecretCipher cipher = mock(SecretCipher.class);
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private MockMvc mvc;
    private String upstream;

    /** 使用真实 HTTP 客户端，隔离持久化与外部服务。 */
    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        upstream = "http://127.0.0.1:" + server.getAddress().getPort();
        Duration timeout = Duration.ofSeconds(5);
        var factory = new ExternalHttpClientFactory(new ExternalHttpProperties(timeout, timeout));
        var service = new AiProviderConfigService(configs, cipher, new ObjectMapper(), new AiProviderHttpClient(factory));
        mvc = MockMvcBuilders.standaloneSetup(new AiProviderConfigController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        authenticate(OWNER_ID, false);
    }

    /** 释放本机监听端口和当前测试的用户身份。 */
    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        server.stop(0);
    }

    @Test
    void optionsOnlyExposeImplementedCapabilities() {
        var service = new AiProviderConfigService(configs, cipher, new ObjectMapper(), null);
        var options = service.findProviderOptions();
        assertThat(options).noneMatch(option -> option.capabilities().isEmpty());
        assertThat(options).extracting(option -> option.providerType())
                .doesNotContain(AiProviderType.ANTHROPIC, AiProviderType.GEMINI, AiProviderType.OLLAMA,
                        AiProviderType.KLING, AiProviderType.JIMENG, AiProviderType.COMFYUI);
        assertThat(options).filteredOn(option -> option.capabilities().contains("VIDEO"))
                .extracting(option -> option.label()).containsExactlyInAnyOrder("MiniMax", "Agnes AI", "vectronMiniMax", "APIMart");
    }

    @Test
    void vectronProbeUsesTaskListWithoutCreatingVideo() throws Exception {
        String path = "/custom/v2/query/video_generation";
        server.createContext(path, exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            respond(exchange, 200, "{\"tasks\":[]}");
        });
        mvc.perform(post("/api/v1/ai-provider-configs/test-connection").contentType(MediaType.APPLICATION_JSON).content("""
                {"providerType":"VECTRON_MINIMAX","baseUrl":"%s/custom/v2","modelType":"VIDEO",
                 "defaultModel":"private/MyVideo","apiKey":"%s"}
                """.formatted(upstream, FIXTURE_KEY)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.reachable").value(true));
        assertThat(requests).containsExactly("GET " + path);
    }

    @Test
    void miniMaxUsesPrivateGatewayPrefixForCatalogAndProbe() throws Exception {
        String path = "/private/minimax/v1/models";
        server.createContext(path, exchange -> {
            requests.add(exchange.getRequestURI().getPath());
            respond(exchange, 200, """
                    {"data":[{"id":"MiniMax-M3"}]}
                    """);
        });
        String payload = """
                {"providerType":"MINIMAX","baseUrl":"%s/private/minimax/v1/","modelType":"TEXT",
                 "defaultModel":"private/MyText","apiKey":"%s"}
                """.formatted(upstream, FIXTURE_KEY);
        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].id").value("MiniMax-M3"));
        mvc.perform(post("/api/v1/ai-provider-configs/test-connection").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.reachable").value(true));
        assertThat(requests).containsExactly(path, path);
    }

    @Test
    void miniMaxCatalogSeparatesImageAndVideoWithoutSubmittingPaidJobs() throws Exception {
        for (String type : List.of("IMAGE", "VIDEO")) {
            mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                    {"providerType":"MINIMAX","baseUrl":"https://api.minimax.cn/v1","modelType":"%s"}
                    """.formatted(type)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].id").value("IMAGE".equals(type) ? "MiniMax-H3-Image" : "MiniMax-H3"))
                    .andExpect(jsonPath("$.data.length()").value("IMAGE".equals(type) ? 1 : 4));
        }
        verifyNoInteractions(configs, cipher);
    }

    /** 新配置可直接读取目录，并保留网关路径、模型顺序和模型编码。 */
    @Test
    void listsCompatibleDraftWithoutSaving() throws Exception {
        String catalogPath = "/gateway" + ExternalHttpEndpointConstants.OPENAI_MODELS_PATH;
        server.createContext(catalogPath, exchange -> {
            requests.add(exchange.getRequestURI().getPath());
            requests.add(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            respond(exchange, 200, """
                    {"data":[{"id":"vendor/model","name":"Model name"},{"id":"model-2"},{"id":"vendor/model"}]}
                    """);
        });

        for (String baseUrl : List.of(upstream + "/gateway", upstream + "/gateway/v1/", upstream + catalogPath)) {
            mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                    {"providerType":"OPENAI_COMPATIBLE","baseUrl":"%s","apiKey":"%s"}
                    """.formatted(baseUrl, FIXTURE_KEY)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.length()").value(2))
                    .andExpect(jsonPath("$.data[0].id").value("vendor/model"))
                    .andExpect(jsonPath("$.data[0].name").value("Model name"))
                    .andExpect(jsonPath("$.data[1].name").value("model-2"));
        }
        String authorization = AiProviderConstants.BEARER_PREFIX + FIXTURE_KEY;
        assertThat(requests).containsExactly(catalogPath, authorization, catalogPath, authorization, catalogPath, authorization);
        verifyNoInteractions(configs, cipher);
    }

    /** 只有同一服务地址的配置所有者可以沿用已保存密钥。 */
    @Test
    void reusesTheOwnedKeyOnlyForItsSavedService() throws Exception {
        String ciphertext = "fixture-ciphertext";
        AiProviderConfig saved = AiProviderConfig.builder().providerType(AiProviderType.OPENAI_COMPATIBLE)
                .baseUrl(upstream).apiKeyCiphertext(ciphertext).build();
        when(configs.findOwnedById(CONFIG_ID, OWNER_ID)).thenReturn(Optional.of(saved));
        when(cipher.decrypt(ciphertext)).thenReturn(FIXTURE_KEY);
        server.createContext(ExternalHttpEndpointConstants.OPENAI_MODELS_PATH, exchange -> {
            requests.add(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            respond(exchange, 200, "{\"data\":[]}");
        });
        String draft = """
                {"configId":%d,"providerType":"OPENAI_COMPATIBLE","baseUrl":"%s"}
                """;

        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content(draft.formatted(CONFIG_ID, upstream)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON)
                        .content(draft.formatted(CONFIG_ID, upstream + "/changed")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(AiProviderConfigResponseCode.MODEL_LIST_KEY_REQUIRED.code()));
        authenticate(OWNER_ID + 1, false);
        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content(draft.formatted(CONFIG_ID, upstream)))
                .andExpect(status().isNotFound());
        authenticate(null, true);
        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content(draft.formatted(CONFIG_ID, upstream)))
                .andExpect(status().isForbidden());
        assertThat(requests).containsExactly(AiProviderConstants.BEARER_PREFIX + FIXTURE_KEY);
    }

    /** Gemini 用请求头认证并完整读取分页，保留版本化模型编码。 */
    @Test
    void listsGeminiPages() throws Exception {
        server.createContext(ExternalHttpEndpointConstants.GEMINI_MODELS_PATH, exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            requests.add(exchange.getRequestHeaders().getFirst(AiProviderConstants.GEMINI_API_KEY_HEADER));
            requests.add(query == null ? "" : query);
            respond(exchange, 200, query == null ? """
                    {"models":[{"name":"models/gemini-fixture-001","displayName":"Gemini Fixture"}],"nextPageToken":"a+b="}
                    """ : """
                    {"models":[{"name":"models/gemini-fixture-002"}]}
                    """);
        });

        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"providerType":"GEMINI","baseUrl":"%s","apiKey":"%s"}
                """.formatted(upstream, FIXTURE_KEY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value("gemini-fixture-001"))
                .andExpect(jsonPath("$.data[1].id").value("gemini-fixture-002"));
        assertThat(requests).containsExactly(FIXTURE_KEY, "", FIXTURE_KEY, "pageToken=a%2Bb%3D");
    }

    /** Anthropic 目录使用独立的认证头与分页游标。 */
    @Test
    void listsAnthropicPages() throws Exception {
        server.createContext(ExternalHttpEndpointConstants.OPENAI_MODELS_PATH, exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            requests.add(exchange.getRequestHeaders().getFirst(AiProviderConstants.ANTHROPIC_API_KEY_HEADER));
            requests.add(exchange.getRequestHeaders().getFirst(AiProviderConstants.ANTHROPIC_VERSION_HEADER));
            requests.add(query == null ? "" : query);
            respond(exchange, 200, query == null ? """
                    {"data":[{"id":"claude-fixture-1","display_name":"Claude Fixture"}],
                     "has_more":true,"last_id":"claude-fixture-1"}
                    """ : """
                    {"data":[{"id":"claude-fixture-2"}],"has_more":false}
                    """);
        });

        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"providerType":"ANTHROPIC","baseUrl":"%s","apiKey":"%s"}
                """.formatted(upstream, FIXTURE_KEY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].name").value("Claude Fixture"))
                .andExpect(jsonPath("$.data[1].id").value("claude-fixture-2"));
        String apiVersion = AiProviderConstants.ANTHROPIC_VERSION;
        assertThat(requests).containsExactly(FIXTURE_KEY, apiVersion, "",
                FIXTURE_KEY, apiVersion, "after_id=claude-fixture-1");
    }

    /** Agnes 支持任意合法网关地址，模型列表不按硬编码白名单过滤，连接测试请求用户配置地址。 */
    @Test
    void listsAndProbesAgnesCustomBaseUrlWithoutAllowlist() throws Exception {
        server.createContext(ExternalHttpEndpointConstants.OPENAI_MODELS_PATH, exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            requests.add(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            respond(exchange, 200, """
                    {"data":[
                      {"id":"agnes-image-custom","name":"Agnes Custom Image"},
                      {"id":"agnes-video-custom","name":"Agnes Custom Video"}
                    ]}
                    """);
        });

        String customBaseUrl = upstream + "/v1";
        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"providerType":"AGNES","modelType":"IMAGE","baseUrl":"%s","apiKey":"%s"}
                """.formatted(customBaseUrl, FIXTURE_KEY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value("agnes-image-custom"))
                .andExpect(jsonPath("$.data[1].id").value("agnes-video-custom"));

        mvc.perform(post("/api/v1/ai-provider-configs/test-connection").contentType(MediaType.APPLICATION_JSON).content("""
                {"providerType":"AGNES","modelType":"IMAGE","baseUrl":"%s","defaultModel":"agnes-image-custom","apiKey":"%s"}
                """.formatted(customBaseUrl, FIXTURE_KEY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reachable").value(true))
                .andExpect(jsonPath("$.data.httpStatus").value(200));

        mvc.perform(post("/api/v1/ai-provider-configs/test-connection").contentType(MediaType.APPLICATION_JSON).content("""
                {"providerType":"AGNES","modelType":"IMAGE","baseUrl":"%s","defaultModel":"missing-model","apiKey":"%s"}
                """.formatted(customBaseUrl, FIXTURE_KEY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reachable").value(true))
                .andExpect(jsonPath("$.data.httpStatus").value(200));

        String authorization = AiProviderConstants.BEARER_PREFIX + FIXTURE_KEY;
        assertThat(requests).containsExactly(
                "GET /v1/models", authorization,
                "GET /v1/models", authorization,
                "GET /v1/models", authorization);
    }

    /** 返回稳定的上游错误码，避免把错误对象当作模型选项。 */
    @Test
    void rejectsInvalidAndRateLimitedCatalogs() throws Exception {
        server.createContext(ExternalHttpEndpointConstants.OLLAMA_TAGS_PATH,
                exchange -> respond(exchange, 200, "{\"error\":{\"id\":\"not-a-model\"}}"));
        server.createContext("/limited" + ExternalHttpEndpointConstants.OLLAMA_TAGS_PATH,
                exchange -> respond(exchange, 429, "{}"));
        String draft = """
                {"providerType":"OLLAMA","baseUrl":"%s"}
                """;
        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON).content(draft.formatted(upstream)))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(AiProviderConfigResponseCode.MODEL_LIST_INVALID_RESPONSE.code()));
        mvc.perform(post(MODEL_LIST_PATH).contentType(MediaType.APPLICATION_JSON)
                        .content(draft.formatted(upstream + "/limited")))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(AiProviderConfigResponseCode.MODEL_LIST_RATE_LIMITED.code()));
    }

    /** 设置与正式接口一致的认证主体。 */
    private void authenticate(Long userId, boolean guest) {
        var principal = new AuthenticatedUser(userId, "fixture-user", "Fixture User", guest, List.of());
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    /** 写入模拟供应商的 JSON 响应。 */
    private void respond(HttpExchange exchange, int status, String json) throws IOException {
        try (exchange) {
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
        }
    }
}
