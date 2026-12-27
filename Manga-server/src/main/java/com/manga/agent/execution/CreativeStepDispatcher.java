package com.manga.agent.execution;

import com.manga.common.constant.AsyncConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * 在受控业务线程池中领取并执行 Step，重复调度由原子领取自然去重；
 */
@Component
@Slf4j
public class CreativeStepDispatcher {

    /** 纳秒转毫秒的换算除数。 */
    private static final long NANOS_PER_MILLISECOND = 1_000_000L;

    /** Step 原子领取服务。 */
    private final CreativeStepClaimService claimService;
    /** 按步骤类型分发执行器的注册表。 */
    private final CreativeStepExecutorRegistry executorRegistry;
    /** Step 生命周期与围栏提交服务。 */
    private final CreativeStepLifecycleService lifecycleService;
    /** 主创作步骤使用的有界线程池。 */
    private final Executor taskExecutor;

    public CreativeStepDispatcher(
            CreativeStepClaimService claimService,
            CreativeStepExecutorRegistry executorRegistry,
            CreativeStepLifecycleService lifecycleService,
            @Qualifier(AsyncConstants.MANGA_CREATIVE_TASK_EXECUTOR) Executor taskExecutor) {
        this.claimService = claimService;
        this.executorRegistry = executorRegistry;
        this.lifecycleService = lifecycleService;
        this.taskExecutor = taskExecutor;
    }

    /** 提交、补投和恢复共用同一个创作执行池。 */
    public void dispatchAsync(String stepId, long scheduleVersion) {
        taskExecutor.execute(() -> dispatch(stepId, scheduleVersion));
    }

    /** 原子领取后路由到类型化执行器；未领取表示重复或过期信号。 */
    private void dispatch(String stepId, long scheduleVersion) {
        ClaimedCreativeStep owned = null;
        long started = System.nanoTime();
        try {
            Optional<ClaimedCreativeStep> claimed = claimService.claim(stepId, scheduleVersion);
            if (claimed.isEmpty()) {
                return;
            }
            ClaimedCreativeStep step = claimed.get();
            owned = step;
            log.info("Creative Step claimed stepId={} epoch={} durationMs={}",
                    stepId, step.ownerEpoch(), (System.nanoTime() - started) / NANOS_PER_MILLISECOND);
            executorRegistry.require(step.stepType()).execute(step);
        } catch (RuntimeException exception) {
            log.error("Creative Step failed stepId={} scheduleVersion={} epoch={} failureType={} code={}",
                    stepId, scheduleVersion, Objects.isNull(owned) ? null : owned.ownerEpoch(),
                    exception.getClass().getSimpleName(), CreativeExecutionFailure.classify(exception).errorCode());
            // 失败只能提交最初取得的代次，禁止重新查询后来执行器的所有权。
            if (Objects.nonNull(owned)) {
                lifecycleService.fail(owned, exception);
            }
        }
    }
}
