package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.blueprint.ModelSnapshot;
import com.manga.agent.model.AgentChatParameters;
import com.manga.agent.model.OpenAiCompatibleChatModelProvider;
import com.manga.agent.model.websearch.ModelWebSearchParameterResolver;
import com.manga.common.enums.AiProviderType;
import com.manga.common.exception.BusinessException;
import com.manga.config.properties.ExternalHttpProperties;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.AiProviderConfig;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.sun.net.httpserver.HttpServer;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProjectModelClientTests {
    private final ObjectMapper json = new ObjectMapper();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private final StringBuilder analysis = new StringBuilder();
    private final StringBuilder answer = new StringBuilder();
    private final ProjectModelClient client = new ProjectModelClient(
            new ExternalHttpClientFactory(new ExternalHttpProperties(null, null)), json,
            new AgentChatParameters(ModelWebSearchParameterResolver.defaults(), 65536));
    private HttpServer server;
    private volatile String reply;
    private volatile int status = 200;
    private volatile int drop;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(json.readTree(exchange.getRequestBody()));
                if (requests.size() <= drop) return;
                byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type",
                        reply.startsWith("data:") ? "text/event-stream" : "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void recoversAnEarlyDisconnectAndKeepsStreamedAnalysisOutsideTheJson() {
        drop = 1;
        reply = """
                data: {"choices":[{"delta":{"reasoning_content":"先读"}}]}

                data: {"choices":[{"delta":{"reasoning_content":"场景"}}]}

                data: {"choices":[{"delta":{"content":"{\\\"description\\\":"}}]}

                data: {"choices":[{"delta":{"content":"\\\"小湖\\\"}"},"finish_reason":"stop"}]}

                data: [DONE]

                """;
        assertThat(complete(AiProviderType.DEEPSEEK).path("description").textValue()).isEqualTo("小湖");
        assertThat(analysis.toString()).isEqualTo("先读场景");
        assertThat(requests).hasSize(2);
        assertThat(requests.getFirst()).isEqualTo(requests.getLast());
        assertThat(requests.getFirst().path("stream").asBoolean()).isTrue();
        assertThat(requests.getFirst().path("max_tokens").asInt()).isEqualTo(65536);
    }

    @Test
    void stopsAfterOneReconnect() {
        drop = 2;
        assertThatThrownBy(() -> complete(AiProviderType.DEEPSEEK)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("连接中断");
        assertThat(requests).hasSize(2);
    }

    @Test
    void doesNotResubmitPartialGenerationOrAcceptIncompleteStream() {
        reply = "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"片段\",\"content\":\"{}\"}}]}\n\n";
        assertThatThrownBy(() -> complete(AiProviderType.DEEPSEEK)).hasMessageContaining("提前结束");
        assertThat(requests).hasSize(1);
        assertThat(analysis.toString()).isEqualTo("片段");
    }

    @Test
    void savesProviderAnalysisEvenWhenTruncatedWithoutPublishingPartialContent() {
        reply = """
                {"choices":[{"finish_reason":"length","message":{"reasoning_content":"供应商分析","content":"{}"}}]}
                """;
        assertThatThrownBy(() -> complete(AiProviderType.DEEPSEEK)).hasMessageContaining("截断");
        assertThat(analysis.toString()).isEqualTo("供应商分析");
        assertThat(requests).hasSize(1);
    }

    @Test
    void agnesStoryAndAssistantUseTheSameChatEndpoint() {
        reply = """
                {"choices":[{"message":{"content":"{}"}}]}
                """;
        assertThat(complete(AiProviderType.AGNES).isObject()).isTrue();
        reply = """
                data: {"id":"test","model":"my-chat-model","choices":[{"index":0,"delta":{"role":"assistant","content":"你好"},"finish_reason":"stop"}]}

                data: [DONE]

                """;
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        var saved = AiProviderConfig.builder().providerType(AiProviderType.AGNES).build();
        var snapshot = new ModelSnapshot(1L, AiProviderType.AGNES, url, "my-chat-model", "fp", 32768);
        try (var model = new OpenAiCompatibleChatModelProvider().create(saved, snapshot, "test", null)) {
            var user = Msg.builderForRole(MsgRole.USER).name("user").textContent("你好").build();
            assertThat(model.model().stream(List.of(user), List.of(), null).collectList().block(Duration.ofSeconds(8)))
                    .isNotEmpty();
        }
        assertThat(requests).hasSize(2);
        assertThat(requests.getLast().path("model").asText()).isEqualTo("my-chat-model");
        assertThat(requests.getLast().path("stream").asBoolean()).isTrue();
    }

    @Test
    void readsNonStreamingOutputAndSeparateAnalysis() {
        reply = """
                {"choices":[{"message":{"reasoning_details":[{"text":"分析文本"}],"content":"{\\\"result\\\":true}"}}]}
                """;
        assertThat(complete(AiProviderType.MINIMAX).path("result").asBoolean()).isTrue();
        assertThat(analysis.toString()).isEqualTo("分析文本");
        assertThat(answer.toString()).isEqualTo("{\"result\":true}");
        assertThat(requests.getFirst().path("reasoning_split").asBoolean()).isTrue();
        assertThat(requests.getFirst().has("stream")).isFalse();
    }

    @Test
    void distinguishesMalformedContentEmptyAnswersAndHttpFailuresWithoutLeakingProviderText() {
        reply = """
                {"choices":[{"message":{"content":"{私人资料"}}]}
                """;
        assertThatThrownBy(() -> complete(AiProviderType.OPENAI)).hasMessageContaining("JSON").hasMessageNotContaining("私人资料");
        assertThat(answer.toString()).isEqualTo("{私人资料");
        assertThat(requests.getFirst().path("max_completion_tokens").asInt()).isEqualTo(65536);
        reply = """
                {"choices":[{"message":{"content":""}}]}
                """;
        assertThatThrownBy(() -> complete(AiProviderType.OPENAI)).hasMessageContaining("未返回正文");
        status = 429;
        reply = "private token";
        assertThatThrownBy(() -> complete(AiProviderType.OPENAI)).hasMessageContaining("429").hasMessageNotContaining("private token");
        assertThat(requests).hasSize(3);
    }

    private JsonNode complete(AiProviderType provider) {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        var config = new ResolvedAiProviderConfig(1L, provider, url, "fake", "test", null, null, null, null, null);
        return client.complete(config, List.of(Map.of("role", "user", "content", "模型测试")), 0.3, false, analysis::append, answer::append);
    }
}
