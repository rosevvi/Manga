package com.manga.agent.application;

import com.manga.agent.capability.InMemoryCapabilitySchemaStore;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.blueprint.AgentBlueprint;
import com.manga.agent.capability.*;
import com.manga.agent.changeset.ApprovalDecision;
import com.manga.agent.changeset.ApprovalStatus;
import com.manga.agent.changeset.ChangeSetApprovalService;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetQueryService;
import com.manga.agent.changeset.ChangeSetStatus;
import com.manga.agent.changeset.ScriptChangeSet;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeRunTriggerSource;
import com.manga.agent.harness.MangaAgentInvoker;
import com.manga.agent.operations.CreativeAuditArchiveService;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.common.enums.AiProviderType;
import com.manga.common.security.AuthenticatedUser;
import com.manga.entity.AiProviderConfig;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.service.ProjectAssetService;
import com.manga.service.ScreenplayService;
import com.manga.dto.ScreenplayEdit;
import com.manga.dto.ChapterAssetAttempt;
import com.manga.dto.AssetVariantEdit;
import com.manga.service.AssetDesignService;
import com.manga.service.ProjectTimelineQuery;
import com.manga.entity.ProjectTurnStage;
import com.manga.common.enums.ProjectTurnKind;
import java.util.concurrent.atomic.AtomicInteger;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.common.enums.StoryStatus;
import com.manga.service.ProjectModelClient;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import com.manga.service.ProjectScriptService;
import com.manga.service.ScriptTaskService;
import com.manga.common.enums.TaskStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.mockito.Answers;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** 走实际导入、调度、工具、事务和状态查询，仅替换模型响应。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:chapter_assets;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
class ChapterAssetExtractionIntegrationTests {
    private static final long USER = 1;
    private static final String ACTOR = "test:chapter-assets";
    @Autowired ProjectScriptService scripts;
    @Autowired ScriptTaskService imports;
    @MockitoBean(answers = Answers.RETURNS_DEEP_STUBS) StringRedisTemplate progressCache;
    @Autowired ProjectAssetService assets;
    @Autowired ScreenplayService screenplay;
    @MockitoBean ProjectModelClient stories;
    @Autowired ChapterAssetExtraction extraction;
    @Autowired CapabilityRegistry tools;
    @Autowired AssetDesignService designs;
    @Autowired ProjectTimelineQuery timeline;
    @Autowired CreativeAuditArchiveService archives;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired RunAdmissionService admission;
    @Autowired ChangeSetApprovalService approvals;
    @Autowired ChangeSetQueryService proposals;
    @Autowired CreativeRunQueryService runs;
    @MockitoBean MangaAgentInvoker model;
    @MockitoBean AiProviderConfigRepository configs;

    private static final String RECOGNIZED = """
            {"assets":[{"assetKind":"PROP","displayName":"铜铃","overview":"渡口的旧铃",
            "sourceClues":["铜铃"],"occurrences":[{"stateName":"常态","quote":"阿宁在渡口拾起铜铃。"}]}]}
            """;
    private final AtomicInteger recognitions = new AtomicInteger();
    private final AtomicInteger designsCalled = new AtomicInteger();
    private volatile JsonNode designInput;
    private String detected = RECOGNIZED;
    private int failOnDesign;
    private final CountDownLatch recognizing = new CountDownLatch(1);
    private CountDownLatch waitForEdit;

    @Test
    void changingProductionSourceRejectsTheLateRecognitionAndManualRetryUsesTheNewVersion() throws Exception {
        configureModel();
        waitForEdit = new CountDownLatch(1);
        long project = project();
        long chapter = single(project);
        try {
            assertThat(recognizing.await(12, TimeUnit.SECONDS)).isTrue();
            var state = screenplay.read(project, chapter, USER);
            screenplay.original(project, chapter, USER, new ScreenplayEdit(state.version(), null, null));
        } finally {
            waitForEdit.countDown();
        }
        assertThat(timeline.read(project, USER, null).items()).hasSize(2);
        var failed = waitFor(project, chapter, CreativeRunStatus.FAILED);
        assertThat(failed.errorMessage()).contains("制作稿已变更");
        assertThat(assets.catalog(project, USER)).isEmpty();
        admission.admit(StartCreativeRunCommand.manual(USER, "original-" + chapter, project,
                CreativeOperationType.EXTRACT_CHAPTER_ASSETS, new CreativeResourceReference(CreativeResourceType.CHAPTER, chapter),
                AgentPermissionPolicy.AUTOMATION, "按原文识别"));
        var complete = waitFor(project, chapter, CreativeRunStatus.COMPLETED);
        assertThat(complete.progress().getStoryVersion()).isGreaterThan(failed.progress().getStoryVersion());
        var occurrence = assets.chapter(project, chapter, USER).getFirst().occurrences().getFirst();
        assertThat(occurrence.editionId()).isNull();
        assertThat(occurrence.start()).isZero();
        assertThat(recognitions.get()).isEqualTo(2);
    }

