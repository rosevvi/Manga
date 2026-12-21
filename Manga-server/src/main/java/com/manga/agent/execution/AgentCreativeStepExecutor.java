package com.manga.agent.execution;

import java.util.Set;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.manga.agent.collaboration.CreativeDelegationService;
import com.manga.agent.collaboration.CreativeGraphService;
import com.manga.agent.collaboration.CreativeStepResultService;
import com.manga.agent.collaboration.CreativeRunBudgetService;
import com.manga.agent.collaboration.CreativeReviewGate;
import com.manga.agent.collaboration.CollaborationMessages;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.blueprint.AgentBlueprint;
import com.manga.agent.blueprint.AgentBlueprintCodec;
import com.manga.agent.capability.AgentRuntimeContext;
import com.manga.agent.changeset.ChangeSetApprovalService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetCorruptedException;
import com.manga.agent.changeset.ChangeSetConstants;
import com.manga.agent.config.CreativeExecutionProperties;
import com.manga.agent.config.CreativeJournalProperties;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.common.enums.ProjectAssetError;
import com.manga.agent.domain.CreativeRuntimeMessages;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.CreativeStepType;
import com.manga.agent.domain.CreativeToolStatus;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.harness.MangaAgentInvoker;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.prompt.AssetConceptPersistenceService;
import com.manga.agent.prompt.PromptAutoApplyOutcome;
import com.manga.agent.prompt.PromptDraftContext;
import com.manga.agent.prompt.PromptDraftMode;
import com.manga.agent.prompt.PromptDraftOutput;
import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftRuntime;
import com.manga.agent.prompt.PromptDraftSnapshot;
import com.manga.agent.prompt.PromptTranslationPersistenceService;
import com.manga.service.WorldVisualBibleService;
import com.manga.common.constant.AsyncConstants;
import com.manga.agent.event.CreativeTextChannel;
import com.manga.agent.event.CreativeProgressMetrics;
import com.manga.agent.capability.CapabilityName;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentResultEvent;
import io.agentscope.core.event.ExceedMaxItersEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.event.ToolResultStartEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import reactor.core.scheduler.Scheduler;
import java.time.ZoneId;
import java.util.Objects;

/**
 * 使用 Step 中冻结的 Blueprint 执行 AgentScope，按任务契约保存事件和结果。
 */
@Component
public class AgentCreativeStepExecutor implements CreativeStepExecutor {

    private final AgentBlueprintCodec blueprintCodec;
    private final MangaAgentInvoker agentInvoker;
    private final CreativeStepLifecycleService lifecycleService;
    private final CreativeExecutionProperties executionProperties;
    private final CreativeJournalProperties journalProperties;
    private final CreativeProgressMetrics metrics;
    private final TaskScheduler taskScheduler;
    private final ObjectMapper objectMapper;
    private final ChangeSetCodec changeSetCodec;
    private final Scheduler journalScheduler;
    private final Scheduler streamTimer;
    private final ChangeSetApprovalService approvals;
    private final CreativeDelegationService delegation;
    private final CreativeGraphService graph;
    private final CreativeStepResultService results;
    private final CreativeRunBudgetService budgets;
    private final CreativeReviewGate reviewGate;
    private final ChapterAssetBlueprintPreparation assetPreparation;
    /** 提示词翻译完成后的业务表中文译文回填服务。 */
    private final PromptTranslationPersistenceService translationPersistence;
    /** 章节自动资产概念深化完成后的业务表自动回写服务。 */
    private final AssetConceptPersistenceService assetConceptPersistence;
    /** 项目世界美术圣经自动生成完成后的业务表回写服务。 */
    private final WorldVisualBibleService worldVisualBibleService;

