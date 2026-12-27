package com.manga.agent.application;

import com.manga.agent.capability.InMemoryCapabilitySchemaStore;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.capability.CapabilityName;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.service.ScreenplayService;
import com.manga.common.enums.StoryStatus;
import java.util.concurrent.atomic.AtomicLong;
import com.manga.agent.harness.SessionGateLease;
import com.manga.agent.harness.SessionSerialGate;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.entity.AiProviderConfig;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.service.ProjectAssetService;
import com.manga.service.ProjectScriptService;
import com.manga.service.security.SecretCipher;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 用本机流式模型响应验证 AgentScope 真正执行两次工具调用，并将章节资产写入数据库。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:asset_protocol;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
class ChapterAssetToolProtocolTests {
    @Autowired JdbcTemplate db;
    @Autowired ScreenplayService screenplay;
    @Autowired RunAdmissionService admission;
    @Autowired ProjectScriptService scripts;
    @Autowired ChapterAssetExtraction extraction;
    @Autowired ProjectAssetService assets;
    @Autowired AiProviderConfigRepository configs;
    @Autowired SecretCipher cipher;
    @Autowired ObjectMapper json;
    @MockitoBean SessionSerialGate gate;

    @Test
    void runsTheAdvertisedToolsThroughChatCompletions() throws Exception {
        var requests = new CopyOnWriteArrayList<String>();
        var storyRequests = new CopyOnWriteArrayList<String>();
        var revision = new AtomicLong();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if (!json.readTree(request).has("tools")) {
                    storyRequests.add(request);
                    String result = storyRequests.size() == 1 ? """
                            {"overview":{"story":"渡口相遇","world":"古代","plot":"拾铃","characters":"阿宁","clues":"铜铃"},
                             "summary":"拾铃","ending":"铃响"}
                            """ : """
                            {"synopsis":"阿宁拾铃","scenes":[{"title":"渡口","realityMode":"PHYSICAL",
                            "content":[{"type":"ACTION","text":"阿宁弯腰捡起一只铜铃。"}]}]}
                            """;
                    byte[] data = json.writeValueAsBytes(Map.of("choices", List.of(Map.of("message", Map.of("content", result)))));
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, data.length);
                    exchange.getResponseBody().write(data);
                    return;
                }
                requests.add(request);
                boolean read = requests.size() == 1;
                String tool = (read ? CapabilityName.READ_CHAPTER_ASSET_CONTEXT : CapabilityName.REGISTER_CHAPTER_ASSETS).code();
                String args = read ? "{}" : """
                        {"revision":%d,"synopsis":"阿宁拾起铜铃。","assets":[{"assetKind":"PROP",
                        "fields":{"displayName":"铜铃","materialDescription":"铜"}}]}
                        """.formatted(revision.get());
                var call = Map.of("index", 0, "id", "tool-" + requests.size(), "type", "function",
                        "function", Map.of("name", tool, "arguments", args));
                String chunk = json.writeValueAsString(Map.of("id", "reply-" + requests.size(),
                        "object", "chat.completion.chunk", "created", 1, "model", "test-model", "choices",
                        List.of(Map.of("index", 0, "delta", Map.of("role", "assistant", "tool_calls", List.of(call)),
                                "finish_reason", "tool_calls"))));
                byte[] body = ("data: " + chunk + "\n\ndata: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            when(gate.acquire(anyString())).thenReturn(mock(SessionGateLease.class));
            configs.create(AiProviderConfig.builder().ownerUserId(1L).name("local fixture").defaultConfig(true).enabled(true)
                    .providerType(AiProviderType.OPENAI_COMPATIBLE).modelType(AiModelType.TEXT)
                    .baseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1").defaultModel("test-model")
                    .apiKeyCiphertext(cipher.encrypt("fixture")).createdBy("test").updatedBy("test").build());
            db.update("INSERT INTO manga_project(owner_user_id,name,created_by,updated_by) VALUES(1,'协议测试','test','test')");
            long project = db.queryForObject("SELECT id FROM manga_project WHERE name='协议测试'", Long.class);
            long chapter = scripts.createTaskChapter(project, "初遇", null, "阿宁拾起一只铜铃。", "TXT", 1, 1, "test").getId();
            var state = await().atMost(Duration.ofSeconds(12)).until(() -> screenplay.read(project, chapter, 1),
                    view -> view.ready() || view.analysis().status() == StoryStatus.FAILED || view.writing().status() == StoryStatus.FAILED);
            assertThat(state.ready()).as("%s %s", state.analysis(), state.writing()).isTrue();
            assertThat(storyRequests).hasSize(2);
            assertThat(storyRequests.getLast()).contains("渡口相遇", "阿宁拾起一只铜铃。");
            assertThat(requests).isEmpty();
            revision.set(state.version());
            admission.admit(StartCreativeRunCommand.manual(1L, "extract-after-script", project,
                    CreativeOperationType.EXTRACT_CHAPTER_ASSETS, new CreativeResourceReference(CreativeResourceType.CHAPTER, chapter),
                    AgentPermissionPolicy.AUTOMATION, "手动识别"));
            var attempt = await().atMost(Duration.ofSeconds(30)).until(() -> extraction.latest(project, chapter, 1),
                    run -> run != null && run.status().isTerminal());
            assertThat(attempt.status()).as(attempt.errorMessage()).isEqualTo(CreativeRunStatus.COMPLETED);
            assertThat(requests.size()).isGreaterThanOrEqualTo(2);
            assertThat(requests.get(0)).contains(CapabilityName.REGISTER_CHAPTER_ASSETS.code());
            assertThat(requests.get(1)).contains("阿宁弯腰捡起一只铜铃。");
            assertThat(assets.chapter(project, chapter, 1).getFirst().fields().materialDescription()).isEqualTo("铜");
        } finally {
            server.stop(0);
        }
    }
}