    @Test
    void firstScriptProducesDesignsAndReusesEditedVariantsWithoutGeneratingImages() {
        configureModel();
        long project = project();
        db.update("""
                UPDATE manga_project SET visual_theme='历史',art_style_image_prompt='电影写实',
                    world_visual_bible_json='{"architectureMaterials":"江南木构"}' WHERE id=?
                """, project);
        long first = single(project);
        var work = waitFor(project, first, CreativeRunStatus.COMPLETED).progress();
        assertThat(designInput.path("theme").asText()).isEqualTo("历史");
        assertThat(designInput.path("medium").asText()).isEqualTo("电影写实");
        assertThat(designInput.at("/world/architectureMaterials").asText()).isEqualTo("江南木构");
        var turn = timeline.read(project, USER, null).items().getFirst();
        assertThat(turn.getKind()).isEqualTo(ProjectTurnKind.CHAPTER);
        var thoughts = timeline.thoughts(project, USER, turn.getId());
        assertThat(thoughts).hasSize(4).allSatisfy(item -> assertThat(item.getText()).isEqualTo("观察依据"));
        assertThat(thoughts.stream().map(item -> item.getStageId()).toList())
                .isEqualTo(turn.getStages().stream().map(ProjectTurnStage::getId).toList());
        assertThat(thoughts.getLast().getLabel()).isEqualTo("铜铃 · 常态");
        assertThat(timeline.thoughts(project(), USER, turn.getId())).isEmpty();
        assertThat(turn.getContent()).contains("初遇").doesNotContain("拾起铜铃");
        assertThat(turn.getStages()).extracting(ProjectTurnStage::getAgent)
                .containsExactly("剧本解析", "剧本编剧", "章节资产识别师", "资产视觉设定师");
        assertThat(turn.getStages()).allSatisfy(stage -> {
            assertThat(stage.getStatus()).isEqualTo("COMPLETED");
            assertThat(stage.getChapterTitle()).isEqualTo("初遇");
            assertThat(stage.getModel()).isEqualTo("test-model");
            assertThat(stage.getStartedAt()).isNotNull();
            assertThat(stage.getFinishedAt()).isNotNull();
            assertThat(stage.getSummary()).isNotBlank();
        });
        assertThat(turn.getStages().getLast().getRunId()).isEqualTo(work.getRunId());
        assertThat(archives.archive(work.getRunId(), ACTOR).getPayloadJson()).contains(work.getRunId()).doesNotContain("观察依据");
        assertThat(work.getAssetCount()).isOne();
        assertThat(work.getDesignDone()).isOne();
        assertThat(work.getRecognitionModel()).isEqualTo("test-model");
        assertThat(work.getDesignModel()).isEqualTo("test-model");
        var asset = assets.chapter(project, first, USER).getFirst();
        assertThat(asset.visuals()).isEmpty();
        assertThat(asset.occurrences().getFirst().blockId()).isNotNull();
        var variant = asset.variants().getFirst();
        designs.edit(project, asset.id(), variant.id(), USER, new AssetVariantEdit(variant.revision(),
                "手改的青铜小铃", List.of("红绳"), "系在腰间", "摇动"));
        long second = single(project);
        waitFor(project, second, CreativeRunStatus.COMPLETED);
        var next = assets.chapter(project, second, USER).getFirst();
        assertThat(next.id()).isEqualTo(asset.id());
        assertThat(next.variants().getFirst().description()).isEqualTo("手改的青铜小铃");
        assertThat(recognitions.get()).isEqualTo(2);
        assertThat(designsCalled.get()).isOne();
    }

