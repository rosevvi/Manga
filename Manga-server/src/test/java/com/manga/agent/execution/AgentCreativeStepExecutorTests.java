package com.manga.agent.execution;

import com.manga.agent.event.CreativeProgressMetrics;
import com.manga.agent.event.CreativeTextChannel;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.blueprint.AgentBlueprint;
import com.manga.agent.blueprint.AgentBlueprintCodec;
import com.manga.agent.blueprint.AgentKernelKey;
import com.manga.agent.capability.AgentRuntimeContext;
import com.manga.agent.changeset.ChangeSetApprovalService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetConstants;
import com.manga.agent.config.CreativeExecutionProperties;
import com.manga.agent.config.CreativeJournalProperties;
import com.manga.agent.collaboration.CreativeDelegationService;
import com.manga.agent.collaboration.CreativeGraphService;
import com.manga.agent.collaboration.CreativeStepResultService;
import com.manga.agent.collaboration.CreativeRunBudgetService;
import com.manga.agent.collaboration.CreativeReviewGate;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.CreativeStepType;
import com.manga.agent.domain.CreativeToolStatus;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.harness.MangaAgentInvoker;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.profile.AgentProfileContracts;
import com.manga.agent.prompt.AssetConceptPersistenceService;
import com.manga.agent.prompt.PromptAutoApplyOutcome;
import com.manga.agent.prompt.PromptAssetContext;
import com.manga.agent.prompt.PromptDraftContext;
import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftSnapshot;
import com.manga.agent.prompt.PromptLanguage;
import com.manga.agent.prompt.PromptTranslationContext;
import com.manga.agent.prompt.PromptTranslationPersistenceService;
import com.manga.agent.application.CreativeEventService;
import com.manga.agent.application.CreativeRunAggregationService;
import com.manga.agent.domain.CreativeStepStatus;
import com.manga.agent.event.ToolActivitySummaries;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.service.WorldVisualBibleService;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ThinkingBlockDeltaEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.event.ToolResultStartEvent;
import io.agentscope.core.message.ToolResultState;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.TaskScheduler;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.core.scheduler.Scheduler;
import org.junit.jupiter.api.AfterEach;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.springframework.context.ApplicationEventPublisher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.inOrder;

/**
 * 验证 Agent Step 会恢复冻结 Blueprint、流式提交公开事件并使用围栏完成。
 */
class AgentCreativeStepExecutorTests {

    /** 测试租约时长，对应心跳每十秒续签一次。 */
    private static final Duration STEP_LEASE = Duration.ofSeconds(30);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Scheduler streamTimer = Schedulers.newSingle("test-stream-timer");

    @AfterEach
    void disposeTimer() { streamTimer.dispose(); }

