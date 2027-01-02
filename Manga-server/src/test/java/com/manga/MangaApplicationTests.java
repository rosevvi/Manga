package com.manga;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.CreativeAgentTestSupport;
import com.manga.agent.application.CancelCreativeRunCommand;
import com.manga.agent.application.CreativeRunStartResult;
import com.manga.agent.application.CreativeRuntime;
import com.manga.agent.application.StartCreativeRunCommand;
import com.manga.agent.blueprint.AgentBlueprintCompiler;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.capability.InMemoryCapabilitySchemaStore;
import com.manga.agent.changeset.ApprovalDecision;
import com.manga.agent.changeset.ChangeSetApprovalService;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.generation.FakeImageProvider;
import com.manga.agent.generation.GenerationError;
import com.manga.agent.generation.GenerationException;
import com.manga.agent.generation.GenerationJobService;
import com.manga.agent.harness.MangaAgentInvoker;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.UserRole;
import com.manga.dto.AgentModelPreference;
import com.manga.dto.ScriptBlock;
import com.manga.dto.ScreenplayEdit;
import com.manga.service.ProjectScriptService;
import com.manga.service.StoryAgentClient;
import com.manga.service.StoryProduction;
import com.manga.service.StoryOverviewService;
import com.manga.entity.CreativeRun;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.service.AssetImageHistoryService;
import com.manga.service.ProjectTimelineQuery;
import com.manga.service.ProjectModelClient;
import com.manga.service.ProjectRevisionService;
import com.manga.service.ScreenplayService;
import com.manga.service.TokenService;
import com.manga.service.security.SecretCipher;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.state.AgentState;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.VersionedState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;

import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 验证应用上下文能够正常创建。
 */