    @Test
    void partialDesignFailureKeepsTheFirstAndRetriesOnlyTheMissingOne() {
        detected = """
                {"assets":[{"assetKind":"PROP","displayName":"铜铃","occurrences":[{"quote":"铜铃"}]},
                {"assetKind":"CHARACTER","displayName":"阿宁","occurrences":[{"quote":"阿宁"}]}]}
                """;
        failOnDesign = 2;
        configureModel();
        long project = project();
        long chapter = single(project);
        var attempt = waitFor(project, chapter, CreativeRunStatus.FAILED);
        var failure = timeline.read(project, USER, null).items().getFirst();
        assertThat(failure.getStatus()).isEqualTo("FAILED");
        assertThat(failure.getStages().getLast().getErrorMessage()).isNotBlank();
        assertThat(attempt.progress().getDesignDone()).isOne();
        assertThat(attempt.progress().getDesignTotal()).isEqualTo(2);
        admission.admit(StartCreativeRunCommand.manual(USER, "resume-" + chapter, project,
                CreativeOperationType.EXTRACT_CHAPTER_ASSETS, new CreativeResourceReference(CreativeResourceType.CHAPTER, chapter),
                AgentPermissionPolicy.AUTOMATION, "继续设定"));
        var complete = waitFor(project, chapter, CreativeRunStatus.COMPLETED);
        var turns = timeline.read(project, USER, null).items();
        assertThat(turns).hasSize(2);
        assertThat(turns.getFirst().getStatus()).isEqualTo("FAILED");
        assertThat(turns.getLast().getStatus()).isEqualTo("COMPLETED");
        assertThat(turns.getLast().getContent()).contains("继续设定");
        assertThat(turns.getLast().getStages().getFirst().getSummary()).contains("沿用上次识别");
        assertThat(complete.progress().getDesignDone()).isEqualTo(2);
        assertThat(complete.errorMessage()).isNull();
        assertThat(recognitions.get()).isOne();
        assertThat(designsCalled.get()).isEqualTo(3);
    }

    @Test
    void rejectsInventedEvidenceWithoutPublishingAssets() {
        detected = RECOGNIZED.replace("阿宁在渡口拾起铜铃。", "这句话没有出现在剧本里。");
        configureModel();
        long project = project();
        long chapter = single(project);
        waitFor(project, chapter, CreativeRunStatus.FAILED);
        assertThat(assets.catalog(project, USER)).isEmpty();
        assertThat(designsCalled.get()).isZero();
    }

    @Test
    void missingModelPreservesImportedChapterAndExposesFailure() {
        long project = project();
        long chapter = single(project);
        var failed = await().atMost(Duration.ofSeconds(15)).until(() -> screenplay.read(project, chapter, USER),
                state -> state.analysis().status() == StoryStatus.FAILED);
        assertThat(failed.analysis().error()).contains("模型");
        assertThat(extraction.latest(project, chapter, USER)).isNull();
        assertThat(scripts.findChapterForUser(project, chapter, USER).rawContent()).contains("铜铃");
    }

