package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.blueprint.ModelSnapshot;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.model.OpenAiCompatibleChatModelProvider;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.config.properties.ExternalHttpProperties;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.AiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.integration.ai.MiniMaxEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.AiProviderConfigService;
import com.sun.net.httpserver.HttpServer;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.model.ToolSchema;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 只向本机发送真实序列化的请求，验证 AgentScope和图片的协议。 */
class MiniMaxProviderTests {
    private static final String PREFIX = "/private/minimax";
    private final ObjectMapper mapper = new ObjectMapper();
    private final ExternalHttpClientFactory clients = new ExternalHttpClientFactory(
            new ExternalHttpProperties(Duration.ofSeconds(5), Duration.ofSeconds(5)));
    private final AiProviderConfigService configs = mock(AiProviderConfigService.class);
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> auth = new CopyOnWriteArrayList<>();
    private final List<JsonNode> bodies = new CopyOnWriteArrayList<>();
    private final ValidatorFactory validators = Validation.buildDefaultValidatorFactory();
    private final ChangeSetCodec codec = new ChangeSetCodec(mapper, validators.getValidator());
    private HttpServer server;
    private String local;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        local = "http://127.0.0.1:" + server.getAddress().getPort() + PREFIX;
        server.start();
    }

    private void respond(String path, int status, String body) {
        server.createContext(PREFIX + path, exchange -> {
            try (exchange) {
                paths.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
                auth.add(exchange.getRequestHeaders().getFirst("Authorization"));
                if ("POST".equals(exchange.getRequestMethod())) bodies.add(mapper.readTree(exchange.getRequestBody()));
                exchange.getResponseHeaders().set("Content-Type", path.endsWith("completions")
                        ? "text/event-stream" : "application/json");
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
    }

    @AfterEach
    void stop() {
        server.stop(0);
        validators.close();
    }

    @Test
    void streamsAssistantWithToolsAndSeparatedReasoning() {
        respond("/v1/chat/completions", 200, """
                data: {"id":"t1","model":"MiniMax-M3","choices":[{"index":0,"delta":{"role":"assistant","content":"ok"},"finish_reason":"stop"}]}

                data: [DONE]

                """);
        var provider = new OpenAiCompatibleChatModelProvider();
        assertThat(provider.supportedTypes()).contains(AiProviderType.MINIMAX);
        var saved = AiProviderConfig.builder().providerType(AiProviderType.MINIMAX).build();
        var snapshot = new ModelSnapshot(2L, AiProviderType.MINIMAX, local + "/v1", "MiniMax-M3", "test", 32768);
        try (var model = provider.create(saved, snapshot, "fixture", null)) {
            var user = Msg.builderForRole(MsgRole.USER).name("user").textContent("hello").build();
            var tool = ToolSchema.builder().name("read_project").description("Read")
                    .parameters(Map.of("type", "object", "properties", Map.of())).build();
            var chunks = model.model().stream(List.of(user), List.of(tool), null)
                    .collectList().block(Duration.ofSeconds(8));
            assertThat(chunks).isNotEmpty();
        }
        assertThat(paths).containsExactly("POST " + PREFIX + "/v1/chat/completions");
        assertThat(auth).containsExactly("Bearer fixture");
        JsonNode request = bodies.getFirst();
        assertThat(request.path("reasoning_split").asBoolean()).isTrue();
        assertThat(request.path("stream").asBoolean()).isTrue();
        assertThat(request.at("/tools/0/function/name").asText()).isEqualTo("read_project");
    }

    private ResolvedAiProviderConfig config(AiModelType type, String model) {
        var config = new ResolvedAiProviderConfig(3L, AiProviderType.MINIMAX, local + "/v1", model,
                "fixture", AiProxyType.NONE, null, null, null, null);
        when(configs.resolveOwned(7L, 3L, type)).thenReturn(Optional.of(config));
        return config;
    }

    private GenerationJob job(ResolvedAiProviderConfig config, Object request) {
        return GenerationJob.builder().userId(7L).configId(3L).jobId("test")
                .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(config)))
                .requestJson(codec.write(request)).status(GenerationJobStatus.SUBMITTING).build();
    }

    @Test
    void submitsBoundedPngRequest() {
        respond("/v1/images/generations", 200, """
                {"data":[{"b64_json":"aW1hZ2U="}]}
                """);
        var config = config(AiModelType.IMAGE, "Gateway/My-Image");
        var images = new ImageGenerationConfigService(configs, null);
        var props = mock(GenerationProperties.class);
        when(props.maxMediaBytes()).thenReturn(1024 * 1024);
        var provider = new MiniMaxImageProvider(images, clients, props, codec, mapper, null);
        var change = images.canonicalize(new ImageGenerationChange(provider.key(), 3L, config.defaultModel(),
                "portrait", 1024, 1536, null), 7L);
        var result = provider.submit(job(config, change));
        assertThat(result.snapshot().imageBase64()).isEqualTo("aW1hZ2U=");
        assertThat(bodies.getFirst().path("response_format").asText()).isEqualTo("b64_json");
        assertThat(bodies.getFirst().path("output_format").asText()).isEqualTo("png");
        assertThat(bodies.getFirst().path("size").asText()).isEqualTo("1024x1536");
    }

    @Test
    void acceptsCustomGateways() {
        assertThat(MiniMaxEndpoint.supports("https://api.minimax.cn")).isTrue();
        assertThat(MiniMaxEndpoint.supports("https://gateway.lan:8443/ai/minimax")).isTrue();
        assertThat(MiniMaxEndpoint.supports(local + "/v1/")).isTrue();
        assertThat(MiniMaxEndpoint.v1BaseUrl(local + "/v2/")).isEqualTo(local + "/v1");
        for (String invalid : List.of("ftp://gateway.lan", "https://user@gateway.lan", "http://host:99999",
                local + "?key=abc", local + "#fragment")) {
            assertThat(MiniMaxEndpoint.supports(invalid)).isFalse();
        }
    }
}