@SpringBootTest(properties = {"manga.creative.generation.poll-interval=50ms", "manga.upload.directory=target/test-media",
        "manga.creative.generation.fake-duration=50ms", "manga.creative.generation.scan-interval=100ms",
        "spring.datasource.url=jdbc:h2:mem:manga_application;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
class MangaApplicationTests {
    @MockitoBean
    private AgentBlueprintCompiler blueprintCompiler;
    @MockitoBean
    private MangaAgentInvoker invoker;
    @MockitoBean
    private ProjectModelClient modelClient;
    @Autowired
    private CreativeRunRepository runRepository;
    @Autowired
    private AiProviderConfigRepository configs;
    @Autowired
    private StoryAgentClient storyAgents;
    @Autowired
    private AgentStateSessionService stateSessions;
    @Autowired
    private ChangeSetApprovalService changeSetApprovals;
    @Autowired
    private SecretCipher secretCipher;
    @Autowired
    private TokenService tokenService;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private AssetImageHistoryService images;
    @Autowired
    private ProjectTimelineQuery timeline;
    @MockitoSpyBean
    private FakeImageProvider imageProvider;
    @Autowired
    private GenerationJobService generationJobs;
    @Autowired
    private ScreenplayService screenplay;
    @Autowired
    private StoryProduction production;
    @Autowired
    private ProjectScriptService scripts;
    @Autowired
    private StoryOverviewService stories;
    @Autowired
    private ProjectRevisionService revisions;

    /** 在辅助档按审批生成图片，在完全访问档直接生成。两种入口均只提交一次并发布到资产。 */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void assetImageOnlyAutoApprovesWithFullAccess(boolean fullAccess) throws Exception {
        long userId = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String name = "image-policy-" + UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO manga_project (owner_user_id, name, created_by, updated_by) VALUES (?, ?, 'test', 'test')", userId, name);
        long projectId = jdbcTemplate.queryForObject("SELECT id FROM manga_project WHERE name = ?", Long.class, name);
        long visual = createVisual(projectId);
        var started = creativeRuntime.start(StartCreativeRunCommand.manual(userId, UUID.randomUUID().toString(),
                projectId, CreativeOperationType.GENERATE_ASSET_IMAGE,
                new CreativeResourceReference(CreativeResourceType.ASSET_VISUAL, visual),
                AgentPermissionPolicy.PROPOSE_CHANGES, "为角色生成设定图", true, fullAccess));
        if (!fullAccess) {
            awaitRunStatus(started.runId(), CreativeRunStatus.WAITING);
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM manga_generation_job WHERE run_id = ?",
                    Integer.class, started.runId())).isZero();
            String changeSet = jdbcTemplate.queryForObject(
                    "SELECT change_set_id FROM manga_creative_change_set WHERE run_id = ?", String.class, started.runId());
            changeSetApprovals.decide(changeSet, userId, ApprovalDecision.APPROVE, "确认生成");
            changeSetApprovals.decide(changeSet, userId, ApprovalDecision.APPROVE, "再次确认");
        }
        awaitRunStatus(started.runId(), CreativeRunStatus.COMPLETED, 15000L);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM manga_creative_change_set WHERE run_id = ?",
                String.class, started.runId())).isEqualTo("APPLIED");
        String job = jdbcTemplate.queryForObject("SELECT job_id FROM manga_generation_job WHERE run_id = ?",
                String.class, started.runId());
        long artifact = jdbcTemplate.queryForObject("SELECT id FROM manga_creative_artifact WHERE job_id = ?", Long.class, job);
        assertThat(jdbcTemplate.queryForObject("SELECT current_artifact_id FROM manga_asset_visual WHERE id = ?",
                Long.class, visual)).isEqualTo(artifact);
        assertThat(images.candidates(projectId, userId, visual).getFirst().generation().prompt()).isEqualTo("角色正面立绘");
        var turns = timeline.read(projectId, userId, null).items();
        assertThat(turns).hasSize(1);
        assertThat(turns.getFirst().getContent()).contains("角色正面立绘");
        assertThat(turns.getFirst().getRunId()).isEqualTo(started.runId());
        assertThat(turns.getFirst().getStages().getFirst().getStatus()).isEqualTo("COMPLETED");
        assertThat(turns.getFirst().getStages().getFirst().getModel()).isNotBlank();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void closesUnknownSubmissionWithoutResubmission(boolean manual) throws Exception {
        doThrow(new GenerationException(GenerationError.SUBMISSION_UNKNOWN, "未收到响应")).when(imageProvider).submit(any());
        long userId = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String name = "unknown-image-" + UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO manga_project (owner_user_id, name, created_by, updated_by) VALUES (?, ?, 'test', 'test')", userId, name);
        long projectId = jdbcTemplate.queryForObject("SELECT id FROM manga_project WHERE name = ?", Long.class, name);
        String runId = creativeRuntime.start(StartCreativeRunCommand.manual(userId, UUID.randomUUID().toString(),
                projectId, CreativeOperationType.GENERATE_ASSET_IMAGE,
                new CreativeResourceReference(CreativeResourceType.ASSET_VISUAL, createVisual(projectId)),
                AgentPermissionPolicy.PROPOSE_CHANGES, "生成设定图", true, true)).runId();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var turn = timeline.read(projectId, userId, null).items().getFirst();
            assertThat(turn.getStatus()).isEqualTo("UNKNOWN");
            assertThat(turn.getStages().getFirst().getStatus()).isEqualTo("UNKNOWN");
        });
        String jobId = jdbcTemplate.queryForObject("""
                SELECT job_id FROM manga_generation_job WHERE run_id = ? AND error_message = '未收到响应'
                AND next_action_at > CURRENT_TIMESTAMP
                """, String.class, runId);
        if (manual) {
            generationJobs.acknowledgeUnknown(jobId, userId, "已核对");
        } else {
            jdbcTemplate.update("""
                    UPDATE manga_generation_job SET submitted_at = DATEADD('DAY', -2, CURRENT_TIMESTAMP),
                    next_action_at = CURRENT_TIMESTAMP WHERE job_id = ?
                    """, jobId);
        }
        awaitRunStatus(runId, CreativeRunStatus.FAILED, 10000L);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT reconciled_at IS NOT NULL FROM manga_generation_job WHERE job_id = ? AND status = 'FAILED'
                AND attempts = 1 AND finished_at IS NOT NULL AND error_code = 'GENERATION_SUBMISSION_UNKNOWN'
                """, Boolean.class, jobId)).isEqualTo(manual);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM manga_generation_submission_outbox WHERE job_id = ?",
                String.class, jobId)).isEqualTo("DONE");
        assertThat(timeline.read(projectId, userId, null).items().getFirst().getStatus()).isEqualTo("FAILED");
        verify(imageProvider).submit(any());
        verify(imageProvider, never()).query(any());
    }

    private long createVisual(long project) {
        jdbcTemplate.update("""
                INSERT INTO manga_project_asset (project_id, asset_kind, display_name, created_by, updated_by)
                VALUES (?, 'CHARACTER', '陆江仙', 'test', 'test')
                """, project);
        long asset = jdbcTemplate.queryForObject("SELECT id FROM manga_project_asset WHERE project_id=?", Long.class, project);
        jdbcTemplate.update("""
                INSERT INTO manga_asset_visual (project_asset_id, visual_kind, display_name, prompt,
                    image_width, image_height, provider, model_name, created_by, updated_by)
                VALUES (?, 'FRONT', '本体', '角色正面立绘', 1024, 1024, 'FAKE', 'fake-image', 'test', 'test')
                """, asset);
        return jdbcTemplate.queryForObject("SELECT id FROM manga_asset_visual WHERE project_asset_id=?", Long.class, asset);
    }

    @Test
    @Transactional
    void agentModelPreferencesArePrivateAndFollowTheLatestDefaultWhenCleared() throws Exception {
        long user = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String auth = "Bearer " + tokenService.issue(user, "admin", "Admin", Set.of(UserRole.ADMIN), null, false).accessToken();
        String endpoint = "/api/v1/agent-profiles/model-settings";
        String insert = """
                INSERT INTO manga_ai_provider_config (owner_user_id, name, provider_type, model_type, base_url,
                    default_model, api_key_ciphertext, enabled, default_config, created_by, updated_by)
                VALUES (?, ?, 'OPENAI', ?, 'https://example.test', ?, ?, TRUE, ?, 'test', 'test')
                """;
        String secret = secretCipher.encrypt("test-secret");
        jdbcTemplate.update(insert, user, "default-chat", "TEXT", "chat", secret, true);
        jdbcTemplate.update(insert, user, "writer", "TEXT", "writer", secret, false);
        jdbcTemplate.update(insert, user, "illustrator", "IMAGE", "image", secret, false);
        long writer = jdbcTemplate.queryForObject("SELECT id FROM manga_ai_provider_config WHERE name='writer'", Long.class);
        long image = jdbcTemplate.queryForObject("SELECT id FROM manga_ai_provider_config WHERE name='illustrator'", Long.class);
        long original = configs.findDefaultOwnedBy(user).orElseThrow().getId();

        jdbcTemplate.update("""
                INSERT INTO manga_user(username, display_name, status, created_by, updated_by)
                VALUES ('other-model-owner', 'Other', 'ACTIVE', 'test', 'test')
                """);
        Long other = jdbcTemplate.queryForObject("SELECT id FROM manga_user WHERE username='other-model-owner'", Long.class);
        jdbcTemplate.update(insert, other, "other-writer", "TEXT", "private", secret, true);
        Long foreign = jdbcTemplate.queryForObject("SELECT id FROM manga_ai_provider_config WHERE owner_user_id=?", Long.class, other);

        var key = AgentProfileKey.SCREENWRITER;
        assertThat(configs.findForAgent(user, key).orElseThrow().getId()).isEqualTo(original);
        String change = "{\"profileKey\":\"screenwriter\",\"configId\":%s}";
        mockMvc.perform(put(endpoint).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(change.formatted(image))).andExpect(status().isBadRequest());
        mockMvc.perform(put(endpoint).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(change.formatted(foreign))).andExpect(status().isBadRequest());
        mockMvc.perform(put(endpoint).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(change.formatted(writer))).andExpect(status().isOk());
        mockMvc.perform(get(endpoint).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.profileKey=='screenwriter')].configId", org.hamcrest.Matchers.contains((int) writer)))
                .andExpect(jsonPath("$.data[0].systemPrompt").doesNotExist());
        assertThat(configs.findForAgent(user, key).orElseThrow().getId()).isEqualTo(writer);
        assertThat(configs.findForAgent(user, AgentProfileKey.STORY_ANALYST).orElseThrow().getId()).isEqualTo(original);
        assertThat(storyAgents.prepare(key, user).model()).isEqualTo("writer");
        assertThat(storyAgents.prepare(AgentProfileKey.STORY_ANALYST, user).model()).isEqualTo("chat");
        assertThat(storyAgents.prepare(key, other).model()).isEqualTo("private");
        assertThat(configs.agentPreferences(other)).isEmpty();
        mockMvc.perform(put(endpoint).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(change.formatted(original))).andExpect(status().isOk());
        configs.clearDefault(user, AiModelType.TEXT, "test");
        configs.setDefault(writer, user, "test");
        assertThat(configs.findForAgent(user, key).orElseThrow().getId()).isEqualTo(original);
        mockMvc.perform(put(endpoint).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(change.formatted("null"))).andExpect(status().isOk());
        assertThat(configs.findForAgent(user, key).orElseThrow().getId()).isEqualTo(writer);

        var chosen = configs.findOwnedById(original, user).orElseThrow();
        var preference = new AgentModelPreference(key.code(), original);
        configs.saveAgentPreference(user, preference);
        chosen.setEnabled(false);
        configs.update(chosen, user);
        assertThat(configs.agentPreferences(user)).doesNotContainKey(key.code());
        chosen.setEnabled(true);
        configs.update(chosen, user);
        configs.saveAgentPreference(user, preference);
        configs.delete(original);
        assertThat(configs.agentPreferences(user)).doesNotContainKey(key.code());
    }

    @Test
    @Transactional
    void unsupportedModelAndProviderNeverExposeStoredCredentials() throws Exception {
        long userId = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String name = "unavailable-" + UUID.randomUUID();
        String ciphertext = secretCipher.encrypt("test-secret");
        String token = tokenService.issue(userId, "admin", "Admin", Set.of(UserRole.ADMIN), null, false).accessToken();
        String insert = """
                INSERT INTO manga_ai_provider_config (owner_user_id, name, provider_type, model_type, base_url,
                    default_model, api_key_ciphertext, enabled, default_config, created_by, updated_by)
                VALUES (?, ?, ?, ?, 'https://example.test', 'test-model', ?, TRUE, TRUE, 'test', 'test')
                """;
        jdbcTemplate.update(insert, userId, name, "DEEPSEEK", "TEXT", ciphertext);
        jdbcTemplate.update(insert, userId, name + "-provider", "UNREGISTERED", "TEXT", ciphertext);
        jdbcTemplate.update(insert, userId, name + "-model", "DEEPSEEK", "IMAGE", ciphertext);
        var hidden = jdbcTemplate.queryForList("SELECT id FROM manga_ai_provider_config WHERE name LIKE ?",
                Long.class, name + "-%");
        assertThat(configs.findAllOwnedBy(userId)).noneMatch(config -> hidden.contains(config.getId()));
        assertThat(configs.findDefaultOwnedBy(userId).orElseThrow().getName()).isEqualTo(name);
        assertThat(hidden).hasSize(2);
        for (long id : hidden) {
            assertThat(configs.findOwnedById(id, userId)).isEmpty();
            assertThat(configs.findById(id)).isEmpty();
            mockMvc.perform(post("/api/v1/ai-provider-configs/" + id + "/reveal-key")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isNotFound());
            assertThat(jdbcTemplate.queryForObject("SELECT api_key_ciphertext FROM manga_ai_provider_config WHERE id = ?",
                    String.class, id)).isEqualTo(ciphertext);
        }
    }

    /** 验证密钥必须显式查看、响应不缓存，查看后普通保存不会把遮罩写入密文。 */
    @Test
    void revealKeyChecksOwnershipAndPreservesSavedValue() throws Exception {
        long userId = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String name = "key-display-" + UUID.randomUUID();
        String testSecret = "sk-test-only-not-a-real-credential";
        jdbcTemplate.update("""
                INSERT INTO manga_ai_provider_config (owner_user_id, name, provider_type, model_type, base_url,
                    default_model, api_key_ciphertext, enabled, default_config, created_by, updated_by)
                VALUES (?, ?, 'DEEPSEEK', 'TEXT', 'https://example.test', 'test-model', ?, TRUE, FALSE, 'test', 'test')
                """, userId, name, secretCipher.encrypt(testSecret));
        Long configId = jdbcTemplate.queryForObject("SELECT id FROM manga_ai_provider_config WHERE name = ?", Long.class, name);
        String token = tokenService.issue(userId, "admin", "Admin", Set.of(UserRole.ADMIN), null, false).accessToken();
        String path = "/api/v1/ai-provider-configs/" + configId;
        mockMvc.perform(post(path + "/reveal-key").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.apiKey").value(testSecret));
        String other = tokenService.issue(userId + 1000, "other", "Other", Set.of(UserRole.USER), null, false).accessToken();
        mockMvc.perform(post(path + "/reveal-key").header("Authorization", "Bearer " + other)).andExpect(status().isNotFound());
        mockMvc.perform(post(path + "/reveal-key")).andExpect(status().isUnauthorized());
        mockMvc.perform(put(path).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","providerType":"DEEPSEEK","modelType":"TEXT","baseUrl":"https://example.test",
                                 "defaultModel":"test-model","apiKey":null,"proxyType":"NONE","enabled":true,"defaultConfig":false,
                                 "callTimeout":"HOURS_2"}
                                """.formatted(name))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.callTimeout").value("HOURS_2"));
        mockMvc.perform(get("/api/v1/ai-provider-configs").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == " + configId + ")].callTimeout",
                        org.hamcrest.Matchers.contains("HOURS_2")));
        String ciphertext = jdbcTemplate.queryForObject("SELECT api_key_ciphertext FROM manga_ai_provider_config WHERE id = ?", String.class, configId);
        assertThat(secretCipher.decrypt(ciphertext)).isEqualTo(testSecret);
    }

    /** 时间线分页重复读取稳定，并且不能读取其他用户的执行记录。 */
    @Test
    void timelineRestoresOrderedHistoryAndChecksOwnership() throws Exception {
        long userId = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        var started = creativeRuntime.start(StartCreativeRunCommand.conversation(userId,
                UUID.randomUUID().toString(), null, null, "验证安全时间线"));
        awaitRunStatus(started.runId(), CreativeRunStatus.COMPLETED);
        String token = tokenService.issue(userId, "admin", "Admin", Set.of(UserRole.ADMIN), null, false).accessToken();
        String path = "/api/v1/creative-runs/" + started.runId() + "/timeline";
        String first = mockMvc.perform(get(path).param("limit", "2").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.hasMore").value(true))
                .andReturn().getResponse().getContentAsString();
        String repeated = mockMvc.perform(get(path).param("limit", "2").header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(repeated).get("data")).isEqualTo(objectMapper.readTree(first).get("data"));
        long cursor = objectMapper.readTree(first).path("data").path("throughSequence").asLong();
        String second = mockMvc.perform(get(path).param("afterSequence", String.valueOf(cursor)).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(second).path("data").path("items").get(0).path("sequence").asLong()).isGreaterThan(cursor);
        assertThat(second).doesNotContain("systemPrompt", "blueprintSnapshot", "apiKey");
        String other = tokenService.issue(userId + 1000, "other", "Other", Set.of(UserRole.USER), null, false).accessToken();
        mockMvc.perform(get(path).header("Authorization", "Bearer " + other)).andExpect(status().isForbidden());
    }

    /** 只替换外部模型边界，受理、投影、数据库和执行器仍使用真实实现。 */
    @BeforeEach
    void prepareModelBoundary() {
        when(blueprintCompiler.compile(any()))
                .thenReturn(CreativeAgentTestSupport.blueprint());
        when(invoker.invokeUntil(any(),
                any(), any(), any()))
                .thenReturn(Flux.just(
                        new TextBlockDeltaEvent("reply", "block", "测试回答"))
                        .delayElements(Duration.ofMillis(150)).cast(AgentEvent.class));
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CreativeRuntime creativeRuntime;

    @Autowired
    private AgentStateStore agentStateStore;

    /**
     * 确认基础 Bean 配置不存在启动错误。
     */
    @Test
    void contextLoads() {
    }

    /** 本地上传接口返回的公开路径可以通过静态媒体路由读取相同图片。 */
    @Test
    void servesUploadedImageFromLocalStorage() throws Exception {
        long userId = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String token = tokenService.issue(userId, "admin", "Admin", Set.of(UserRole.ADMIN), null, false).accessToken();
        byte[] png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jR1sAAAAASUVORK5CYII=");
        var uploaded = mockMvc.perform(multipart("/api/v1/uploads/images")
                        .file(new MockMultipartFile("file", "sample.png", MediaType.IMAGE_PNG_VALUE, png))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        var data = objectMapper.readTree(uploaded.getResponse().getContentAsString()).path("data");
        String path = data.path("path").asText();
        assertThat(path).startsWith("/uploads/images/").endsWith(".png");
        assertThat(data.path("previewUrl").asText()).isEqualTo(path);
        mockMvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG)).andExpect(content().bytes(png));
    }

    @Test
    void flywayCreatesCreativeRunTable() {
        Integer tableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME) = 'manga_creative_run'",
                Integer.class);
        Integer migrationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE", Integer.class);
        Integer triggerColumnCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.COLUMNS
                WHERE LOWER(TABLE_NAME) = 'manga_creative_run'
                  AND LOWER(COLUMN_NAME) IN ('trigger_source', 'operation_type', 'target_type', 'target_id')
                """, Integer.class);
        Integer contractColumnCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.COLUMNS
                WHERE LOWER(TABLE_NAME) = 'manga_creative_run'
                  AND LOWER(COLUMN_NAME) IN (
                    'request_id', 'engine_version', 'workflow_type', 'workflow_version',
                    'request_fingerprint', 'permission_policy', 'terminal_sequence', 'cancel_requested_at'
                  )
                """, Integer.class);
        String conversationNullable = jdbcTemplate.queryForObject("""
                SELECT IS_NULLABLE
                FROM INFORMATION_SCHEMA.COLUMNS
                WHERE LOWER(TABLE_NAME) = 'manga_creative_run'
                  AND LOWER(COLUMN_NAME) = 'conversation_id'
                """, String.class);

        assertThat(tableCount).isEqualTo(1);
        assertThat(migrationCount).isPositive();
        assertThat(triggerColumnCount).isEqualTo(4);
        assertThat(contractColumnCount).isEqualTo(8);
        assertThat(conversationNullable).isEqualTo("YES");
    }

    /**
     * 确认阶段 0 创作运行表全部创建，并具有完整审计字段和状态约束。
     */
    @Test
    void flywayCreatesCreativeRuntimeContractTables() {
        List<String> expectedTables = List.of(
                "manga_creative_conversation",
                "manga_creative_message",
                "manga_creative_run",
                "manga_creative_step",
                "manga_creative_dispatch_outbox",
                "manga_creative_change_set",
                "manga_creative_approval",
                "manga_creative_event"
        );
        List<String> actualTables = jdbcTemplate.queryForList("""
                SELECT LOWER(TABLE_NAME)
                FROM INFORMATION_SCHEMA.TABLES
                WHERE LOWER(TABLE_NAME) LIKE 'manga_creative_%'
                """, String.class);

        assertThat(actualTables).containsAll(expectedTables);
        for (String tableName : expectedTables) {
            Integer auditColumnCount = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM INFORMATION_SCHEMA.COLUMNS
                    WHERE LOWER(TABLE_NAME) = ?
                      AND LOWER(COLUMN_NAME) IN ('created_at', 'updated_at', 'created_by', 'updated_by')
                    """, Integer.class, tableName);
            assertThat(auditColumnCount).as("audit columns of %s", tableName).isEqualTo(4);
        }

        Integer checkConstraintCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
                WHERE LOWER(TABLE_NAME) = 'manga_creative_run'
                  AND CONSTRAINT_TYPE = 'CHECK'
                """, Integer.class);
        assertThat(checkConstraintCount).isGreaterThanOrEqualTo(4);
    }

    /** 同一服务商可分别配置对话和生图，Agent 与生图入口只展示各自的模型。 */
    @Test
    @Transactional
    void agnesSupportsSeparateTextAndImageConfigurations() throws Exception {
        long userId = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String authorization = "Bearer " + tokenService.issue(userId, "admin", "Admin", Set.of(UserRole.ADMIN), null, false).accessToken();
        String configPath = "/api/v1/ai-provider-configs";
        String options = mockMvc.perform(get(configPath + "/providers").header("Authorization", authorization))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var agnes = objectMapper.readTree(options).path("data").valueStream()
                .filter(option -> "AGNES".equals(option.path("providerType").asText())).findFirst().orElseThrow();
        assertThat(agnes.path("capabilities").valueStream().map(value -> value.asText())).containsExactly("TEXT", "IMAGE");

        String config = """
                {"name":"%s","providerType":"AGNES","modelType":"%s","baseUrl":"https://api.agnes-ai.cn/v1",
                 "defaultModel":"%s","apiKey":"test-only","enabled":true}
                """;
        String missingModel = config.formatted("agnes-chat", "TEXT", "   ");
        mockMvc.perform(post(configPath).header("Authorization", authorization).contentType(MediaType.APPLICATION_JSON)
                        .content(missingModel))
                .andExpect(status().isBadRequest());
        String text = mockMvc.perform(post(configPath).header("Authorization", authorization).contentType(MediaType.APPLICATION_JSON)
                        .content(config.formatted("agnes-chat", "TEXT", "my-chat-model")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.modelType").value("TEXT"))
                .andReturn().getResponse().getContentAsString();
        long textId = objectMapper.readTree(text).at("/data/id").asLong();
        mockMvc.perform(put(configPath + "/" + textId).header("Authorization", authorization).contentType(MediaType.APPLICATION_JSON)
                        .content(missingModel))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(configPath).header("Authorization", authorization).contentType(MediaType.APPLICATION_JSON)
                        .content(config.formatted("agnes-image", "IMAGE", "agnes-image-2.5-flash")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.modelType").value("IMAGE"));

        mockMvc.perform(get("/api/v1/agent-profiles/model-options").header("Authorization", authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.name=='agnes-chat')].model", org.hamcrest.Matchers.contains("my-chat-model")))
                .andExpect(jsonPath("$.data[?(@.name=='agnes-image')]").isEmpty());
        mockMvc.perform(put("/api/v1/agent-profiles/model-settings").header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"profileKey":"screenwriter","configId":%d}
                                """.formatted(textId)))
                .andExpect(status().isOk());
        assertThat(storyAgents.prepare(AgentProfileKey.SCREENWRITER, userId).model()).isEqualTo("my-chat-model");

        String images = mockMvc.perform(get("/api/v1/generation-jobs/options").header("Authorization", authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[?(@.name=='agnes-chat')]").isEmpty())
                .andReturn().getResponse().getContentAsString();
        var image = objectMapper.readTree(images).path("data").valueStream()
                .filter(option -> "agnes-image".equals(option.path("name").asText())).findFirst().orElseThrow();
        assertThat(image.path("provider").asText()).isEqualTo("AGNES");
        assertThat(image.has("estimatedCost")).isFalse();
        assertThat(image.has("currency")).isFalse();
        assertThat(image.path("sizes").valueStream().map(size -> size.asText()))
                .containsExactly("1024x1024", "1248x832", "832x1248");
    }

    @Test
    @Transactional
    void imagePromptCanRequestAnotherFormWithoutChangingTheAssetOrGeneratingAnImage() throws Exception {
        long user = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String auth = "Bearer " + tokenService.issue(user, "admin", "Admin", Set.of(UserRole.ADMIN), null, false).accessToken();
        jdbcTemplate.update("""
                INSERT INTO manga_project(owner_user_id,name,visual_theme,art_style_image_prompt,world_visual_bible_json,created_by,updated_by)
                VALUES (?,'试作','东方仙侠','水墨淡彩','{"colorScript":"青灰月白","guides":{"CHARACTER":{"instruction":"衣纹疏朗","visualId":99}}}','test','test')
                """, user);
        long project = jdbcTemplate.queryForObject("SELECT id FROM manga_project WHERE name='试作'", Long.class);
        mockMvc.perform(get("/api/v1/projects/" + project + "/studio/style").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.theme").value("东方仙侠"))
                .andExpect(jsonPath("$.data.style").value("【统一画风】水墨淡彩"));
        long visual = createVisual(project);
        long asset = jdbcTemplate.queryForObject("SELECT project_asset_id FROM manga_asset_visual WHERE id=?", Long.class, visual);
        jdbcTemplate.update("INSERT INTO manga_asset_variant(asset_id,state_name,description) VALUES (?,'常态','灰青铜镜')", asset);
        long state = jdbcTemplate.queryForObject("SELECT id FROM manga_asset_variant WHERE asset_id=?", Long.class, asset);
        jdbcTemplate.update("""
                INSERT INTO manga_ai_provider_config (owner_user_id, name, provider_type, model_type, base_url,
                    default_model, api_key_ciphertext, enabled, default_config, created_by, updated_by)
                VALUES (?, '试作', 'AGNES', 'TEXT', 'https://example.test', 'prompt-model', ?, TRUE, FALSE, 'test', 'test')
                """, user, secretCipher.encrypt("test-only"));
        long config = jdbcTemplate.queryForObject("SELECT id FROM manga_ai_provider_config WHERE name='试作'", Long.class);
        configs.saveAgentPreference(user, new AgentModelPreference(AgentProfileKey.ASSET_VISUAL_DESIGNER.code(), config));
        String path = "/api/v1/projects/" + project + "/assets/" + asset + "/image-prompt";
        String json = """
                {"visualKind":"FRONT","displayName":"前世","instruction":"只画人身，白衣长发，双手空空",
                 "referenceRoles":["WORLD_ENV","STYLE_ANCHOR","SUBJECT"]}
                """;
        when(modelClient.complete(any(), any(), anyDouble(), anyBoolean(), any(), any())).thenAnswer(call -> {
            assertThat(call.getArgument(0, com.manga.dto.ResolvedAiProviderConfig.class).defaultModel()).isEqualTo("prompt-model");
            var messages = objectMapper.valueToTree(call.getArgument(1));
            assertThat(messages.at("/0/content").asText())
                    .contains("题材与媒介", "器灵化形", "前世", "【题材风格】题材原名｜", "【五官与神态】",
                            "【主体与器型】", "【结构与比例】", "【地貌与植被】", "【光影与构图】", "CONTEXT", "SCENE_DESIGN")
                    .contains("仅根据题材名称", "同题材的任意角色、场景或道具", "【题材风格】古风｜取材于中国传统礼俗")
                    .doesNotContain("【主体】…", "少量【中文分节标题】", "draft.prompt", "variants", "原稿", "写出当前主体如何");
            var input = objectMapper.readTree(messages.at("/1/content").asText());
            assertThat(input.path("theme").asText()).isEqualTo("东方仙侠");
            assertThat(input.path("medium").asText()).isEqualTo("水墨淡彩");
            assertThat(input.at("/world/colorScript").asText()).isEqualTo("青灰月白");
            assertThat(input.at("/world/guides/CHARACTER/instruction").asText()).isEqualTo("衣纹疏朗");
            assertThat(input.at("/world/guides/CHARACTER/visualId").asLong()).isZero();
            assertThat(input.toString()).contains("陆江仙", "只画人身", "正面", "前世")
                    .doesNotContain("灰青铜镜", "角色正面立绘", "variants", "variantId", "draft", "prompt");
            assertThat(input.at("/references/@图片1").asText()).contains("场景联动", "只参考背景空间");
            assertThat(input.at("/references/@图片2").asText()).contains("画风锚点", "不复制图中主体");
            assertThat(input.at("/references/@图片3").asText()).contains("主体一致", "只保留相容特征");
            return objectMapper.createObjectNode().put("prompt", "【人物】白衣长发，双手空空").putNull("stateName");
        }).thenAnswer(call -> {
            var messages = objectMapper.valueToTree(call.getArgument(1));
            assertThat(messages.size()).isEqualTo(2);
            assertThat(messages.at("/1/content").asText()).doesNotContain("前世", "白衣长发", "灰青铜镜", "@图片");
            return objectMapper.createObjectNode().put("prompt", "【主体】灰青铜镜").put("stateName", "常态");
        }).thenReturn(objectMapper.createObjectNode());
        mockMvc.perform(post(path).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.prompt").value("【人物】白衣长发，双手空空"))
                .andExpect(jsonPath("$.data.variantId").doesNotExist());
        String original = """
                {"visualKind":"FRONT","instruction":"常态"}
                """;
        mockMvc.perform(post(path).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(original))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.variantId").value((int) state));
        mockMvc.perform(post(path).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(original))
                .andExpect(status().isConflict());
        assertThat(jdbcTemplate.queryForList("SELECT description FROM manga_asset_variant WHERE asset_id=?", String.class, asset))
                .containsExactly("灰青铜镜");
        assertThat(jdbcTemplate.queryForList("SELECT prompt FROM manga_asset_visual WHERE project_asset_id=?", String.class, asset))
                .containsExactly("角色正面立绘");
        assertThat(jdbcTemplate.queryForList("SELECT status FROM manga_project_turn_stage WHERE model='prompt-model' ORDER BY id", String.class))
                .containsExactly("COMPLETED", "COMPLETED", "FAILED");
        verify(imageProvider, never()).submit(any());
    }

    @Test
    @Transactional
    void renderUsesTheOriginalChapterAndImmediatelyPublishesTheNewScript() throws Exception {
        long user = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String name = "script-" + UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO manga_project (owner_user_id,name,created_by,updated_by) VALUES (?,?,'test','test')", user, name);
        long project = jdbcTemplate.queryForObject("SELECT id FROM manga_project WHERE name=?", Long.class, name);
        long chapter = scripts.createTaskChapter(project, "初遇", null, "他道，你走吧。", "MANUAL", 1, user, "test").getId();
        jdbcTemplate.update("""
                INSERT INTO manga_ai_provider_config (owner_user_id, name, provider_type, model_type, base_url,
                    default_model, api_key_ciphertext, enabled, default_config, created_by, updated_by)
                VALUES (?, ?, 'DEEPSEEK', 'TEXT', 'https://example.test', 'test-model', ?, TRUE, TRUE, 'test', 'test')
                """, user, name, secretCipher.encrypt("test-only"));
        var analysis = objectMapper.readTree("""
                {"overview":{"story":"初遇","world":"架空","plot":"离别","characters":"甲和乙","clues":"去向"},
                 "summary":"甲请乙离开","ending":"两人相对"}
                """);
        var draft = objectMapper.readTree("""
                {"synopsis":"甲让乙离开。","scenes":[{"title":"初遇","source":"他道，你走吧。","realityMode":"PHYSICAL",
                "content":[{"type":"DIALOGUE","speaker":"甲","text":"你走吧。"},
                           {"type":"ACTION","text":"垂下眼睑，缓缓转身。"},
                           {"type":"DIALOGUE","speaker":"乙","text":"等等。"}]}]}
                """);
        when(modelClient.complete(any(), any(), anyDouble(), anyBoolean(), any(), any())).thenReturn(analysis, draft, objectMapper.createObjectNode());
        production.process(project);
        var first = screenplay.read(project, chapter, user);
        assertThat(first.ready()).as("%s %s", first.analysis(), first.writing()).isTrue();
        assertThat(first.script().scenes().getFirst().content()).extracting(ScriptBlock::origin)
                .containsExactly("SOURCE", "AI", "AI");
        assertThat(stories.read(project, user).overview().story()).isEqualTo("初遇");
        var creation = revisions.creationChapter(project, chapter);
        assertThat(creation.getRawContent()).containsSubsequence("甲：你走吧。", "垂下眼睑", "乙：等等。");
        assertThat(creation.getSynopsis()).isEqualTo(first.script().synopsis());
        String token = tokenService.issue(user, "admin", "Admin", Set.of(UserRole.ADMIN), null, false).accessToken();
        String path = "/api/v1/projects/" + project + "/studio/screenplays/" + chapter;
        mockMvc.perform(post(path + "/render").header("Authorization", "Bearer " + token)
                        .contentType("application/json").content(objectMapper.writeValueAsBytes(new ScreenplayEdit(first.version(), "加强对手戏", null))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.writing.status").value("PENDING"));
        production.process(project);
        var failed = screenplay.read(project, chapter, user);
        assertThat(failed.script()).isEqualTo(first.script());
        assertThat(failed.ready()).isFalse();
        mockMvc.perform(post(path + "/original").header("Authorization", "Bearer " + token)
                        .contentType("application/json").content("{\"expectedVersion\":" + failed.version() + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.mode").value("ORIGINAL"));
        assertThat(revisions.creationChapter(project, chapter).getRawContent()).isEqualTo("他道，你走吧。");
        assertThat(revisions.chapter(project, chapter).getRawContent()).isEqualTo("他道，你走吧。");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM manga_generation_job WHERE project_id=?", Integer.class, project)).isZero();
    }

    @Test
    @Transactional
    void uploadedDesignRemainsCandidateUntilAdopted() throws Exception {
        long user = jdbcTemplate.queryForObject("SELECT MIN(id) FROM manga_user", Long.class);
        String name = "asset-" + UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO manga_project (owner_user_id,name,created_by,updated_by) VALUES (?,?,'test','test')", user, name);
        long project = jdbcTemplate.queryForObject("SELECT id FROM manga_project WHERE name=?", Long.class, name);
        long visual = createVisual(project);
        var image = new java.io.ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(80, 80, BufferedImage.TYPE_INT_RGB), "png", image);
        images.upload(project, user, "test", visual, new MockMultipartFile("file", "ref.png", "image/png", image.toByteArray()),
                new MockHttpServletRequest());
        var first = images.candidates(project, user, visual).getFirst();
        assertThat(first.current()).isFalse();
        images.adopt(project, user, "test", visual, first.artifactId());
        assertThat(images.candidates(project, user, visual).getFirst().current()).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM manga_generation_job WHERE project_id=?", Integer.class, project)).isZero();
    }

    /**
     * 确认阶段二 Blueprint 快照字段和 AgentScope 状态表已由 Flyway 创建。
     */
    @Test
    void flywayCreatesAgentRuntimeStateContract() {
        Integer stateTableCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.TABLES
                WHERE LOWER(TABLE_NAME) = 'manga_agent_state'
                """, Integer.class);
        Integer stepSnapshotColumnCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.COLUMNS
                WHERE LOWER(TABLE_NAME) = 'manga_creative_step'
                  AND LOWER(COLUMN_NAME) IN (
                    'blueprint_snapshot_json', 'blueprint_fingerprint', 'state_session_id'
                  )
                """, Integer.class);
        Integer stateAuditColumnCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.COLUMNS
                WHERE LOWER(TABLE_NAME) = 'manga_agent_state'
                  AND LOWER(COLUMN_NAME) IN ('created_at', 'updated_at', 'created_by', 'updated_by')
                """, Integer.class);

        assertThat(stateTableCount).isEqualTo(1);
        assertThat(stepSnapshotColumnCount).isEqualTo(3);
        assertThat(stateAuditColumnCount).isEqualTo(4);
    }

    /**
     * 使用真实 Mapper 验证 AgentScope 状态可写入、覆盖递增版本并恢复。
     */
    @Test
    void agentStateStorePersistsAndRestoresVersionedState() {
        String sessionId = "test-state-" + UUID.randomUUID();
        String userKey = "1";
        String stateKey = "assistant";
        CreativeRun stateRun = runRepository.create(
                CreativeAgentTestSupport.run(1L));
        stateSessions.register(stateRun, sessionId);
        agentStateStore.save(userKey, sessionId, stateKey, AgentState.builder()
                .userId(userKey)
                .sessionId(sessionId)
                .summary("first")
                .build());
        agentStateStore.save(userKey, sessionId, stateKey, AgentState.builder()
                .userId(userKey)
                .sessionId(sessionId)
                .summary("second")
                .build());

        VersionedState<AgentState> restored = agentStateStore.getVersioned(
                userKey, sessionId, stateKey, AgentState.class);

        assertThat(restored.version()).isEqualTo(2L);
        assertThat(restored.value().getSummary()).isEqualTo("second");
    }

    /**
     * 使用真实 Mapper、线程池和事务验证 Run 从受理到完成的整条链路。
     */
    @Test
    void creativeRuntimeExecutesRunToCompletion() throws InterruptedException {
        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM manga_user ORDER BY id ASC LIMIT 1", Long.class);
        String requestId = UUID.randomUUID().toString();

        CreativeRunStartResult started = creativeRuntime.start(StartCreativeRunCommand.conversation(
                userId, requestId, null, null, "验证创作运行受理链路"));

        assertThat(started.status()).isEqualTo(CreativeRunStatus.QUEUED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM manga_creative_step WHERE run_id = ?", Integer.class, started.runId()))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM manga_creative_dispatch_outbox WHERE step_id = "
                        + "(SELECT step_id FROM manga_creative_step WHERE run_id = ?)",
                Integer.class, started.runId()))
                .isEqualTo(1);

        awaitRunStatus(started.runId(), CreativeRunStatus.COMPLETED);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM manga_creative_run WHERE run_id = ?", String.class, started.runId()))
                .isEqualTo(CreativeRunStatus.COMPLETED.code());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM manga_creative_step WHERE run_id = ?", String.class, started.runId()))
                .isEqualTo("COMPLETED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM manga_creative_event WHERE run_id = ?", Integer.class, started.runId()))
                .isGreaterThanOrEqualTo(7);
    }

    /**
     * 验证取消会传播到根 Step 并最终产生 CANCELLED 聚合终态。
     */
    @Test
    void creativeRuntimeCancelsActiveRun() throws InterruptedException {
        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM manga_user ORDER BY id ASC LIMIT 1", Long.class);
        CreativeRunStartResult started = creativeRuntime.start(StartCreativeRunCommand.conversation(
                userId, UUID.randomUUID().toString(), null, null, "验证创作运行取消链路"));

        creativeRuntime.cancel(new CancelCreativeRunCommand(started.runId(), userId));
        awaitRunStatus(started.runId(), CreativeRunStatus.CANCELLED);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM manga_creative_run WHERE run_id = ?", String.class, started.runId()))
                .isEqualTo(CreativeRunStatus.CANCELLED.code());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM manga_creative_event WHERE run_id = ? AND event_type = 'RUN_CANCELLED'",
                Integer.class, started.runId())).isEqualTo(1);
    }

    /** 在限定时间内等待异步 Run 到达期望状态。 */
    private void awaitRunStatus(String runId, CreativeRunStatus expected) throws InterruptedException {
        awaitRunStatus(runId, expected, 5000L);
    }

    /** 异步媒体需要允许作业扫描重新领取。 */
    private void awaitRunStatus(String runId, CreativeRunStatus expected, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            String status = jdbcTemplate.queryForObject(
                    "SELECT status FROM manga_creative_run WHERE run_id = ?", String.class, runId);
            if (expected.code().equals(status)) {
                return;
            }
            Thread.sleep(20L);
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM manga_creative_run WHERE run_id = ?", String.class, runId))
                .isEqualTo(expected.code());
    }

    /** 剧本解析和编剧单独发布，任务由章节工作流调度。 */
    @Test
    void publishesStoryAgentsAlongsideChatAndChapterAssets() {
        assertThat(jdbcTemplate.queryForList(
                "SELECT profile_key FROM manga_agent_profile WHERE active_version IS NOT NULL", String.class))
                .containsExactlyInAnyOrder("manga_director", "story_analyst", "screenwriter", "chapter_asset_extractor",
                        "asset_visual_designer", "storyboard_planner", "performance_director");
        assertThat(CreativeOperationType.values()).containsExactlyInAnyOrder(
                CreativeOperationType.ASSISTANT_CHAT,
                CreativeOperationType.EXTRACT_CHAPTER_ASSETS,
                CreativeOperationType.GENERATE_ASSET_IMAGE);
    }

    @Test
    void openApiDocumentationContainsCreativeRunOperations() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/creative-runs'].post.summary")
                        .value("创建 Creative Run"))
                .andExpect(jsonPath("$.paths['/api/v1/creative-runs/{runId}/events'].get.summary")
                        .value("订阅 Creative Run 事件"))
                .andExpect(jsonPath("$.paths['/api/v1/agent/runs']").doesNotExist());
    }
}
