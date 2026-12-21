package com.manga.agent.execution;

import com.manga.agent.application.CreativeEventService;
import com.manga.agent.collaboration.CreativeStepSettled;
import com.manga.agent.state.AgentStateSessionService;
import org.springframework.context.ApplicationEventPublisher;
import com.manga.agent.application.CreativeRunAggregationService;
import com.manga.agent.config.CreativeExecutionProperties;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.domain.CreativeRuntimeMessages;
import com.manga.agent.domain.CreativeStepStatus;
import com.manga.agent.domain.CreativeToolStatus;
import com.manga.agent.domain.SystemActor;
import com.manga.agent.event.ContentDeltaEventPayload;
import com.manga.agent.event.CreativeTextChannel;
import com.manga.agent.event.CreativeProgressMetrics;
import com.manga.agent.event.CreativeEventSources;
import com.manga.agent.event.StepCompletedEventPayload;
import com.manga.agent.event.ToolExecutionEventPayload;
import com.manga.agent.event.ToolActivitySummaries;
import com.manga.agent.event.StepFailedEventPayload;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.function.Supplier;
import com.manga.agent.blueprint.AgentBlueprintCodec;
import com.manga.agent.collaboration.DynamicAgentBlueprintFactory;

/**
 * 使用 owner epoch 围栏提交执行中事件和 Step 终态。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CreativeStepLifecycleService {

    private final CreativeStepRepository stepRepository;
    private final CreativeRunRepository runRepository;
    private final CreativeEventService eventService;
    private final CreativeRunAggregationService aggregationService;
    private final CreativeExecutionProperties properties;
    private final AgentStateSessionService sessions;
    private final ApplicationEventPublisher publisher;
    private final AgentBlueprintCodec blueprints;
    private final ToolActivitySummaries summaries;
    private final CreativeProgressMetrics metrics;

    /** 判断当前执行器是否仍持有有效运行权；取消或租约过期时返回 false。 */
    @Transactional(readOnly = true)
    public boolean canContinue(ClaimedCreativeStep claimed) {
        CreativeStep current = stepRepository.findByStepId(claimed.stepId()).orElse(null);
        return Objects.nonNull(current)
                && current.getStatus() == CreativeStepStatus.RUNNING
                && claimed.ownerInstanceId().equals(current.getOwnerInstanceId())
                && claimed.ownerEpoch() == current.getOwnerEpoch()
                && Objects.nonNull(current.getLeaseUntil())
                && current.getLeaseUntil().isAfter(LocalDateTime.now());
    }

    /** 在校验 owner epoch 后追加一段可恢复的流式文本事件。 */
    @Transactional
    public boolean appendDelta(ClaimedCreativeStep claimed, String delta) {
        return appendOwnedEvent(claimed, CreativeEventType.CONTENT_DELTA,
                new ContentDeltaEventPayload(delta, claimed.ownerEpoch(), null, null));
    }

    /** 正文与供应商分析分别追加，身份边界由事件合并器保留。 */
    @Transactional
    public boolean appendText(ClaimedCreativeStep claimed, String delta, String replyId, String blockId, CreativeTextChannel channel) {
        return appendOwnedEvent(claimed, channel == CreativeTextChannel.REASONING
                        ? CreativeEventType.REASONING_DELTA : CreativeEventType.CONTENT_DELTA,
                new ContentDeltaEventPayload(delta, claimed.ownerEpoch(), replyId, blockId));
    }

    /** 追加不暴露参数和结果正文的工具开始事件。 */
    @Transactional
    public boolean appendToolStarted(ClaimedCreativeStep claimed, String toolCallId, String toolName) {
        return appendOwnedEvent(claimed, CreativeEventType.TOOL_STARTED,
                new ToolExecutionEventPayload(toolCallId, toolName, CreativeToolStatus.RUNNING,
                        3, claimed.ownerEpoch(), null, null, LocalDateTime.now(), null));
    }

    /** 追加不暴露参数和结果正文的工具完成事件。 */
    @Transactional
    public boolean appendToolCompleted(
            ClaimedCreativeStep claimed,
            String toolCallId,
            String toolName,
            CreativeToolStatus status) {
        var summary = summaries.take(claimed.runId(), claimed.stepId(), claimed.ownerEpoch(), toolCallId);
        return appendOwnedEvent(claimed, CreativeEventType.TOOL_COMPLETED,
                new ToolExecutionEventPayload(toolCallId, toolName, status, 3, claimed.ownerEpoch(),
                        Objects.isNull(summary) ? null : summary.inputSummary(),
                        Objects.isNull(summary) ? null : summary.resultSummary(),
                        Objects.isNull(summary) ? null : summary.startedAt(),
                        Objects.isNull(summary) ? LocalDateTime.now() : summary.finishedAt(),
                        Objects.isNull(summary) ? null : summary.inputFingerprint(),
                        Objects.isNull(summary) ? null : summary.reused(),
                        Objects.isNull(summary) ? null : summary.callCount(),
                        Objects.isNull(summary) ? null : summary.actionLabel(),
                        Objects.isNull(summary) ? null : summary.target(),
                        Objects.isNull(summary) ? null : summary.failureReason()));
    }

    /** 周期续签 Step 执行租约；取消、过期或 owner 变化时返回 false。 */
    @Transactional
    public boolean renewLease(ClaimedCreativeStep claimed) {
        LocalDateTime now = LocalDateTime.now();
        if (Objects.isNull(claimed.deadlineAt()) || !claimed.deadlineAt().isAfter(now)) {
            return false;
        }
        return stepRepository.renewLease(claimed.stepId(), claimed.ownerInstanceId(),
                claimed.ownerEpoch(), now, now.plus(properties.stepLease()),
                SystemActor.STEP_EXECUTION.code());
    }

    /** 在 owner epoch 和有效租约校验后追加一条 Agent 可见事件。 */
    private boolean appendOwnedEvent(
            ClaimedCreativeStep claimed,
            CreativeEventType eventType,
            Object payload) {
        long started = System.nanoTime();
        var run = runRepository.lockByRunId(claimed.runId());
        CreativeStep current = stepRepository.findByStepId(claimed.stepId()).orElseThrow();
        if (Objects.isNull(claimed.deadlineAt()) || !claimed.deadlineAt().isAfter(LocalDateTime.now())
                || current.getStatus() != CreativeStepStatus.RUNNING
                || !Objects.equals(current.getOwnerInstanceId(), claimed.ownerInstanceId())
                || current.getOwnerEpoch() != claimed.ownerEpoch() || Objects.isNull(current.getLeaseUntil())
                || !current.getLeaseUntil().isAfter(LocalDateTime.now())) {
            return false;
        }
        // Worker 执行细节写入 Journal，正文投影按 source 排除，时间线仍可重建。
        eventService.appendLocked(run, claimed.stepId(), eventType,
                Objects.nonNull(current.getParentStepId()) ? CreativeEventSources.WORKER : CreativeEventSources.AGENT_SCOPE,
                null, payload);
        metrics.persisted(System.nanoTime() - started);
        log.debug("Agent event persisted stepId={} epoch={} type={} durationMs={}",
                claimed.stepId(), claimed.ownerEpoch(), eventType, (System.nanoTime() - started) / 1_000_000);
        return true;
    }

    /** 使用围栏原子完成 Step，然后触发 Run 聚合。 */
    @Transactional
    public boolean complete(ClaimedCreativeStep claimed, String outputJson) {
        return completeInternal(claimed, outputJson, false, null);
    }

    /**
     * 在 Run 锁与执行权围栏校验通过后，在同一事务内执行自动持久化回调并完成步骤。
     * 若回调写库后最终执行权校验失败，抛出租约丢失异常以回滚整笔事务，保持业务写入与步骤完成原子一致。
     *
     * @param claimed 当前领取的步骤快照
     * @param outputAfterFence 通过前置围栏后执行的自动落库与输出序列化回调
     * @return 是否成功提交完成状态
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public boolean completeWithFence(ClaimedCreativeStep claimed, Supplier<String> outputAfterFence) {
        return completeInternal(claimed, null, true, outputAfterFence);
    }

    /** 在 Run 锁保护下校验步骤归属，再落盘输出、记录完成事件并聚合 Run 状态。 */
    private boolean completeInternal(
            ClaimedCreativeStep claimed,
            String presetOutputJson,
            boolean preCheckStep,
            Supplier<String> outputSupplier) {
        runRepository.lockByRunId(claimed.runId());
        String outputJson = presetOutputJson;
        if (preCheckStep) {
            LocalDateTime now = LocalDateTime.now();
            CreativeStep current = stepRepository.findByStepId(claimed.stepId()).orElse(null);
            if (Objects.isNull(current) || !isOwnedRunning(current, claimed, now)) {
                acknowledgeCancellation(claimed);
                return false;
            }
            outputJson = outputSupplier.get();
        }
        boolean completed = stepRepository.completeOwned(claimed.stepId(), claimed.ownerInstanceId(),
                claimed.ownerEpoch(), outputJson, LocalDateTime.now(), SystemActor.STEP_EXECUTION.code());
        if (!completed) {
            if (preCheckStep) {
                // outputSupplier 已在当前事务内写入业务数据，必须通过异常触发事务回滚。
                throw new AgentRuntimeException(
                        CreativeErrorCode.OWNER_LEASE_LOST,
                        CreativeRuntimeMessages.AGENT_STEP_OWNER_LEASE_LOST);
            }
            acknowledgeCancellation(claimed);
            return false;
        }
        eventService.append(claimed.runId(), claimed.stepId(), CreativeEventType.STEP_COMPLETED,
                CreativeEventSources.RUNTIME, null,
                new StepCompletedEventPayload(claimed.stepId(), claimed.ownerEpoch()));
        sessions.retireSession(claimed.stateSessionId());
        if (Objects.nonNull(claimed.blueprintSnapshotJson()) && blueprints.deserialize(claimed.blueprintSnapshotJson()).profileId()
                .startsWith(DynamicAgentBlueprintFactory.ID_PREFIX)) {
            eventService.append(claimed.runId(), claimed.stepId(), CreativeEventType.DYNAMIC_AGENT_RESULT,
                    CreativeEventSources.RUNTIME, null, new DynamicResult(claimed.stepId(), outputJson));
        }
        publisher.publishEvent(new CreativeStepSettled(claimed.runId()));
        aggregationService.aggregate(claimed.runId());
        return true;
    }

    /** 校验数据库中的步骤记录是否仍处于 RUNNING 且归属当前有效执行权。 */
    private static boolean isOwnedRunning(CreativeStep current, ClaimedCreativeStep claimed, LocalDateTime now) {
        return current.getStatus() == CreativeStepStatus.RUNNING
                && Objects.equals(current.getOwnerInstanceId(), claimed.ownerInstanceId())
                && current.getOwnerEpoch() == claimed.ownerEpoch()
                && Objects.nonNull(current.getLeaseUntil())
                && current.getLeaseUntil().isAfter(now);
    }

    /** 结构化结果的事件审计，不改变消息投影。 */
    public record DynamicResult(
            /** 来源步骤。 */ String stepId,
            /** 经 Worker schema 校验后的不可变结果 JSON。 */ String resultJson
    ) { }

    /** 使用围栏原子失败 Step，并触发 Run 聚合。 */
    @Transactional
    public void fail(ClaimedCreativeStep claimed, Throwable failure) {
        runRepository.lockByRunId(claimed.runId());
        AgentRuntimeException runtimeException = CreativeExecutionFailure.classify(failure);
        String errorMessage = runtimeException.getMessage();
        CreativeErrorCode errorCode = runtimeException.errorCode();
        boolean failed = stepRepository.failOwned(claimed.stepId(), claimed.ownerInstanceId(),
                claimed.ownerEpoch(), errorCode.code(), errorMessage,
                LocalDateTime.now(), SystemActor.STEP_EXECUTION.code());
        if (!failed) {
            acknowledgeCancellation(claimed);
            return;
        }
        eventService.append(claimed.runId(), claimed.stepId(), CreativeEventType.STEP_FAILED,
                CreativeEventSources.RUNTIME, null, new StepFailedEventPayload(2, claimed.ownerEpoch(), errorCode.code(), errorMessage));
        sessions.retireSession(claimed.stateSessionId());
        publisher.publishEvent(new CreativeStepSettled(claimed.runId()));
        aggregationService.aggregate(claimed.runId());
    }

    /** 当前 owner 在观察到取消请求后确认取消，并触发 Run 聚合。 */
    @Transactional
    public void acknowledgeCancellation(ClaimedCreativeStep claimed) {
        runRepository.lockByRunId(claimed.runId());
        boolean cancelled = stepRepository.cancelOwned(claimed.stepId(), claimed.ownerInstanceId(),
                claimed.ownerEpoch(), LocalDateTime.now(), SystemActor.STEP_EXECUTION.code());
        if (cancelled) {
            sessions.retireSession(claimed.stateSessionId());
            publisher.publishEvent(new CreativeStepSettled(claimed.runId()));
            aggregationService.aggregate(claimed.runId());
        }
    }
}