    /** 注入 Agent 步骤执行、审批、提示词译文回填、自动资产概念落库与世界美术圣经落库依赖。 */
    @Autowired
    public AgentCreativeStepExecutor(
            AgentBlueprintCodec blueprintCodec,
            MangaAgentInvoker agentInvoker,
            CreativeStepLifecycleService lifecycleService,
            CreativeExecutionProperties executionProperties,
            CreativeJournalProperties journalProperties,
            CreativeProgressMetrics metrics,
            @Qualifier(AsyncConstants.MANGA_LEASE_SCHEDULER) TaskScheduler taskScheduler,
            @Qualifier(AsyncConstants.MANGA_JOURNAL_SCHEDULER) Scheduler journalScheduler,
            @Qualifier(AsyncConstants.MANGA_STREAM_TIMER) Scheduler streamTimer,
            ObjectMapper objectMapper,
            ChangeSetCodec changeSetCodec,
            ChangeSetApprovalService approvals,
            CreativeDelegationService delegation, CreativeGraphService graph, CreativeStepResultService results,
            CreativeRunBudgetService budgets, CreativeReviewGate reviewGate, ChapterAssetBlueprintPreparation assetPreparation,
            PromptTranslationPersistenceService translationPersistence,
            AssetConceptPersistenceService assetConceptPersistence,
            WorldVisualBibleService worldVisualBibleService) {
        this.blueprintCodec = blueprintCodec;
        this.journalScheduler = journalScheduler;
        this.streamTimer = streamTimer;
        this.agentInvoker = agentInvoker;
        this.lifecycleService = lifecycleService;
        this.executionProperties = executionProperties;
        this.journalProperties = journalProperties;
        this.metrics = metrics;
        this.taskScheduler = taskScheduler;
        this.objectMapper = objectMapper;
        this.changeSetCodec = changeSetCodec;
        this.approvals = approvals;
        this.delegation = delegation;
        this.graph = graph;
        this.results = results;
        this.budgets = budgets;
        this.reviewGate = reviewGate;
        this.assetPreparation = assetPreparation;
        this.translationPersistence = translationPersistence;
        this.assetConceptPersistence = assetConceptPersistence;
        this.worldVisualBibleService = worldVisualBibleService;
    }

    /** 兼容未注入世界美术圣经落库服务的既有单元测试构造。 */
    public AgentCreativeStepExecutor(
            AgentBlueprintCodec blueprintCodec,
            MangaAgentInvoker agentInvoker,
            CreativeStepLifecycleService lifecycleService,
            CreativeExecutionProperties executionProperties,
            CreativeJournalProperties journalProperties,
            CreativeProgressMetrics metrics,
            TaskScheduler taskScheduler,
            Scheduler journalScheduler,
            Scheduler streamTimer,
            ObjectMapper objectMapper,
            ChangeSetCodec changeSetCodec,
            ChangeSetApprovalService approvals,
            CreativeDelegationService delegation, CreativeGraphService graph, CreativeStepResultService results,
            CreativeRunBudgetService budgets, CreativeReviewGate reviewGate, ChapterAssetBlueprintPreparation assetPreparation,
            PromptTranslationPersistenceService translationPersistence,
            AssetConceptPersistenceService assetConceptPersistence) {
        this(blueprintCodec, agentInvoker, lifecycleService, executionProperties, journalProperties, metrics,
                taskScheduler, journalScheduler, streamTimer, objectMapper, changeSetCodec, approvals,
                delegation, graph, results, budgets, reviewGate, assetPreparation, translationPersistence,
                assetConceptPersistence, null);
    }

    /** 兼容未注入自动资产概念与世界圣经落库服务的既有单元测试构造。 */
    public AgentCreativeStepExecutor(
            AgentBlueprintCodec blueprintCodec,
            MangaAgentInvoker agentInvoker,
            CreativeStepLifecycleService lifecycleService,
            CreativeExecutionProperties executionProperties,
            CreativeJournalProperties journalProperties,
            CreativeProgressMetrics metrics,
            TaskScheduler taskScheduler,
            Scheduler journalScheduler,
            Scheduler streamTimer,
            ObjectMapper objectMapper,
            ChangeSetCodec changeSetCodec,
            ChangeSetApprovalService approvals,
            CreativeDelegationService delegation, CreativeGraphService graph, CreativeStepResultService results,
            CreativeRunBudgetService budgets, CreativeReviewGate reviewGate, ChapterAssetBlueprintPreparation assetPreparation,
            PromptTranslationPersistenceService translationPersistence) {
        this(blueprintCodec, agentInvoker, lifecycleService, executionProperties, journalProperties, metrics,
                taskScheduler, journalScheduler, streamTimer, objectMapper, changeSetCodec, approvals,
                delegation, graph, results, budgets, reviewGate, assetPreparation, translationPersistence, null, null);
    }