    @Test
    void directorCanRequestAndApproveAnOwnedChaptersAssetExtraction() {
        long project = project();
        long chapter = single(project);
        var failed = await().atMost(Duration.ofSeconds(15)).until(() -> screenplay.read(project, chapter, USER),
                state -> state.analysis().status() == StoryStatus.FAILED);
        screenplay.original(project, chapter, USER, new ScreenplayEdit(failed.version(), null, null));
        configureModel();
        var resumed = new AtomicReference<String>();
        when(model.invokeUntil(any(), any(), any(), any())).thenAnswer(call -> Flux.defer(() -> {
            AgentBlueprint blueprint = call.getArgument(0);
            AgentRuntimeContext context = call.getArgument(1);
            if (blueprint.profileKey() == AgentProfileKey.MANGA_DIRECTOR) {
                assertThat(blueprint.capabilities()).extracting(item -> item.name())
                        .contains(CapabilityName.START_PROJECT_TASK, CapabilityName.GET_PROJECT_TASK);
                if (proposals.list(USER, context.runId(), null, null).isEmpty()) {
                    var input = json.createObjectNode().put("operationType", "EXTRACT_CHAPTER_ASSETS").put("resourceId", chapter);
                    tools.require(CapabilityName.START_PROJECT_TASK).execute(new CapabilityCommand(input), context);
                } else {
                    resumed.set(call.getArgument(2));
                }
            }
            return Flux.empty();
        }));

        var parent = admission.admit(new StartCreativeRunCommand(USER, UUID.randomUUID().toString(),
                CreativeRunTriggerSource.CONVERSATION, CreativeOperationType.ASSISTANT_CHAT, null, project, null,
                AgentPermissionPolicy.PROPOSE_CHANGES, "识别并保存初遇的资产"));
        var proposal = await().atMost(Duration.ofSeconds(15)).until(() -> proposals.list(USER, parent.runId(), null, null),
                rows -> !rows.isEmpty()).getFirst();
        assertThat(proposal.kind()).isEqualTo(ChangeSetKind.PROJECT_TASK);
        assertThat(proposal.status()).isEqualTo(ChangeSetStatus.PENDING);
        assertThat(extraction.latest(project, chapter, USER)).isNull();

        var approval = approvals.decide(proposal.changeSetId(), USER, ApprovalDecision.APPROVE, null);
        assertThat(approval.status()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(approvals.decide(proposal.changeSetId(), USER, ApprovalDecision.APPROVE, null).taskRunId()).isEqualTo(approval.taskRunId());
        assertThat(waitFor(project, chapter, CreativeRunStatus.COMPLETED).runId()).isEqualTo(approval.taskRunId());
        assertThat(proposals.find(USER, proposal.changeSetId()).taskRunId()).isEqualTo(approval.taskRunId());
        assertThat(assets.chapter(project, chapter, USER)).hasSize(1);
        await().atMost(Duration.ofSeconds(15)).until(() -> runs.findOwned(parent.runId(), USER).status(),
                status -> status == CreativeRunStatus.COMPLETED);
        assertThat(resumed.get()).contains("<project_task_result>", "本章已识别 1 项资产");
        var turns = timeline.read(project, USER, null).items();
        assertThat(turns).extracting(turn -> turn.getKind())
                .containsExactly(ProjectTurnKind.CHAPTER, ProjectTurnKind.EDIT, ProjectTurnKind.ASSISTANT_CHAT);
        assertThat(turns.getLast().getRunId()).isEqualTo(parent.runId());
        assertThat(turns.getLast().getStages()).hasSize(2).allSatisfy(stage ->
                assertThat(stage.getRunId()).isEqualTo(approval.taskRunId()));
    }

    @Test
    void applyingAnApprovedNewChapterProducesAssetsAutomatically() {
        configureModel();
        long project = project();
        when(model.invokeUntil(any(), any(), any(), any())).thenReturn(Flux.empty());
        var parent = admission.admit(new StartCreativeRunCommand(USER, UUID.randomUUID().toString(),
                CreativeRunTriggerSource.CONVERSATION, CreativeOperationType.ASSISTANT_CHAT, null, project, null,
                AgentPermissionPolicy.PROPOSE_CHANGES, "新增初遇这一章"));
        var turn = timeline.read(project, USER, null).items().getFirst();
        assertThat(turn.getRunId()).isEqualTo(parent.runId());
        long chapter = scripts.applyApproved(project, USER, ACTOR, turn.getId(),
                new ScriptChangeSet(null, "初遇", null, "阿宁在渡口拾起铜铃。", List.of()));
        waitFor(project, chapter, CreativeRunStatus.COMPLETED);
        assertThat(assets.chapter(project, chapter, USER)).hasSize(1);
        assertThat(timeline.read(project, USER, null).items()).singleElement().satisfies(item -> {
            assertThat(item.getContent()).isEqualTo("新增初遇这一章");
            assertThat(item.getStages()).extracting(ProjectTurnStage::getAgent)
                    .containsExactly("剧本解析", "剧本编剧", "章节资产识别师", "资产视觉设定师");
        });
    }

    @Test
    void uploadedFileProducesEachChapterAndAllowsEmptyResults() {
        detected = "{\"assets\":[]}";
        configureModel();
        long project = project();
        var file = new MockMultipartFile("file", "章节.md", "text/markdown",
                "# 第1章 开篇\n天亮了。\n## 第2章 夜幕\n风停了。".getBytes(StandardCharsets.UTF_8));
        var task = imports.submitImport(project, file, "MARKDOWN", null, USER, ACTOR);
        var imported = await().atMost(Duration.ofSeconds(15)).until(() -> imports.toResponseForUser(task.id(), USER),
                item -> item.finishedAt() != null);
        assertThat(imported.status()).as(imported.lastError()).isEqualTo(TaskStatus.COMPLETED);
        assertThat(imported.totalUnits()).isEqualTo(2);
        var chapters = scripts.findForUser(project, USER).chapters();
        assertThat(chapters).extracting(chapter -> chapter.title()).containsExactly("第1章 开篇", "第2章 夜幕");
        for (var chapter : chapters) {
            waitFor(project, chapter.id(), CreativeRunStatus.COMPLETED);
        }
        assertThat(assets.catalog(project, USER)).isEmpty();
        var turns = timeline.read(project, USER, null).items();
        assertThat(turns).hasSize(1);
        var turn = turns.getFirst();
        assertThat(turn.getContent()).isEqualTo("导入剧本《章节.md》");
        assertThat(turn.getStatus()).isEqualTo("COMPLETED");
        assertThat(turn.getStages()).hasSize(9);
        assertThat(turn.getStages().subList(1, 5)).extracting(ProjectTurnStage::getChapterId).containsOnly(chapters.getFirst().id());
        assertThat(turn.getStages().subList(5, 9)).extracting(ProjectTurnStage::getChapterId).containsOnly(chapters.getLast().id());
        assertThat(turn.getStages().getFirst().getSummary()).contains("2/2");
        for (var chapter : chapters) {
            assertThat(turn.getStages()).filteredOn(row -> Long.valueOf(chapter.id()).equals(row.getChapterId()))
                    .extracting(ProjectTurnStage::getAgent)
                    .containsExactly("剧本解析", "剧本编剧", "章节资产识别师", "资产视觉设定师");
        }
    }

    private void configureModel() {
        when(stories.complete(any(), any(), anyDouble(), anyBoolean(), any(), any())).thenAnswer(call -> {
            java.util.function.Consumer<String> thought = call.getArgument(4);
            thought.accept("观察");
            thought.accept("依据");
            var input = json.readTree(json.valueToTree(call.getArgument(1)).path(1).path("content").asText());
            if (input.has("catalog")) {
                recognitions.incrementAndGet();
                recognizing.countDown();
                if (waitForEdit != null && !waitForEdit.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("等待改稿超时");
                return json.readTree(detected);
            }
            if (input.has("asset")) {
                designInput = input;
                if (designsCalled.incrementAndGet() == failOnDesign) throw new IllegalStateException("test");
                return json.readTree("""
                        {"description":"【器型】铜制铃身，边沿有凹痕。","anchors":["铜质","凹痕"]}
                        """);
            }
            return json.readTree(input.has("backgroundResearch") ? """
                {"overview":{"story":"渡口","world":"古代","plot":"拾铃","characters":"阿宁","clues":"铃"},
                 "summary":"渡口拾铃","ending":"离去"}
                """ : """
                {"synopsis":"章节梗概","scenes":[{"title":"渡口","realityMode":"PHYSICAL",
                "content":[{"type":"ACTION","text":"阿宁在渡口拾起铜铃。"}]}]}
                """);
        });
        when(configs.findForAgent(eq(USER), any())).thenReturn(Optional.of(AiProviderConfig.builder()
                .id(1L).enabled(true).providerType(AiProviderType.OPENAI_COMPATIBLE)
                .baseUrl("https://example.invalid/v1").defaultModel("test-model").build()));
    }

    private long project() {
        String name = "assets-" + UUID.randomUUID();
        db.update("INSERT INTO manga_project(owner_user_id,name,created_by,updated_by) VALUES(?,?,?,?)", USER, name, ACTOR, ACTOR);
        return db.queryForObject("SELECT id FROM manga_project WHERE name=?", Long.class, name);
    }

    private long single(long project) {
        var identity = new AuthenticatedUser(USER, ACTOR, ACTOR, false, List.of());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(identity, null, List.of()));
        try {
            return scripts.createChapter(project, "初遇", null, "阿宁在渡口拾起铜铃。", "MANUAL").id();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private ChapterAssetAttempt waitFor(long project, long chapter, CreativeRunStatus expected) {
        var result = await().atMost(Duration.ofSeconds(15)).until(() -> extraction.latest(project, chapter, USER),
                attempt -> attempt != null && attempt.status().isTerminal());
        assertThat(result.status()).as(result.errorMessage()).isEqualTo(expected);
        return result;
    }
}
