package com.manga.agent.application;

import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.capability.AgentRuntimeContext;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.execution.CreativeStepGuard;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.execution.AgentStepResult;
import com.manga.common.exception.BusinessException;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/** 将对话决策转成既有项目任务，沿用领域校验、调度与领域审批。 */
@Service
@RequiredArgsConstructor
public class DirectorProjectTaskService {
    /** 助手任务幂等请求前缀。 */
    private static final String REQUEST_PREFIX = "assistant-task-";
    /** 任务结果摘要允许返回的最大字符数。 */
    private static final int MAX_REPORT_CHARS = 4_000;
    private final CreativeRunRepository runs;
    private final CreativeStepRepository steps;
    private final ChangeSetCodec codec;
    private final CreativeRunCancellationService cancellation;
    // Blueprint 编译依赖工具注册，运行受理只在调用工具时解析。
    private final ObjectProvider<RunAdmissionService> admission;

    /** 仅允许持有本轮租约的根助手直接发起专用任务。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreativeRunStartResult start(DirectorProjectTask task, AgentRuntimeContext context) {
        var run = requireDirector(context);
        if (task.operationType().requiresLaunchApproval()) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID);
        }
        boolean autoApproved = Boolean.TRUE.equals(run.getAutoApplyChanges())
                && Boolean.TRUE.equals(run.getAutoApproveRiskyChanges());
        return admit(run.getUserId(), run.getProjectId(), run.getRunId(), run.getRunId(), task, autoApproved, autoApproved);
    }

    /** 审批成功后受理资产任务，同章已有在途任务时返回原任务。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public CreativeRunStartResult startApproved(long userId, long projectId, String changeSetId, String parentRunId, DirectorProjectTask task) {
        if (!task.operationType().requiresLaunchApproval()) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID);
        }
        return runs.findLatestManualForTarget(userId, projectId, task.resourceId(), task.operationType().runtimeType(), null)
                .filter(run -> !run.getStatus().isTerminal())
                .map(run -> new CreativeRunStartResult(run.getRunId(), run.getConversationId(), run.getProjectId(),
                        run.getStatus(), run.getStartedAt(), run.getFinishedAt(), run.getErrorCode(), run.getErrorMessage()))
                .orElseGet(() -> admit(userId, projectId, changeSetId, parentRunId, task, false, false));
    }

    /** 资产读取与写入任务的结果只对同项目、同用户公开。 */
    @Transactional(readOnly = true)
    public TaskStatus ownedTask(String taskRunId, AgentRuntimeContext context) {
        return describe(findTask(taskRunId, context));
    }

    /** 仅取消当前调用者拥有且属于同一项目的专用任务。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TaskStatus cancel(String taskRunId, AgentRuntimeContext context) {
        requireDirector(context);
        findTask(taskRunId, context);
        cancellation.cancel(new CancelCreativeRunCommand(taskRunId, context.userId()));
        return describe(findTask(taskRunId, context));
    }

    private CreativeRun findTask(String taskRunId, AgentRuntimeContext context) {
        return runs.findOwned(taskRunId, context.userId())
                .filter(task -> context.projectId() != null && Objects.equals(context.projectId(), task.getProjectId()))
                .filter(task -> task.getOperationType() != CreativeOperationType.ASSISTANT_CHAT)
                .orElseThrow(() -> new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID));
    }

    private CreativeRun requireDirector(AgentRuntimeContext context) {
        var run = runs.lockByRunId(context.runId());
        var step = steps.findByStepId(context.stepId()).orElse(null);
        CreativeStepGuard.requireRun(run, step, context);
        if (!isDirectorChat(run)) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID);
        }
        return run;
    }

    /** 仅投影可信运行状态、错误和专用工具已保存的结果。 */
    public TaskStatus describe(CreativeRun run) {
        String summary = null;
        if (run.getStatus() == CreativeRunStatus.COMPLETED && run.getOperationType() == CreativeOperationType.EXTRACT_CHAPTER_ASSETS) {
            summary = steps.findByRunId(run.getRunId()).stream().findFirst()
                    .map(CreativeStep::getOutputJson)
                    .map(json -> codec.read(json, AgentStepResult.class).content()).orElse(null);
        }
        if (summary != null && summary.length() > MAX_REPORT_CHARS) {
            summary = summary.substring(0, MAX_REPORT_CHARS) + "…";
        }
        return new TaskStatus(run.getRunId(), run.getOperationType(), run.getStatus(), run.getTargetId(), summary, run.getErrorMessage());
    }

    /** 模型和界面可公开消费的任务结果。 */
    public record TaskStatus(String runId, CreativeOperationType operationType, CreativeRunStatus status,
                             Long resourceId, String resultSummary, String errorMessage) { }

    /** 会话调度只能来源于项目提案权限的根助手。 */
    public static boolean isDirectorChat(CreativeRun run) {
        return run.getOperationType() == CreativeOperationType.ASSISTANT_CHAT && run.getProjectId() != null
                && run.getPermissionPolicy().allows(AgentPermissionPolicy.PROPOSE_CHANGES);
    }

    private CreativeRunStartResult admit(long userId, long projectId, String source, String parentRunId, DirectorProjectTask task,
            boolean autoApplyChanges, boolean autoApproveRiskyChanges) {
        var operation = task.operationType();
        String requestId = REQUEST_PREFIX + UUID.nameUUIDFromBytes((source + ":" + operation.name() + ":" + task.resourceId())
                .getBytes(StandardCharsets.UTF_8));
        return admission.getObject().admitFromAssistant(StartCreativeRunCommand.manual(userId, requestId, projectId, operation.runtimeType(),
                new CreativeResourceReference(operation.getTargetType(), task.resourceId()), operation.getPermission(), operation.getLabel(),
                autoApplyChanges, autoApproveRiskyChanges), parentRunId);
    }
}