    @Test
    void shouldStreamAgentEventsAndCompleteWithAuditableOutput() throws Exception {
        AgentBlueprintCodec blueprintCodec = mock(AgentBlueprintCodec.class);
        MangaAgentInvoker invoker = mock(MangaAgentInvoker.class);
        ChangeSetApprovalService approvals = mock(ChangeSetApprovalService.class);
        when(approvals.instruction(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        CreativeGraphService graph = mock(CreativeGraphService.class);
        when(graph.instruction(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        CreativeStepLifecycleService lifecycleService = mock(CreativeStepLifecycleService.class);
        CreativeRunBudgetService budgets = mock(CreativeRunBudgetService.class);
        TaskScheduler scheduler = mock(TaskScheduler.class);
        @SuppressWarnings("rawtypes")
        ScheduledFuture scheduledFuture = mock(ScheduledFuture.class);
        AgentBlueprint blueprint = blueprint();
        ClaimedCreativeStep claimed = claimed(objectMapper.writeValueAsString(new CreativeStepInput(
                "解析剧本", CreativeOperationType.PARSE_SCRIPT,
                new CreativeResourceReference(CreativeResourceType.SCRIPT, 31L))));
        when(blueprintCodec.deserialize(claimed.blueprintSnapshotJson())).thenReturn(blueprint);
        doReturn(scheduledFuture).when(scheduler).scheduleAtFixedRate(
                any(Runnable.class), any(Instant.class), eq(Duration.ofSeconds(10)));
        ArgumentCaptor<AgentRuntimeContext> context = ArgumentCaptor.forClass(AgentRuntimeContext.class);
        when(invoker.invokeUntil(eq(blueprint), context.capture(),
                eq("解析剧本" + ChangeSetConstants.TARGET_TEMPLATE.formatted(CreativeResourceType.SCRIPT, 31L)), any())).thenReturn(Flux.just(
                new TextBlockDeltaEvent("reply-1", "block-1", "第一段"),
                new ToolResultStartEvent("reply-1", "tool-1", "get_script_structure"),
                new ToolResultEndEvent("reply-1", "tool-1", "get_script_structure", ToolResultState.SUCCESS),
                new TextBlockDeltaEvent("reply-1", "block-1", "第二段")
        ).cast(AgentEvent.class));
        when(lifecycleService.appendText(any(), any(), any(), any(), any())).thenReturn(true);
        when(lifecycleService.appendToolStarted(any(), any(), any())).thenReturn(true);
        when(lifecycleService.appendToolCompleted(any(), any(), any(), any())).thenReturn(true);
        when(lifecycleService.canContinue(claimed)).thenReturn(true);
        when(lifecycleService.complete(any(), any())).thenReturn(true);
        AgentCreativeStepExecutor executor = new AgentCreativeStepExecutor(
                blueprintCodec,
                invoker,
                lifecycleService,
                properties(),
                new CreativeJournalProperties(4096, 16, 2048),
                mock(CreativeProgressMetrics.class),
                scheduler,
                Schedulers.immediate(), streamTimer,
                objectMapper, new ChangeSetCodec(objectMapper, mock(Validator.class)), approvals, mock(CreativeDelegationService.class), graph,
                mock(CreativeStepResultService.class), budgets, mock(CreativeReviewGate.class), mock(ChapterAssetBlueprintPreparation.class),
                mock(PromptTranslationPersistenceService.class));

        executor.execute(claimed);

        assertThat(context.getValue().stateSessionId()).isEqualTo("state-session-1");
        assertThat(context.getValue().projectId()).isEqualTo(21L);
        verify(lifecycleService).appendText(claimed, "第一段", "reply-1", "block-1", CreativeTextChannel.CONTENT);
        verify(lifecycleService).appendToolStarted(claimed, "tool-1", "get_script_structure");
        verify(lifecycleService).appendToolCompleted(
                claimed, "tool-1", "get_script_structure", CreativeToolStatus.SUCCESS);
        verify(lifecycleService).appendText(claimed, "第二段", "reply-1", "block-1", CreativeTextChannel.CONTENT);
        verify(lifecycleService).complete(claimed, "{\"content\":\"第一段第二段\"}");
        verify(scheduledFuture).cancel(false);
        var order = inOrder(scheduler, blueprintCodec, budgets, lifecycleService, scheduledFuture);
        order.verify(scheduler).scheduleAtFixedRate(any(Runnable.class), any(Instant.class), eq(Duration.ofSeconds(10)));
        order.verify(blueprintCodec).deserialize(claimed.blueprintSnapshotJson());
        order.verify(budgets).reserve(claimed, blueprint);
        order.verify(lifecycleService).complete(claimed, "{\"content\":\"第一段第二段\"}");
        order.verify(scheduledFuture).cancel(false);
    }

    @Test
    void shouldPersistOnlyTheValidatedPromptDraftWithoutJournalingModelText() throws Exception {
        AgentBlueprintCodec blueprintCodec = mock(AgentBlueprintCodec.class);
        MangaAgentInvoker invoker = mock(MangaAgentInvoker.class);
        CreativeStepLifecycleService lifecycle = mock(CreativeStepLifecycleService.class);
        TaskScheduler scheduler = mock(TaskScheduler.class);
        doReturn(mock(ScheduledFuture.class)).when(scheduler).scheduleAtFixedRate(
                any(Runnable.class), any(Instant.class), eq(STEP_LEASE.dividedBy(3)));
        AgentBlueprint blueprint = new AgentBlueprint(new AgentKernelKey("kernel-1"), AgentProfileKey.PROMPT_DESIGNER,
                1L, null, "生成单字段草稿", Map.of(), List.of(), AgentPermissionPolicy.READ_ONLY,
                AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS, "fingerprint-1");
        String snapshot = """
                {"context":{"field":"VIDEO_PROMPT","shot":{"content":"窗边的烛火熄灭","dialogue":"走吧","soundEffect":"雨声"}}}
                """;
        ClaimedCreativeStep claim = claimed(objectMapper.writeValueAsString(new CreativeStepInput(
                snapshot, CreativeOperationType.GENERATE_PROMPT_DRAFT, new CreativeResourceReference(CreativeResourceType.PROJECT, 21L))));
        when(blueprintCodec.deserialize(claim.blueprintSnapshotJson())).thenReturn(blueprint);
        when(lifecycle.canContinue(claim)).thenReturn(true);
        when(lifecycle.appendText(eq(claim), any(), any(), any(), eq(CreativeTextChannel.REASONING))).thenReturn(true);
        ArgumentCaptor<String> instruction = ArgumentCaptor.forClass(String.class);
        when(invoker.invoke(eq(blueprint), any(), instruction.capture())).thenReturn(Flux.just(
                new ThinkingBlockDeltaEvent("reply", "analysis", "先梳理雨夜窗边光影与对白节奏"),
                new TextBlockDeltaEvent("reply", "body", "{\"value\":\""),
                new TextBlockDeltaEvent("reply", "body", "雨声中烛火熄灭，主角轻声说：走吧。\"}")).cast(AgentEvent.class));
        AgentCreativeStepExecutor executor = new AgentCreativeStepExecutor(
                blueprintCodec, invoker, lifecycle, properties(), new CreativeJournalProperties(4096, 16, 2048),
                mock(CreativeProgressMetrics.class), scheduler, Schedulers.immediate(), streamTimer, objectMapper,
                new ChangeSetCodec(objectMapper, mock(Validator.class)), mock(ChangeSetApprovalService.class),
                mock(CreativeDelegationService.class), mock(CreativeGraphService.class), mock(CreativeStepResultService.class),
                mock(CreativeRunBudgetService.class), mock(CreativeReviewGate.class), mock(ChapterAssetBlueprintPreparation.class),
                mock(PromptTranslationPersistenceService.class));

        executor.execute(claim);

        assertThat(instruction.getValue()).contains("窗边的烛火熄灭", "走吧", "雨声");
        verify(lifecycle).appendText(claim, "先梳理雨夜窗边光影与对白节奏", "reply", "analysis", CreativeTextChannel.REASONING);
        verify(lifecycle, never()).appendText(any(), any(), any(), any(), eq(CreativeTextChannel.CONTENT));
        verify(lifecycle).complete(claim, "{\"content\":\"雨声中烛火熄灭，主角轻声说：走吧。\"}");
        verify(lifecycle, never()).appendDelta(any(), any());
    }

    @Test
    void shouldNotBackfillChineseTranslationWhenCompleteFenceRejectsCancelledOrLostStep() throws Exception {
        AgentBlueprintCodec blueprintCodec = mock(AgentBlueprintCodec.class);
        MangaAgentInvoker invoker = mock(MangaAgentInvoker.class);
        CreativeStepLifecycleService lifecycle = mock(CreativeStepLifecycleService.class);
        TaskScheduler scheduler = mock(TaskScheduler.class);
        PromptTranslationPersistenceService translationPersistence = mock(PromptTranslationPersistenceService.class);
        doReturn(mock(ScheduledFuture.class)).when(scheduler).scheduleAtFixedRate(
                any(Runnable.class), any(Instant.class), eq(STEP_LEASE.dividedBy(3)));
        AgentBlueprint blueprint = new AgentBlueprint(new AgentKernelKey("kernel-1"), AgentProfileKey.PROMPT_DESIGNER,
                1L, null, "提示词翻译", Map.of(), List.of(), AgentPermissionPolicy.READ_ONLY,
                AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS, "fingerprint-1");
        ChangeSetCodec codec = new ChangeSetCodec(objectMapper, mock(Validator.class));
        String snapshot = codec.write(PromptDraftSnapshot.translate(
                "fp-tr-cancelled",
                PromptTranslationContext.builder()
                        .field(PromptDraftRequest.Field.IMAGE_PROMPT)
                        .sourceText("Official anime character sheet, pure white background (#FFFFFF).")
                        .sourceLanguage(PromptLanguage.EN)
                        .targetLanguage(PromptLanguage.ZH)
                        .visualKind(AssetVisualKind.FRONT)
                        .visualId(501L)
                        .build()));
        ClaimedCreativeStep claim = claimed(objectMapper.writeValueAsString(new CreativeStepInput(
                snapshot, CreativeOperationType.GENERATE_PROMPT_DRAFT, new CreativeResourceReference(CreativeResourceType.PROJECT, 21L))));
        when(blueprintCodec.deserialize(claim.blueprintSnapshotJson())).thenReturn(blueprint);
        when(lifecycle.canContinue(claim)).thenReturn(true);
        // 模拟在 canContinue 之后、complete 提交之前任务被取消或执行租约失效。
        when(lifecycle.complete(eq(claim), any())).thenReturn(false);
        when(invoker.invoke(eq(blueprint), any(), any())).thenReturn(Flux.just(
                new TextBlockDeltaEvent("reply", "body", "{\"value\":\"官方动画角色设定图，纯白无影底。\"}")).cast(AgentEvent.class));

        AgentCreativeStepExecutor executor = new AgentCreativeStepExecutor(
                blueprintCodec, invoker, lifecycle, properties(), new CreativeJournalProperties(4096, 16, 2048),
                mock(CreativeProgressMetrics.class), scheduler, Schedulers.immediate(), streamTimer, objectMapper,
                codec, mock(ChangeSetApprovalService.class),
                mock(CreativeDelegationService.class), mock(CreativeGraphService.class), mock(CreativeStepResultService.class),
                mock(CreativeRunBudgetService.class), mock(CreativeReviewGate.class), mock(ChapterAssetBlueprintPreparation.class),
                translationPersistence);

        executor.execute(claim);

        verify(lifecycle).complete(claim, "{\"content\":\"官方动画角色设定图，纯白无影底。\"}");
        verify(translationPersistence, never()).backfillIfApplicable(any(), any(), any());
    }

    @Test
    void shouldBackfillChineseTranslationOnlyAfterCompleteFenceSucceeds() throws Exception {
        AgentBlueprintCodec blueprintCodec = mock(AgentBlueprintCodec.class);
        MangaAgentInvoker invoker = mock(MangaAgentInvoker.class);
        CreativeStepLifecycleService lifecycle = mock(CreativeStepLifecycleService.class);
        TaskScheduler scheduler = mock(TaskScheduler.class);
        PromptTranslationPersistenceService translationPersistence = mock(PromptTranslationPersistenceService.class);
        doReturn(mock(ScheduledFuture.class)).when(scheduler).scheduleAtFixedRate(
                any(Runnable.class), any(Instant.class), eq(STEP_LEASE.dividedBy(3)));
        AgentBlueprint blueprint = new AgentBlueprint(new AgentKernelKey("kernel-1"), AgentProfileKey.PROMPT_DESIGNER,
                1L, null, "提示词翻译", Map.of(), List.of(), AgentPermissionPolicy.READ_ONLY,
                AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS, "fingerprint-1");
        ChangeSetCodec codec = new ChangeSetCodec(objectMapper, mock(Validator.class));
        String snapshot = codec.write(PromptDraftSnapshot.translate(
                "fp-tr-ok",
                PromptTranslationContext.builder()
                        .field(PromptDraftRequest.Field.IMAGE_PROMPT)
                        .sourceText("Official anime character sheet, pure white background (#FFFFFF).")
                        .sourceLanguage(PromptLanguage.EN)
                        .targetLanguage(PromptLanguage.ZH)
                        .visualKind(AssetVisualKind.FRONT)
                        .visualId(502L)
                        .build()));
        ClaimedCreativeStep claim = claimed(objectMapper.writeValueAsString(new CreativeStepInput(
                snapshot, CreativeOperationType.GENERATE_PROMPT_DRAFT, new CreativeResourceReference(CreativeResourceType.PROJECT, 21L))));
        when(blueprintCodec.deserialize(claim.blueprintSnapshotJson())).thenReturn(blueprint);
        when(lifecycle.canContinue(claim)).thenReturn(true);
        when(lifecycle.complete(eq(claim), any())).thenReturn(true);
        when(invoker.invoke(eq(blueprint), any(), any())).thenReturn(Flux.just(
                new TextBlockDeltaEvent("reply", "body", "{\"value\":\"官方动画角色设定图，纯白无影底。\"}")).cast(AgentEvent.class));

        AgentCreativeStepExecutor executor = new AgentCreativeStepExecutor(
                blueprintCodec, invoker, lifecycle, properties(), new CreativeJournalProperties(4096, 16, 2048),
                mock(CreativeProgressMetrics.class), scheduler, Schedulers.immediate(), streamTimer, objectMapper,
                codec, mock(ChangeSetApprovalService.class),
                mock(CreativeDelegationService.class), mock(CreativeGraphService.class), mock(CreativeStepResultService.class),
                mock(CreativeRunBudgetService.class), mock(CreativeReviewGate.class), mock(ChapterAssetBlueprintPreparation.class),
                translationPersistence);

        executor.execute(claim);

        var order = inOrder(lifecycle, translationPersistence);
        order.verify(lifecycle).complete(claim, "{\"content\":\"官方动画角色设定图，纯白无影底。\"}");
        order.verify(translationPersistence).backfillIfApplicable(21L, snapshot, "官方动画角色设定图，纯白无影底。");
    }

    @Test
    void shouldAutoApplyAssetConceptInsideCompleteFenceAndRecordPersistedFlag() throws Exception {
        AgentBlueprintCodec blueprintCodec = mock(AgentBlueprintCodec.class);
        MangaAgentInvoker invoker = mock(MangaAgentInvoker.class);
        CreativeStepLifecycleService lifecycle = mock(CreativeStepLifecycleService.class);
        TaskScheduler scheduler = mock(TaskScheduler.class);
        PromptTranslationPersistenceService translationPersistence = mock(PromptTranslationPersistenceService.class);
        AssetConceptPersistenceService assetConceptPersistence = mock(AssetConceptPersistenceService.class);
        doReturn(mock(ScheduledFuture.class)).when(scheduler).scheduleAtFixedRate(
                any(Runnable.class), any(Instant.class), eq(STEP_LEASE.dividedBy(3)));
        AgentBlueprint blueprint = new AgentBlueprint(new AgentKernelKey("kernel-1"), AgentProfileKey.ASSET_CONCEPT_DESIGNER,
                1L, null, "美术概念深化", Map.of(), List.of(), AgentPermissionPolicy.READ_ONLY,
                AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS, "fingerprint-1");
        ChangeSetCodec codec = new ChangeSetCodec(objectMapper, mock(Validator.class));
        String snapshot = codec.write(PromptDraftSnapshot.generate(
                "fp-concept-auto",
                PromptDraftContext.builder()
                        .field(PromptDraftRequest.Field.ASSET_PROFILE)
                        .asset(new PromptAssetContext(ProjectAssetKind.PROP, new ProjectAssetContracts.Fields(
                                "古铜镜", "河底古镜", "", "", "", "", "", "", "", "", "铜")))
                        .targetAssetId(88L)
                        .autoApply(Boolean.TRUE)
                        .build()));
        ClaimedCreativeStep claim = claimed(objectMapper.writeValueAsString(new CreativeStepInput(
                snapshot, CreativeOperationType.ENHANCE_ASSET_CONCEPT, new CreativeResourceReference(CreativeResourceType.PROJECT, 21L))));
        when(blueprintCodec.deserialize(claim.blueprintSnapshotJson())).thenReturn(blueprint);
        when(lifecycle.canContinue(claim)).thenReturn(true);
        when(assetConceptPersistence.applyWithOutcome(eq(21L), eq(11L), eq(snapshot), any()))
                .thenReturn(PromptAutoApplyOutcome.applied());
        AtomicReference<String> capturedOutput = new AtomicReference<>();
        when(lifecycle.completeWithFence(eq(claim), any())).thenAnswer(invocation -> {
            Supplier<String> supplier = invocation.getArgument(1);
            capturedOutput.set(supplier.get());
            return true;
        });
        when(invoker.invoke(eq(blueprint), any(), any())).thenReturn(Flux.just(
                new TextBlockDeltaEvent("reply", "body",
                        "{\"overview\":\"沉寂河底的古镜\",\"materialDescription\":\"掌心大小灰青古铜圆镜，镜缘蚀刻云雷铭文\"}")).cast(AgentEvent.class));

        AgentCreativeStepExecutor executor = new AgentCreativeStepExecutor(
                blueprintCodec, invoker, lifecycle, properties(), new CreativeJournalProperties(4096, 16, 2048),
                mock(CreativeProgressMetrics.class), scheduler, Schedulers.immediate(), streamTimer, objectMapper,
                codec, mock(ChangeSetApprovalService.class),
                mock(CreativeDelegationService.class), mock(CreativeGraphService.class), mock(CreativeStepResultService.class),
                mock(CreativeRunBudgetService.class), mock(CreativeReviewGate.class), mock(ChapterAssetBlueprintPreparation.class),
                translationPersistence, assetConceptPersistence);

        executor.execute(claim);

        verify(lifecycle).completeWithFence(eq(claim), any());
        verify(lifecycle, never()).complete(eq(claim), any());
        verify(assetConceptPersistence).applyWithOutcome(eq(21L), eq(11L), eq(snapshot), any());
        AgentStepResult parsed = objectMapper.readValue(capturedOutput.get(), AgentStepResult.class);
        assertThat(parsed.persisted()).isTrue();
        assertThat(parsed.persistError()).isNull();
    }

    @Test
    void shouldAutoApplyWorldVisualBibleInsideCompleteFenceAndExposePersistFailureReason() throws Exception {
        AgentBlueprintCodec blueprintCodec = mock(AgentBlueprintCodec.class);
        MangaAgentInvoker invoker = mock(MangaAgentInvoker.class);
        CreativeStepLifecycleService lifecycle = mock(CreativeStepLifecycleService.class);
        TaskScheduler scheduler = mock(TaskScheduler.class);
        WorldVisualBibleService worldVisualBibleService = mock(WorldVisualBibleService.class);
        doReturn(mock(ScheduledFuture.class)).when(scheduler).scheduleAtFixedRate(
                any(Runnable.class), any(Instant.class), eq(STEP_LEASE.dividedBy(3)));
        AgentBlueprint blueprint = new AgentBlueprint(new AgentKernelKey("kernel-1"), AgentProfileKey.ASSET_CONCEPT_DESIGNER,
                1L, null, "世界美术圣经", Map.of(), List.of(), AgentPermissionPolicy.READ_ONLY,
                AgentProfileContracts.PROMPT_DESIGNER_MAX_TURNS, "fingerprint-1");
        ChangeSetCodec codec = new ChangeSetCodec(objectMapper, mock(Validator.class));
        String snapshot = codec.write(PromptDraftSnapshot.generate(
                "fp-world-bible-auto",
                PromptDraftContext.builder()
                        .field(PromptDraftRequest.Field.WORLD_VISUAL_BIBLE)
                        .autoApply(Boolean.TRUE)
                        .build()));
        ClaimedCreativeStep claim = claimed(objectMapper.writeValueAsString(new CreativeStepInput(
                snapshot, CreativeOperationType.GENERATE_WORLD_BIBLE, new CreativeResourceReference(CreativeResourceType.PROJECT, 21L))));
        when(blueprintCodec.deserialize(claim.blueprintSnapshotJson())).thenReturn(blueprint);
        when(lifecycle.canContinue(claim)).thenReturn(true);
        when(worldVisualBibleService.applyDraftWithOutcome(eq(21L), eq(11L), eq(snapshot), any()))
                .thenReturn(PromptAutoApplyOutcome.notPersisted("AI 返回的世界美术圣经内容为空，未自动保存，请重试。"));
        AtomicReference<String> capturedOutput = new AtomicReference<>();
        when(lifecycle.completeWithFence(eq(claim), any())).thenAnswer(invocation -> {
            Supplier<String> supplier = invocation.getArgument(1);
            capturedOutput.set(supplier.get());
            return true;
        });
        when(invoker.invoke(eq(blueprint), any(), any())).thenReturn(Flux.just(
                new TextBlockDeltaEvent("reply", "body",
                        "{\"renderingMedium\":\"冷峻水墨厚涂风格\",\"colorScript\":\"灰青与冷白为主\"}")).cast(AgentEvent.class));

        AgentCreativeStepExecutor executor = new AgentCreativeStepExecutor(
                blueprintCodec, invoker, lifecycle, properties(), new CreativeJournalProperties(4096, 16, 2048),
                mock(CreativeProgressMetrics.class), scheduler, Schedulers.immediate(), streamTimer, objectMapper,
                codec, mock(ChangeSetApprovalService.class),
                mock(CreativeDelegationService.class), mock(CreativeGraphService.class), mock(CreativeStepResultService.class),
                mock(CreativeRunBudgetService.class), mock(CreativeReviewGate.class), mock(ChapterAssetBlueprintPreparation.class),
                mock(PromptTranslationPersistenceService.class), mock(AssetConceptPersistenceService.class), worldVisualBibleService);

        executor.execute(claim);

        verify(lifecycle).completeWithFence(eq(claim), any());
        verify(worldVisualBibleService).applyDraftWithOutcome(eq(21L), eq(11L), eq(snapshot), any());
        AgentStepResult parsed = objectMapper.readValue(capturedOutput.get(), AgentStepResult.class);
        assertThat(parsed.persisted()).isFalse();
        assertThat(parsed.persistError()).contains("未自动保存");
    }

    @Test
    void completeWithFenceShouldSkipPersistenceCallbackWhenStepAlreadyCancelled() {
        CreativeStepRepository stepRepository = mock(CreativeStepRepository.class);
        CreativeRunRepository runRepository = mock(CreativeRunRepository.class);
        CreativeStepLifecycleService realLifecycle = new CreativeStepLifecycleService(
                stepRepository,
                runRepository,
                mock(CreativeEventService.class),
                mock(CreativeRunAggregationService.class),
                properties(),
                mock(AgentStateSessionService.class),
                mock(ApplicationEventPublisher.class),
                mock(AgentBlueprintCodec.class),
                mock(ToolActivitySummaries.class),
                mock(CreativeProgressMetrics.class));
        ClaimedCreativeStep claim = claimed("{}");
        CreativeStep cancelledStep = CreativeStep.builder()
                .stepId(claim.stepId())
                .status(CreativeStepStatus.CANCEL_REQUESTED)
                .ownerInstanceId(claim.ownerInstanceId())
                .ownerEpoch(claim.ownerEpoch())
                .leaseUntil(LocalDateTime.now().plusMinutes(2))
                .build();
        when(stepRepository.findByStepId(claim.stepId())).thenReturn(Optional.of(cancelledStep));
        when(stepRepository.cancelOwned(eq(claim.stepId()), eq(claim.ownerInstanceId()), eq(claim.ownerEpoch()), any(), any()))
                .thenReturn(true);

        AtomicBoolean persisted = new AtomicBoolean(false);
        boolean completed = realLifecycle.completeWithFence(claim, () -> {
            persisted.set(true);
            return "{\"content\":\"ignored\",\"persisted\":true}";
        });

        assertThat(completed).isFalse();
        assertThat(persisted.get()).isFalse();
        verify(stepRepository, never()).completeOwned(any(), any(), eq(claim.ownerEpoch()), any(), any(), any());
    }

    @Test
    void completeWithFenceShouldThrowOwnerLeaseLostToRollbackWhenFinalFenceFails() {
        CreativeStepRepository stepRepository = mock(CreativeStepRepository.class);
        CreativeRunRepository runRepository = mock(CreativeRunRepository.class);
        CreativeEventService eventService = mock(CreativeEventService.class);
        CreativeStepLifecycleService realLifecycle = new CreativeStepLifecycleService(
                stepRepository,
                runRepository,
                eventService,
                mock(CreativeRunAggregationService.class),
                properties(),
                mock(AgentStateSessionService.class),
                mock(ApplicationEventPublisher.class),
                mock(AgentBlueprintCodec.class),
                mock(ToolActivitySummaries.class),
                mock(CreativeProgressMetrics.class));
        ClaimedCreativeStep claim = claimed("{}");
        CreativeStep activeStep = CreativeStep.builder()
                .stepId(claim.stepId())
                .status(CreativeStepStatus.RUNNING)
                .ownerInstanceId(claim.ownerInstanceId())
                .ownerEpoch(claim.ownerEpoch())
                .leaseUntil(LocalDateTime.now().plusMinutes(2))
                .build();
        when(stepRepository.findByStepId(claim.stepId())).thenReturn(Optional.of(activeStep));
        when(stepRepository.completeOwned(eq(claim.stepId()), eq(claim.ownerInstanceId()), eq(claim.ownerEpoch()), any(), any(), any()))
                .thenReturn(false);

        AtomicBoolean persisted = new AtomicBoolean(false);
        assertThatThrownBy(() -> realLifecycle.completeWithFence(claim, () -> {
            persisted.set(true);
            return "{\"content\":\"saved\",\"persisted\":true}";
        }))
                .isInstanceOf(AgentRuntimeException.class)
                .satisfies(ex -> assertThat(((AgentRuntimeException) ex).errorCode())
                        .isEqualTo(CreativeErrorCode.OWNER_LEASE_LOST));
        assertThat(persisted.get()).isTrue();
        verify(eventService, never()).append(any(), any(), any(), any(), any(), any());
        verify(stepRepository, never()).cancelOwned(any(), any(), eq(claim.ownerEpoch()), any(), any());
    }

    /** 构造测试用且指纹稳定的最小 Blueprint。 */
    private AgentBlueprint blueprint() {
        return new AgentBlueprint(
                new AgentKernelKey("kernel-1"),
                AgentProfileKey.SCRIPT_PARSER,
                1L,
                null,
                "只读解析剧本",
                Map.of(),
                List.of(),
                AgentPermissionPolicy.READ_ONLY,
                12,
                "fingerprint-1");
    }

    /** 构造携带完整 Run 上下文和执行围栏的领取快照。 */
    private ClaimedCreativeStep claimed(String inputJson) {
        return new ClaimedCreativeStep(
                "step-1",
                "run-1",
                CreativeStepType.AGENT_INVOCATION,
                "instance-1",
                2L,
                inputJson,
                11L,
                21L,
                null,
                LocalDateTime.now().plusMinutes(5),
                AgentPermissionPolicy.READ_ONLY,
                "{\"snapshot\":true}",
                "fingerprint-1",
                "state-session-1");
    }

    /** 构造测试使用的 Step 调度与租约参数。 */
    private CreativeExecutionProperties properties() {
        return new CreativeExecutionProperties(
                STEP_LEASE,
                Duration.ofSeconds(30),
                Duration.ofSeconds(1),
                Duration.ofMinutes(1),
                Duration.ZERO,
                50);
    }
}
