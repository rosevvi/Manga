package com.manga.agent.operations;

import com.manga.agent.blueprint.AgentBlueprint;
import com.manga.agent.capability.AgentRuntimeContext;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.execution.CreativeExecutionFailure;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.harness.InvocationActivity;
import com.manga.agent.domain.CreativeRuntimeMessages;
import com.manga.agent.profile.AgentProfileKey;
import lombok.extern.slf4j.Slf4j;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import com.manga.common.constant.AsyncConstants;
import com.manga.entity.ModelCallLedger;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.ToolSchema;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.ExecutionConfig;
import io.agentscope.core.message.Msg;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import java.time.ZoneOffset;
import java.time.LocalDateTime;
import java.time.Duration;
import java.util.Objects;
import java.util.List;
import java.util.concurrent.TimeoutException;

/** 每个 Harness 使用独立包装器；Kernel 仍独占底层模型，包装器不关闭共享客户端。 */
@Component
@Slf4j
public class MeteredModelFactory {
    /** 单个账本调用只对应一次供应商尝试，覆盖 SDK 默认三次自动重试。 */
    private final ModelUsageService usage;
    private final Scheduler scheduler;
    private final Scheduler streamTimer;
    private final RuntimeOperationsProperties properties;

    public MeteredModelFactory(ModelUsageService usage, @Qualifier(AsyncConstants.MANGA_BLOCKING_SCHEDULER) Scheduler scheduler,
            @Qualifier(AsyncConstants.MANGA_STREAM_TIMER) Scheduler streamTimer,
            RuntimeOperationsProperties properties) {
        this.usage = usage; this.scheduler = scheduler;
        this.streamTimer = streamTimer; this.properties = properties;
    }

    /** 模型与工具共用一次 Harness 的进展计数，停滞时在记录模型调用之前拒绝下一轮。 */
    public Model wrap(Model delegate, AgentBlueprint blueprint, AgentRuntimeContext context, InvocationActivity activity) {
        boolean promptDraft = blueprint.profileKey() == AgentProfileKey.PROMPT_DESIGNER;
        return new Model() {
            private final AtomicBoolean fieldDraftInvoked = new AtomicBoolean();

            @Override public String getModelName() { return delegate.getModelName(); }
            @Override public int getContextWindowSize() { return delegate.getContextWindowSize(); }
            @Override public boolean supportsNativeStructuredOutput() { return delegate.supportsNativeStructuredOutput(); }
            @Override public boolean supportsNativeStructuredOutputWithTools() { return delegate.supportsNativeStructuredOutputWithTools(); }
            @Override
            public Flux<ChatResponse> stream(List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
                AtomicBoolean first = new AtomicBoolean();
                AtomicReference<String> finishReason = new AtomicReference<>();
                return Flux.usingWhen(Mono.fromCallable(() -> {
                            // 字段草稿只调用一次模型，框架触发额外推理时不再请求供应商。
                            if (promptDraft && !fieldDraftInvoked.compareAndSet(false, true)) {
                                throw new AgentRuntimeException(CreativeErrorCode.MODEL_INVOCATION_FAILED,
                                        CreativeRuntimeMessages.AGENT_MAX_TURNS_EXCEEDED);
                            }
                            // 无工具的 Compaction 调用不算一次 Agent 行动轮次。
                            activity.beforeModel(Objects.nonNull(tools) && !tools.isEmpty());
                            return usage.begin(blueprint, context);
                        }).subscribeOn(scheduler),
                        call -> Flux.defer(() -> call.getExpiresAt().isAfter(LocalDateTime.now(ZoneOffset.UTC))
                                        ? delegate.stream(messages, tools, singleAttempt(call, options))
                                        : Flux.error(new TimeoutException()))
                                .timeout(properties.idleTimeout(), Flux.error(new AgentRuntimeException(
                                        CreativeErrorCode.MODEL_IDLE_TIMEOUT, CreativeExecutionFailure.IDLE)), streamTimer)
                                .takeUntilOther(callDeadline(call, context))
                                .doOnNext(response -> {
                                    if (first.compareAndSet(false, true)) log.info("Model first data callId={} stepId={} epoch={} durationMs={}",
                                            call.getCallId(), context.stepId(), context.ownerEpoch(),
                                            Duration.between(call.getStartedAt(), LocalDateTime.now(ZoneOffset.UTC)).toMillis());
                                    ModelUsageService.observe(call, response.getUsage());
                                    String reportedFinishReason = response.getFinishReason();
                                    if (promptDraft && reportedFinishReason != null && !reportedFinishReason.isBlank()) {
                                        finishReason.set(reportedFinishReason);
                                    }
                                })
                                .doOnComplete(() -> {
                                    if (promptDraft) {
                                        log.info("Prompt draft model stream completed callId={} stepId={} finishReason={} "
                                                        + "outputTokens={} reasoningTokens={}",
                                                call.getCallId(), context.stepId(), safeFinishReason(finishReason.get()),
                                                call.getOutputTokens(), call.getReasoningTokens());
                                    }
                                })
                                .onBackpressureBuffer(512),
                        call -> close(call, ModelCallStatus.SUCCEEDED, null),
                        (call, error) -> close(call, ModelCallStatus.FAILED, error),
                        call -> close(call, ModelCallStatus.CANCELLED, null));
            }
        };
    }

    /** 只输出已知协议值，避免供应商返回的任意内容进入日志。 */
    private static String safeFinishReason(String finishReason) {
        return switch (finishReason) {
            case null -> "unreported";
            case "stop", "length", "tool_calls", "content_filter", "function_call",
                    "insufficient_system_resource" -> finishReason;
            default -> "other";
        };
    }

    /** 同时约束 SDK 自带计时与重试，避免下层默认值提前结束或重复调用。 */
    private GenerateOptions singleAttempt(ModelCallLedger call, GenerateOptions options) {
        Duration remaining = Duration.between(LocalDateTime.now(ZoneOffset.UTC), call.getExpiresAt());
        GenerateOptions enforced = GenerateOptions.builder().executionConfig(ExecutionConfig.builder()
                .maxAttempts(1).timeout(remaining).build()).build();
        return GenerateOptions.mergeOptions(enforced, options);
    }

    /** 账本关闭在受控阻塞线程池中完成；数据库失败保留 STARTED 等待超时标记 UNKNOWN。 */
    private Mono<Void> close(ModelCallLedger call, ModelCallStatus status, Throwable failure) {
        log.info("Model call finished callId={} stepId={} epoch={} status={} durationMs={} failureType={}",
                call.getCallId(), call.getStepId(), call.getOwnerEpoch(), status,
                Duration.between(call.getStartedAt(), LocalDateTime.now(ZoneOffset.UTC)).toMillis(),
                Objects.isNull(failure) ? null : failure.getClass().getSimpleName());
        return Mono.fromRunnable(() -> usage.finish(call, status, failure)).subscribeOn(scheduler).then();
    }

    /** 只有独立的单次时限更早时才设置计时器，Run 期限由 Harness 执行。 */
    private Mono<Void> callDeadline(ModelCallLedger call, AgentRuntimeContext context) {
        if (!call.getExpiresAt().toInstant(ZoneOffset.UTC).isBefore(context.deadline())) return Mono.never();
        Duration remaining = Duration.between(LocalDateTime.now(ZoneOffset.UTC), call.getExpiresAt());
        return Mono.delay(remaining.isNegative() ? Duration.ZERO : remaining, streamTimer)
                .flatMap(ignored -> Mono.error(new AgentRuntimeException(CreativeErrorCode.MODEL_TIMEOUT, CreativeExecutionFailure.TIMEOUT)));
    }
}