    /** 返回持久化 Agent 调用步骤类型。 */
    @Override
    public CreativeStepType stepType() {
        return CreativeStepType.AGENT_INVOCATION;
    }

    /** 执行模型和提案工具；等待审批时释放资源，手动任务必须产出所需提案。 */
    @Override
    public void execute(ClaimedCreativeStep step) {
        try (CreativeStepLeaseHeartbeat heartbeat = new CreativeStepLeaseHeartbeat(
                step, lifecycleService, executionProperties.stepLease(), taskScheduler)) {
            executeOwned(step, heartbeat);
        }
    }

    /** 心跳覆盖预检、预算、Kernel 获取、模型流和终态提交。 */
    private void executeOwned(ClaimedCreativeStep step, CreativeStepLeaseHeartbeat heartbeat) {
        CreativeStepInput input = readInput(step.inputJson());
        if (input.operationType().isFieldDraft()) {
            executePromptDraft(step, heartbeat, input.instruction());
            return;
        }
        boolean extracting = input.operationType() == CreativeOperationType.EXTRACT_CHAPTER_ASSETS;
        AgentBlueprint blueprint = extracting && step.blueprintSnapshotJson() == null
                ? assetPreparation.freeze(step) : restoreBlueprint(step);
        // 上次执行可能在草稿落库后进程退出；此时直接开放审批，不再次调用模型。
        if (approvals.hasDraft(step.stepId()) && approvals.suspendIfProposed(step)) return;
        if (delegation.hasDraft(step.runId(), step.stepId()) && graph.suspendIfDelegated(step)) return;
        String submitted = results.submitted(step.stepId());
        if (Objects.nonNull(submitted)) { lifecycleService.complete(step, submitted); return; }
        boolean worker = results.isWorker(step);
        budgets.reserve(step, blueprint);
        AgentRuntimeContext context = runtimeContext(step);
        StringBuilder content = new StringBuilder();
        {
            String instruction = input.instruction();
            if (Objects.nonNull(input.target())) instruction += ChangeSetConstants.TARGET_TEMPLATE
                    .formatted(input.target().resourceType(), input.target().resourceId());
            agentInvoker.invokeUntil(blueprint, context, graph.instruction(step, approvals.instruction(step, instruction)),
                            event -> event instanceof ToolResultEndEvent tool && checkpointSubmitted(step, tool.getToolCallName()))
                    .takeUntilOther(heartbeat.lossSignal())
                    .transform(events -> CreativeAgentEventBuffer.coalesce(events, streamTimer, journalProperties))
                    // delayError 保证失败前已接收的文本和工具按序落库。
                    .publishOn(journalScheduler, true, journalProperties.eventQueueCapacity())
                    .doOnNext(entry -> {
                        metrics.queued(System.nanoTime() - entry.queuedAtNanos());
                        if (Objects.nonNull(entry.delta())) {
                            if (!lifecycleService.appendText(step, entry.delta(), entry.replyId(), entry.blockId(), entry.channel())) {
                                throw new AgentRuntimeException(CreativeErrorCode.OWNER_LEASE_LOST,
                                        CreativeRuntimeMessages.AGENT_STEP_OWNER_LEASE_LOST);
                            }
                            if (entry.channel() == CreativeTextChannel.CONTENT) { content.append(entry.delta()); }
                        }
                        else commitEvent(step, entry.event(), content);
                    })
                    .blockLast();
        }
        if (approvals.suspendIfProposed(step)) return;
        if (graph.suspendIfDelegated(step)) return;
        if (!lifecycleService.canContinue(step)) {
            lifecycleService.acknowledgeCancellation(step);
            return;
        }
        if (extracting) {
            String receipt = results.submitted(step.stepId());
            if (receipt == null) throw new AgentRuntimeException(CreativeErrorCode.STEP_RESULT_REQUIRED,
                    ProjectAssetError.EXTRACTION_NOT_SUBMITTED.message());
            lifecycleService.complete(step, receipt);
            return;
        }
        if (worker) {
            String result = results.submitted(step.stepId());
            if (Objects.isNull(result)) throw new AgentRuntimeException(CreativeErrorCode.STEP_RESULT_REQUIRED, CollaborationMessages.RESULT_REQUIRED);
            lifecycleService.complete(step, result);
            return;
        }
        reviewGate.requirePassedStep(step.stepId());
        approvals.requireGenerationResult(step, input.operationType());
        lifecycleService.complete(step, write(new AgentStepResult(content.toString())));
    }

