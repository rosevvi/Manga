package com.manga.agent.application;

import com.manga.agent.changeset.ChangeSetCorruptedException;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.prompt.PromptDraftConstants;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * 提示词草稿类后台子任务的共用有界同步等待与结果结算组件。
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class PromptDraftSyncWaiter {

    private final PromptDraftService promptDrafts;

    /**
     * 计算本次同步等待的可用时间预算，同时受限于业务等待上限与外层步骤截止余量。
     *
     * @param stepDeadline 外层步骤截止时刻（为空时使用配置上限）
     * @param configuredTimeout 业务最大同步等待时长
     * @param safetyMargin 预留给外层步骤的安全余量
     * @return 非负等待预算
     */
    public Duration remainingBudget(Instant stepDeadline, Duration configuredTimeout, Duration safetyMargin) {
        return remainingBudget(stepDeadline, configuredTimeout, safetyMargin, Clock.systemUTC());
    }

    /** 使用指定时钟计算等待预算，便于确定性测试。 */
    Duration remainingBudget(Instant stepDeadline, Duration configuredTimeout, Duration safetyMargin, Clock clock) {
        Duration timeout = configuredTimeout == null ? Duration.ZERO : configuredTimeout;
        if (timeout.isZero() || timeout.isNegative()) {
            return Duration.ZERO;
        }
        if (stepDeadline == null) {
            return timeout;
        }
        Duration margin = safetyMargin == null ? Duration.ZERO : safetyMargin;
        Duration remaining = Duration.between(clock.instant(), stepDeadline).minus(margin);
        if (remaining.isZero() || remaining.isNegative()) {
            return Duration.ZERO;
        }
        return remaining.compareTo(timeout) < 0 ? remaining : timeout;
    }

    /**
     * 批量提交子任务并在有界同步窗口内轮询等待其完成与落库确认；超出窗口的任务继续在后台完成。
     *
     * @param <T> 业务目标标识类型
     * @param projectId 所属项目主键
     * @param chapterId 关联章节主键
     * @param userId 发起用户主键
     * @param targets 待提交的业务目标集合
     * @param waitBudget 本次同步等待预算
     * @param taskLabel 结构化日志任务标签
     * @param taskStarter 单个子任务提交回调
     * @param fallbackPersister 任务未返回显式持久化标志时的兜底落库回调
     * @return 本批子任务的提交、落库成功与仍在后台运行汇总
     */
    public <T> PromptDraftSyncBatchResult submitAndAwait(
            long projectId,
            long chapterId,
            long userId,
            List<T> targets,
            Duration waitBudget,
            String taskLabel,
            Function<T, PromptDraftService.Result> taskStarter,
            BiPredicate<T, PromptDraftService.Result> fallbackPersister) {
        return submitAndAwait(
                projectId,
                chapterId,
                userId,
                targets,
                waitBudget,
                taskLabel,
                taskStarter,
                fallbackPersister,
                PromptDraftConstants.DIRECTOR_SYNC_POLL_INTERVAL_MILLIS,
                Clock.systemUTC());
    }

    /** 支持指定轮询间隔与时钟的批量等待入口。 */
    <T> PromptDraftSyncBatchResult submitAndAwait(
            long projectId,
            long chapterId,
            long userId,
            List<T> targets,
            Duration waitBudget,
            String taskLabel,
            Function<T, PromptDraftService.Result> taskStarter,
            BiPredicate<T, PromptDraftService.Result> fallbackPersister,
            long pollIntervalMillis,
            Clock clock) {
        if (targets == null || targets.isEmpty() || waitBudget == null || waitBudget.isZero() || waitBudget.isNegative()) {
            return PromptDraftSyncBatchResult.empty();
        }
        List<PromptDraftSyncItem<T>> pending = submitTargets(
                projectId, chapterId, targets, taskLabel, taskStarter);
        if (pending.isEmpty()) {
            return PromptDraftSyncBatchResult.empty();
        }
        int submittedCount = pending.size();
        int succeededCount = 0;
        long effectivePollMillis = Math.max(0L, pollIntervalMillis);
        Instant waitDeadline = clock.instant().plus(waitBudget);

        while (!pending.isEmpty()) {
            Iterator<PromptDraftSyncItem<T>> iterator = pending.iterator();
            while (iterator.hasNext()) {
                PromptDraftSyncItem<T> item = iterator.next();
                PromptDraftService.Result current = pollItem(projectId, chapterId, userId, taskLabel, item);
                if (current == null) {
                    iterator.remove();
                    continue;
                }
                if (!current.status().isTerminal()) {
                    continue;
                }
                iterator.remove();
                if (current.status() == CreativeRunStatus.COMPLETED && StringUtils.hasText(current.value())) {
                    if (settleCompleted(projectId, chapterId, taskLabel, item.target(), current, fallbackPersister)) {
                        succeededCount++;
                    }
                } else {
                    log.warn("[{}] child task ended without result projectId={} chapterId={} target={} runId={} status={} error={}",
                            taskLabel, projectId, chapterId, item.target(), current.runId(), current.status(), current.errorMessage());
                }
            }
            if (pending.isEmpty()) {
                break;
            }
            long remainingMillis = Duration.between(clock.instant(), waitDeadline).toMillis();
            if (remainingMillis <= 0L) {
                log.info("[{}] sync wait window reached; remaining={} tasks will continue in background projectId={} chapterId={} succeeded={}/{}",
                        taskLabel, pending.size(), projectId, chapterId, succeededCount, submittedCount);
                break;
            }
            if (!sleepUntilNextPoll(Math.min(effectivePollMillis, remainingMillis))) {
                break;
            }
        }
        return new PromptDraftSyncBatchResult(submittedCount, succeededCount, pending.size());
    }

    /** 依次提交全部业务目标，按异常类别记录日志，单项失败不阻塞同批其他目标。 */
    private <T> List<PromptDraftSyncItem<T>> submitTargets(
            long projectId,
            long chapterId,
            List<T> targets,
            String taskLabel,
            Function<T, PromptDraftService.Result> taskStarter) {
        List<PromptDraftSyncItem<T>> pending = new ArrayList<>(targets.size());
        for (T target : targets) {
            try {
                PromptDraftService.Result accepted = taskStarter.apply(target);
                if (accepted != null) {
                    pending.add(new PromptDraftSyncItem<>(target, accepted));
                }
            } catch (BusinessException exception) {
                log.warn("[{}] start skipped by business rule projectId={} chapterId={} target={} code={} reason={}",
                        taskLabel, projectId, chapterId, target, exception.getResponseCode().code(), exception.getMessage());
            } catch (ChangeSetCorruptedException exception) {
                log.warn("[{}] start skipped due to corrupted data projectId={} chapterId={} target={} reason={}",
                        taskLabel, projectId, chapterId, target, exception.getMessage());
            } catch (DataAccessException exception) {
                log.error("[{}] start failed due to database error projectId={} chapterId={} target={} reason={}",
                        taskLabel, projectId, chapterId, target, exception.getMessage(), exception);
            } catch (RuntimeException exception) {
                log.error("[{}] start failed due to unexpected error projectId={} chapterId={} target={} reason={}",
                        taskLabel, projectId, chapterId, target, exception.getMessage(), exception);
            }
        }
        return pending;
    }

    /** 查询单个子任务的最新状态；初始已终态直接复用。 */
    private <T> PromptDraftService.Result pollItem(
            long projectId,
            long chapterId,
            long userId,
            String taskLabel,
            PromptDraftSyncItem<T> item) {
        if (item.accepted().status().isTerminal()) {
            return item.accepted();
        }
        try {
            return promptDrafts.find(projectId, userId, item.accepted().runId());
        } catch (BusinessException exception) {
            log.warn("[{}] poll stopped by business rule projectId={} chapterId={} target={} runId={} code={} reason={}",
                    taskLabel, projectId, chapterId, item.target(), item.accepted().runId(),
                    exception.getResponseCode().code(), exception.getMessage());
            return null;
        } catch (ChangeSetCorruptedException exception) {
            log.warn("[{}] poll stopped due to corrupted step data projectId={} chapterId={} target={} runId={} reason={}",
                    taskLabel, projectId, chapterId, item.target(), item.accepted().runId(), exception.getMessage());
            return null;
        } catch (DataAccessException exception) {
            log.error("[{}] poll failed due to database error projectId={} chapterId={} target={} runId={} reason={}",
                    taskLabel, projectId, chapterId, item.target(), item.accepted().runId(), exception.getMessage(), exception);
            return null;
        } catch (RuntimeException exception) {
            log.error("[{}] poll failed due to unexpected error projectId={} chapterId={} target={} runId={} reason={}",
                    taskLabel, projectId, chapterId, item.target(), item.accepted().runId(), exception.getMessage(), exception);
            return null;
        }
    }

    /** 优先采信步骤结果携带的持久化标志，未标注时在持久化事务外执行兜底落库并分类记录异常。 */
    private <T> boolean settleCompleted(
            long projectId,
            long chapterId,
            String taskLabel,
            T target,
            PromptDraftService.Result completed,
            BiPredicate<T, PromptDraftService.Result> fallbackPersister) {
        if (Boolean.TRUE.equals(completed.persisted())) {
            return true;
        }
        if (Boolean.FALSE.equals(completed.persisted())) {
            log.warn("[{}] child task completed without persisting projectId={} chapterId={} target={} runId={} reason={}",
                    taskLabel, projectId, chapterId, target, completed.runId(), completed.persistError());
            return false;
        }
        if (fallbackPersister == null) {
            return false;
        }
        try {
            return fallbackPersister.test(target, completed);
        } catch (ChangeSetCorruptedException exception) {
            log.warn("[{}] fallback persistence skipped due to invalid data projectId={} chapterId={} target={} runId={} reason={}",
                    taskLabel, projectId, chapterId, target, completed.runId(), exception.getMessage());
            return false;
        } catch (BusinessException exception) {
            log.warn("[{}] fallback persistence skipped by business rule projectId={} chapterId={} target={} runId={} code={} reason={}",
                    taskLabel, projectId, chapterId, target, completed.runId(),
                    exception.getResponseCode().code(), exception.getMessage());
            return false;
        } catch (DataAccessException exception) {
            log.error("[{}] fallback persistence failed due to database error projectId={} chapterId={} target={} runId={} reason={}",
                    taskLabel, projectId, chapterId, target, completed.runId(), exception.getMessage(), exception);
            return false;
        } catch (RuntimeException exception) {
            log.error("[{}] fallback persistence failed due to unexpected error projectId={} chapterId={} target={} runId={} reason={}",
                    taskLabel, projectId, chapterId, target, completed.runId(), exception.getMessage(), exception);
            return false;
        }
    }

    private boolean sleepUntilNextPoll(long sleepMillis) {
        if (sleepMillis <= 0L) {
            return true;
        }
        try {
            Thread.sleep(sleepMillis);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
