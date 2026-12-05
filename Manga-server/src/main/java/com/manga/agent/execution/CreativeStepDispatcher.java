package com.manga.agent.execution;

import com.manga.agent.domain.CreativeOperationType;
import com.manga.common.constant.AsyncConstants;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * 在受控业务线程池中领取并执行 Step，重复调度由原子领取自然去重；
 * 提示词草稿任务路由到独立隔离线程池，避免与主助手对话线程相互阻塞。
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
    /** 提示词草稿与互译任务使用的隔离有界线程池。 */
    private final Executor promptDraftTaskExecutor;
    /** 用于 Outbox 与恢复调度按 Step 解析操作类型的步骤仓储。 */
    private final CreativeStepRepository stepRepository;
    /** 用于 Outbox 与恢复调度按 Run 解析操作类型的运行仓储。 */
    private final CreativeRunRepository runRepository;

    /** 兼容仅传入单一执行器的既有单元测试构造。 */
    public CreativeStepDispatcher(
            CreativeStepClaimService claimService,
            CreativeStepExecutorRegistry executorRegistry,
            CreativeStepLifecycleService lifecycleService,
            Executor taskExecutor) {
        this(claimService, executorRegistry, lifecycleService, taskExecutor, taskExecutor, null, null);
    }

    /** 注入主创作线程池、提示词草稿隔离线程池及恢复路由所需仓储。 */
    @Autowired
    public CreativeStepDispatcher(
            CreativeStepClaimService claimService,
            CreativeStepExecutorRegistry executorRegistry,
            CreativeStepLifecycleService lifecycleService,
            @Qualifier(AsyncConstants.MANGA_CREATIVE_TASK_EXECUTOR) Executor taskExecutor,
            @Qualifier(AsyncConstants.MANGA_PROMPT_DRAFT_TASK_EXECUTOR) Executor promptDraftTaskExecutor,
            CreativeStepRepository stepRepository,
            CreativeRunRepository runRepository) {
        this.claimService = claimService;
        this.executorRegistry = executorRegistry;
        this.lifecycleService = lifecycleService;
        this.taskExecutor = taskExecutor;
        this.promptDraftTaskExecutor = promptDraftTaskExecutor;
        this.stepRepository = stepRepository;
        this.runRepository = runRepository;
    }

    /** 非阻塞提交一次调度；Outbox 补投、Redis 信号与恢复扫描共用此入口，按操作类型路由至对应线程池。 */
    public void dispatchAsync(String stepId, long scheduleVersion) {
        dispatchAsync(stepId, scheduleVersion, resolveOperationType(stepId));
    }

    /** 非阻塞提交已知操作类型的调度；受理事务提交回调直接路由，免去额外数据库查询。 */
    public void dispatchAsync(String stepId, long scheduleVersion, CreativeOperationType operationType) {
        selectExecutor(operationType).execute(() -> dispatch(stepId, scheduleVersion));
    }

    /** 按业务操作类型选择执行池：提示词草稿进入独立隔离池，其余创作步骤进入主创作池。 */
    private Executor selectExecutor(CreativeOperationType operationType) {
        return operationType == CreativeOperationType.GENERATE_PROMPT_DRAFT
                ? promptDraftTaskExecutor
                : taskExecutor;
    }

    /** 为无操作类型提示的恢复调度查询对应 Run 的业务操作类型。 */
    private CreativeOperationType resolveOperationType(String stepId) {
        if (stepRepository == null || runRepository == null) {
            return null;
        }
        return stepRepository.findByStepId(stepId)
                .map(CreativeStep::getRunId)
                .flatMap(runRepository::findByRunId)
                .map(CreativeRun::getOperationType)
                .orElse(null);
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