    /** 字段草稿与导演演出设计无需历史对话、委派或审批，只有经校验的字段值进入最终结果。 */
    private void executePromptDraft(ClaimedCreativeStep step, CreativeStepLeaseHeartbeat heartbeat, String snapshot) {
        AgentBlueprint blueprint = restoreBlueprint(step);
        if (!blueprint.profileKey().isSingleTurnDraft()) {
            throw new AgentRuntimeException(CreativeErrorCode.RUN_CONFIG_UNAVAILABLE,
                    CreativeRuntimeMessages.AGENT_BLUEPRINT_CONTRACT_MISMATCH);
        }
        String instruction = PromptDraftRuntime.instruction(snapshot, changeSetCodec);
        budgets.reserve(step, blueprint);
        StringBuilder content = new StringBuilder();
        agentInvoker.invoke(blueprint, runtimeContext(step), instruction)
                .takeUntilOther(heartbeat.lossSignal())
                .transform(events -> CreativeAgentEventBuffer.coalesce(events, streamTimer, journalProperties))
                .publishOn(journalScheduler, true, journalProperties.eventQueueCapacity())
                .doOnNext(entry -> handleDraftEntry(step, entry, content))
                .blockLast();
        if (!lifecycleService.canContinue(step)) {
            lifecycleService.acknowledgeCancellation(step);
            return;
        }
        PromptDraftOutput output = PromptDraftRuntime.parseOutput(snapshot, content.toString(), changeSetCodec, step.stepId());
        PromptDraftRequest.Field autoApplyField = resolveAutoApplyField(snapshot);
        if (autoApplyField != null) {
            lifecycleService.completeWithFence(step,
                    () -> persistAutoApplyAndSerialize(step, snapshot, autoApplyField, output));
            return;
        }
        boolean completed = lifecycleService.complete(step, write(new AgentStepResult(output.value(), output.valueZh())));
        if (completed) {
            translationPersistence.backfillIfApplicable(step.projectId(), snapshot, output.value());
        }
    }

    /** 识别当前单轮草稿任务是否需要在围栏事务内同步自动落库，返回目标字段类型或空。 */
    private PromptDraftRequest.Field resolveAutoApplyField(String snapshotJson) {
        if (!StringUtils.hasText(snapshotJson)) {
            return null;
        }
        try {
            PromptDraftSnapshot parsed = changeSetCodec.read(snapshotJson, PromptDraftSnapshot.class);
            if (PromptDraftMode.resolve(parsed.mode()) != PromptDraftMode.GENERATE) {
                return null;
            }
            PromptDraftContext context = parsed.context();
            if (context == null || !Boolean.TRUE.equals(context.autoApply())) {
                return null;
            }
            PromptDraftRequest.Field field = context.field();
            if (field == PromptDraftRequest.Field.WORLD_VISUAL_BIBLE || field == PromptDraftRequest.Field.ASSET_PROFILE) {
                return field;
            }
            return null;
        } catch (ChangeSetCorruptedException exception) {
            return null;
        }
    }

    /** 在围栏事务内执行自动落库并将明确持久化结果写入最终 Step 输出。 */
    private String persistAutoApplyAndSerialize(
            ClaimedCreativeStep step,
            String snapshot,
            PromptDraftRequest.Field field,
            PromptDraftOutput output) {
        PromptAutoApplyOutcome outcome;
        if (field == PromptDraftRequest.Field.WORLD_VISUAL_BIBLE) {
            outcome = worldVisualBibleService == null
                    ? PromptAutoApplyOutcome.notPersisted("世界美术圣经持久化服务不可用，未自动保存。")
                    : worldVisualBibleService.applyDraftWithOutcome(step.projectId(), step.userId(), snapshot, output.value());
        } else {
            outcome = assetConceptPersistence == null
                    ? PromptAutoApplyOutcome.notPersisted("资产概念持久化服务不可用，未自动保存。")
                    : assetConceptPersistence.applyWithOutcome(step.projectId(), step.userId(), snapshot, output.value());
        }
        return write(new AgentStepResult(output.value(), output.valueZh(), outcome.persisted(), outcome.message()));
    }

