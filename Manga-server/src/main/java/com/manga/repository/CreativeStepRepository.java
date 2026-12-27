package com.manga.repository;

import com.manga.agent.domain.CreativeStepStatus;
import com.manga.entity.CreativeStep;
import com.manga.mapper.CreativeStepMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 封装 Creative Step 的持久化与围栏更新。
 */
@Repository
@RequiredArgsConstructor
public class CreativeStepRepository {

    private final CreativeStepMapper mapper;
    /** 图片审批结果和作业等待在同一事务落库。 */
    public boolean awaitJob(String stepId, String result, String actor) {
        return mapper.awaitJob(stepId, result, actor) == 1;
    }
    /** 有界恢复，旧 generation 的写入仍受状态会话围栏约束。 */
    public boolean resumeJob(String stepId, String sessionId, String result, int maxAttempts, String actor) {
        return mapper.resumeJob(stepId, sessionId, result, maxAttempts, actor) == 1;
    }
    /** 在 Run 锁内暂停，围栏拒绝已经过期或被取消的执行器。 */
    public boolean pauseOwned(String stepId, String owner, long epoch, LocalDateTime now, String actor) {
        return mapper.pauseOwned(stepId, owner, epoch, now, actor) == 1;
    }

    /** 原子恢复等待步骤，保留原 Blueprint 快照。 */
    public boolean resumeApproval(String stepId, String sessionId, String result, int maxAttempts, String actor,
            CreativeStepStatus waitingStatus) {
        return mapper.resumeApproval(stepId, sessionId, result, maxAttempts, actor, waitingStatus) == 1;
    }

    /** 审批完成后释放执行器，等独立项目任务结束再恢复。 */
    public boolean awaitProjectTask(String stepId, String actor) {
        return mapper.awaitProjectTask(stepId, actor) == 1;
    }

    /** 调用方已持有 Run 锁，只写首次确定的执行规格，避免覆盖续租字段。 */
    public void freezeBlueprint(String stepId, String snapshot, String fingerprint, String sessionId, String actor) {
        mapper.freezeBlueprint(stepId, snapshot, fingerprint, sessionId, actor);
    }

    /** 创建 Step 并回填数据库主键。 */
    public CreativeStep create(CreativeStep step) {
        mapper.insert(step);
        return step;
    }

    /** 按稳定标识查询 Step。 */
    public Optional<CreativeStep> findByStepId(String stepId) {
        return Optional.ofNullable(mapper.findByStepId(stepId));
    }

    /** 查询 Run 下全部 Step。 */
    public List<CreativeStep> findByRunId(String runId) {
        return mapper.findByRunId(runId);
    }

    /** 查询需要补投递的 READY Step。 */
    public List<CreativeStep> findReady(int limit) {
        return mapper.findReady(limit);
    }

    /** 查询租约已过期的 Step。 */
    public List<CreativeStep> findExpired(LocalDateTime now, int limit) {
        return mapper.findExpired(now, limit);
    }

    /** 原子领取 READY Step。 */
    public boolean claimReady(String stepId, long scheduleVersion, String owner, LocalDateTime leaseUntil,
            String actor) {
        return mapper.claimReady(stepId, scheduleVersion, owner, leaseUntil, actor) == 1;
    }

    /** 使用围栏条件续租运行中的 Step。 */
    /** 在原子领取事务内设置提交后的初始租约。 */
    public void initializeClaimLease(String stepId, String owner, long epoch, LocalDateTime leaseUntil, String actor) {
        mapper.initializeClaimLease(stepId, owner, epoch, leaseUntil, actor);
    }

    public boolean renewLease(String stepId, String owner, long epoch, LocalDateTime now,
            LocalDateTime leaseUntil, String actor) {
        return mapper.renewLease(stepId, owner, epoch, now, leaseUntil, actor) == 1;
    }

    /** 使用围栏条件完成 Step。 */
    public boolean completeOwned(String stepId, String owner, long epoch, String output,
            LocalDateTime finishedAt, String actor) {
        return mapper.completeOwned(stepId, owner, epoch, output, finishedAt, actor) == 1;
    }

    /** 使用围栏条件失败 Step。 */
    public boolean failOwned(String stepId, String owner, long epoch, String errorCode, String errorMessage,
            LocalDateTime finishedAt, String actor) {
        return mapper.failOwned(stepId, owner, epoch, errorCode, errorMessage, finishedAt, actor) == 1;
    }

    /** 使用围栏条件确认取消 Step。 */
    public boolean cancelOwned(String stepId, String owner, long epoch, LocalDateTime finishedAt, String actor) {
        return mapper.cancelOwned(stepId, owner, epoch, finishedAt, actor) == 1;
    }

    /** 取消尚未被执行器领取的 Step。 */
    public int cancelWaitingByRunId(String runId, LocalDateTime finishedAt, String actor) {
        return mapper.cancelWaitingByRunId(runId, finishedAt, actor);
    }

    /** 向运行中 Step 发出取消请求。 */
    public int requestCancelRunningByRunId(String runId, String actor) {
        return mapper.requestCancelRunningByRunId(runId, actor);
    }

    /** 恢复租约过期的 Step。 */
    public boolean recoverExpired(CreativeStep step, LocalDateTime now, String actor) {
        return mapper.recoverExpired(step.getStepId(), step.getOwnerEpoch(), now, actor) == 1;
    }

    /** 有模型调用记录且缺少可恢复检查点时，原子终止步骤恢复。 */
    public boolean failExpiredAfterModel(CreativeStep step, LocalDateTime now, String errorCode, String message, String actor) {
        return mapper.failExpiredAfterModel(step.getStepId(), step.getOwnerEpoch(), now, errorCode, message, actor) == 1;
    }

    /** 将重试耗尽且租约过期的 Step 置为失败终态。 */
    public boolean failExpiredExhausted(CreativeStep step, LocalDateTime now, String errorCode,
            String errorMessage, String actor) {
        return mapper.failExpiredExhausted(step.getStepId(), step.getOwnerEpoch(), now,
                errorCode, errorMessage, actor) == 1;
    }

    /** 收敛租约过期的取消请求。 */
    public boolean cancelExpired(CreativeStep step, LocalDateTime now, String actor) {
        return mapper.cancelExpired(step.getStepId(), step.getOwnerEpoch(), now, actor) == 1;
    }

    /** 统计尚未终止的 Step。 */
    public int countNonTerminal(String runId) {
        return mapper.countNonTerminal(runId);
    }

    /** 统计失败 Step。 */
    public int countFailed(String runId) {
        return mapper.countFailed(runId);
    }

    /** 统计取消 Step。 */
    public int countCancelled(String runId) {
        return mapper.countCancelled(runId);
    }

    public boolean saveResult(String stepId, String owner, long epoch, String result, String actor) {
        return mapper.saveResult(stepId, owner, epoch, result, actor) == 1;
    }

    public void replaceSession(String stepId, String sessionId, String actor) {
        mapper.replaceSession(stepId, sessionId, actor);
    }
}