    /** 单轮草稿实时流式写入思考过程（REASONING），原始 JSON 正文仅在内存中收集并经校验后进入最终结果。 */
    private void handleDraftEntry(ClaimedCreativeStep step, CreativeAgentEventBuffer.Entry entry, StringBuilder content) {
        if (Objects.nonNull(entry.delta())) {
            if (entry.channel() == CreativeTextChannel.REASONING) {
                metrics.queued(System.nanoTime() - entry.queuedAtNanos());
                if (!lifecycleService.appendText(step, entry.delta(), entry.replyId(), entry.blockId(), CreativeTextChannel.REASONING)) {
                    throw new AgentRuntimeException(CreativeErrorCode.OWNER_LEASE_LOST,
                            CreativeRuntimeMessages.AGENT_STEP_OWNER_LEASE_LOST);
                }
            } else {
                content.append(entry.delta());
            }
            return;
        }
        AgentEvent event = entry.event();
        if (event instanceof AgentResultEvent result && content.isEmpty() && Objects.nonNull(result.getResult())
                && Objects.nonNull(result.getResult().getTextContent())) {
            content.append(result.getResult().getTextContent());
        } else if (event instanceof ExceedMaxItersEvent) {
            throw new AgentRuntimeException(CreativeErrorCode.MODEL_INVOCATION_FAILED,
                    CreativeRuntimeMessages.AGENT_MAX_TURNS_EXCEEDED);
        }
    }

    /** 只有会提交检查点的工具才查数据库，读取工具结束不再触发三次额外查询。 */
    private boolean checkpointSubmitted(ClaimedCreativeStep step, String toolName) {
        if (CapabilityName.SUBMIT_CREATIVE_STEP_RESULT.code().equals(toolName)
                || CapabilityName.REGISTER_CHAPTER_ASSETS.code().equals(toolName)) {
            return Objects.nonNull(results.submitted(step.stepId()));
        }
        if (CapabilityName.DELEGATE_CREATIVE_PLAN.code().equals(toolName)) {
            return delegation.hasDraft(step.runId(), step.stepId());
        }
        return Set.of(CapabilityName.PROPOSE_SCRIPT_CHANGE.code(), CapabilityName.PROPOSE_STORYBOARD_CHANGE.code(),
                CapabilityName.PROPOSE_IMAGE_GENERATION.code(), CapabilityName.PROPOSE_VIDEO_GENERATION.code(),
                CapabilityName.PROPOSE_ASSET_EDIT.code(), CapabilityName.PROPOSE_PROJECT_EDIT.code(),
                CapabilityName.START_PROJECT_TASK.code()).contains(toolName) && approvals.hasDraft(step.stepId());
    }

    /** 恢复 Blueprint，并复核 Step 独立保存的指纹列。 */
    private AgentBlueprint restoreBlueprint(ClaimedCreativeStep step) {
        if (!StringUtils.hasText(step.blueprintSnapshotJson())) {
            throw new AgentRuntimeException(
                    CreativeErrorCode.RUN_CONFIG_UNAVAILABLE,
                    CreativeRuntimeMessages.AGENT_STEP_BLUEPRINT_REQUIRED);
        }
        if (!StringUtils.hasText(step.stateSessionId())) {
            throw new AgentRuntimeException(
                    CreativeErrorCode.RUN_CONFIG_UNAVAILABLE,
                    CreativeRuntimeMessages.AGENT_STEP_STATE_SESSION_REQUIRED);
        }
        AgentBlueprint blueprint = blueprintCodec.deserialize(step.blueprintSnapshotJson());
        if (!Objects.equals(blueprint.fingerprint(), step.blueprintFingerprint())) {
            throw new AgentRuntimeException(
                    CreativeErrorCode.RUN_CONFIG_UNAVAILABLE,
                    CreativeRuntimeMessages.AGENT_BLUEPRINT_CONTRACT_MISMATCH);
        }
        return blueprint;
    }

    /** 构造不依赖线程本地变量的可信 Agent 调用上下文。 */
    private AgentRuntimeContext runtimeContext(ClaimedCreativeStep step) {
        if (Objects.isNull(step.deadlineAt())) {
            throw new AgentRuntimeException(
                    CreativeErrorCode.DEADLINE_EXCEEDED,
                    CreativeRuntimeMessages.AGENT_STEP_DEADLINE_EXCEEDED);
        }
        Instant deadline = step.deadlineAt().atZone(ZoneId.systemDefault()).toInstant();
        if (!deadline.isAfter(Instant.now())) {
            throw new AgentRuntimeException(
                    CreativeErrorCode.DEADLINE_EXCEEDED,
                    CreativeRuntimeMessages.AGENT_STEP_DEADLINE_EXCEEDED);
        }
        return new AgentRuntimeContext(
                step.userId(),
                step.projectId(),
                step.conversationId(),
                step.runId(),
                step.stepId(),
                step.stateSessionId(),
                step.ownerInstanceId(),
                step.ownerEpoch(),
                deadline,
                step.permissionPolicy());
    }

    /** 将 AgentScope 事件映射为稳定的 Manga 事件契约。 */
    private void commitEvent(ClaimedCreativeStep step, AgentEvent event, StringBuilder content) {
        boolean committed = true;
        if (event instanceof TextBlockDeltaEvent textEvent && StringUtils.hasText(textEvent.getDelta())) {
            content.append(textEvent.getDelta());
            committed = lifecycleService.appendDelta(step, textEvent.getDelta());
        } else if (event instanceof ToolResultStartEvent toolEvent) {
            committed = lifecycleService.appendToolStarted(
                    step, toolEvent.getToolCallId(), toolEvent.getToolCallName());
        } else if (event instanceof ToolResultEndEvent toolEvent) {
            committed = lifecycleService.appendToolCompleted(
                    step, toolEvent.getToolCallId(), toolEvent.getToolCallName(),
                    toolStatus(toolEvent));
        } else if (event instanceof AgentResultEvent resultEvent
                && content.isEmpty()
                && Objects.nonNull(resultEvent.getResult())
                && StringUtils.hasText(resultEvent.getResult().getTextContent())) {
            String result = resultEvent.getResult().getTextContent();
            content.append(result);
            committed = lifecycleService.appendDelta(step, result);
        } else if (event instanceof ExceedMaxItersEvent) {
            throw new AgentRuntimeException(
                    CreativeErrorCode.MODEL_INVOCATION_FAILED,
                    CreativeRuntimeMessages.AGENT_MAX_TURNS_EXCEEDED);
        }
        if (!committed) {
            throw new AgentRuntimeException(
                    CreativeErrorCode.OWNER_LEASE_LOST,
                    CreativeRuntimeMessages.AGENT_STEP_OWNER_LEASE_LOST);
        }
    }

    /** 将 AgentScope 工具终态收敛为 Manga 的稳定公开枚举。 */
    private CreativeToolStatus toolStatus(ToolResultEndEvent event) {
        return switch (event.getState()) {
            case SUCCESS -> CreativeToolStatus.SUCCESS;
            case ERROR -> CreativeToolStatus.ERROR;
            case INTERRUPTED -> CreativeToolStatus.INTERRUPTED;
            case DENIED -> CreativeToolStatus.DENIED;
            case RUNNING -> CreativeToolStatus.RUNNING;
        };
    }

    /** 解析受理时持久化的类型化输入。 */
    private CreativeStepInput readInput(String inputJson) {
        try {
            return objectMapper.readValue(inputJson, CreativeStepInput.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(CreativeRuntimeMessages.EVENT_PAYLOAD_CORRUPTED, exception);
        }
    }

    /** 序列化最终文本，供 Step 结果审计和后续消息投影使用。 */
    private String write(AgentStepResult result) {
        try {
            return objectMapper.writeValueAsString(result);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    CreativeRuntimeMessages.AGENT_STEP_OUTPUT_SERIALIZATION_FAILED, exception);
        }
    }
}
