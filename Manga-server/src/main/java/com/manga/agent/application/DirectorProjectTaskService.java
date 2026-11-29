package com.manga.agent.application;

import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.capability.AgentRuntimeContext;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.collaboration.CollaborationGuard;
import com.manga.agent.collaboration.CreativeStepResult;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.execution.AgentStepResult;
import com.manga.agent.generation.VideoGenerationChange;
import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftService;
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
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/** 将对话决策转成既有项目任务，沿用领域校验、调度与领域审批。 */
@Service
@RequiredArgsConstructor
public class DirectorProjectTaskService {
    private static final String REQUEST_PREFIX = "assistant-task-";
    private static final int MAX_REPORT_CHARS = 4_000;
    private final CreativeRunRepository runs;
    private final CreativeStepRepository steps;
    private final ChangeSetCodec codec;
    private final CreativeRunCancellationService cancellation;
    private final PromptDraftService promptDrafts;
    // Blueprint 编译依赖工具注册，运行受理只在调用工具时解析。
    private final ObjectProvider<RunAdmissionService> admission;

    /** 仅允许持有本轮租约的根助手直接发起专用任务。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreativeRunStartResult start(DirectorProjectTask task, AgentRuntimeContext context) {
        var run = requireDirector(context);
        if (task.operationType().requiresLaunchApproval()) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID);
        }
        return admit(run.getUserId(), run.getProjectId(), run.getRunId(), task);
    }

    /** 在根助手当前项目中为已保存素材创建只读草稿。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PromptDraftService.Result startPromptDraft(PromptDraftRequest.Field field, Long chapterId, Long assetId,
            Long visualId, Long shotId, AgentRuntimeContext context) {
        var run = requireDirector(context);
        String source = "%s:prompt:%s:%s:%s:%s:%s".formatted(run.getRunId(), field, chapterId, assetId, visualId, shotId);
        String requestId = REQUEST_PREFIX + UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8));
        return promptDrafts.start(run.getProjectId(), run.getUserId(),
                new PromptDraftRequest(requestId, field, chapterId, assetId, visualId, shotId, null, null));
    }

    /** 审批成功后受理资产任务，同章已有在途任务时返回原任务。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public CreativeRunStartResult startApproved(long userId, long projectId, String changeSetId, DirectorProjectTask task) {
        if (!task.operationType().requiresLaunchApproval()) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID);
        }
        return runs.findLatestManualForTarget(userId, projectId, task.resourceId(), task.operationType().runtimeType(), null)
                .filter(run -> !run.getStatus().isTerminal())
                .map(run -> new CreativeRunStartResult(run.getRunId(), run.getConversationId(), run.getProjectId(),
                        run.getStatus(), run.getStartedAt(), run.getFinishedAt(), run.getErrorCode(), run.getErrorMessage()))
                .orElseGet(() -> admit(userId, projectId, changeSetId, task));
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
        CollaborationGuard.requireRun(run, step, context);
        if (!isDirectorChat(run, step.getParentStepId())) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID);
        }
        return run;
    }

    /** 仅投影可信运行状态、错误和专用工具已保存的结果。 */
    public TaskStatus describe(CreativeRun run) {
        String summary = null;
        if (run.getStatus() == CreativeRunStatus.COMPLETED && (run.getOperationType() == CreativeOperationType.EXTRACT_CHAPTER_ASSETS
                || run.getOperationType() == CreativeOperationType.PARSE_SCRIPT
                || run.getOperationType() == CreativeOperationType.GENERATE_PROMPT_DRAFT)) {
            summary = steps.findByRunId(run.getRunId()).stream().filter(step -> step.getParentStepId() == null).findFirst()
                    .map(step -> completedSummary(run.getOperationType(), step)).orElse(null);
        }
        if (summary != null && summary.length() > MAX_REPORT_CHARS) {
            summary = summary.substring(0, MAX_REPORT_CHARS) + "…";
        }
        return new TaskStatus(run.getRunId(), run.getOperationType(), run.getStatus(), run.getTargetId(), summary, run.getErrorMessage());
    }

    private String completedSummary(CreativeOperationType operation, CreativeStep step) {
        if (operation == CreativeOperationType.EXTRACT_CHAPTER_ASSETS) {
            return step.getResultJson() == null ? null : codec.read(step.getResultJson(), CreativeStepResult.class).content();
        }
        return step.getOutputJson() == null ? null : codec.read(step.getOutputJson(), AgentStepResult.class).content();
    }

    /** 模型和界面可公开消费的任务结果。 */
    public record TaskStatus(String runId, CreativeOperationType operationType, CreativeRunStatus status,
                             Long resourceId, String resultSummary, String errorMessage) { }

    /** 会话调度只能来源于项目提案权限的根助手。 */
    public static boolean isDirectorChat(CreativeRun run, String parentStepId) {
        return run.getOperationType() == CreativeOperationType.ASSISTANT_CHAT && run.getProjectId() != null
                && parentStepId == null && run.getPermissionPolicy().allows(AgentPermissionPolicy.PROPOSE_CHANGES);
    }

    private CreativeRunStartResult admit(long userId, long projectId, String source, DirectorProjectTask task) {
        var operation = task.operationType();
        String requestId = REQUEST_PREFIX + UUID.nameUUIDFromBytes((source + ":" + operation.name() + ":" + task.resourceId())
                .getBytes(StandardCharsets.UTF_8));
        String instruction = switch (operation) {
            case GENERATE_SHOT_VIDEO -> codec.write(new VideoGenerationChange(task.resourceId(), task.video().configId(),
                    task.video().prompt(), task.video().seconds(), task.video().aspectRatio(), null, null));
            case EXTRACT_CHAPTER_ASSETS, GENERATE_ASSET_IMAGE -> operation.getLabel();
            default -> StringUtils.hasText(task.instruction()) ? task.instruction().strip() : operation.getLabel();
        };
        return admission.getObject().admit(StartCreativeRunCommand.manual(userId, requestId, projectId, operation.runtimeType(),
                new CreativeResourceReference(operation.getTargetType(), task.resourceId()), operation.getPermission(), instruction));
    }
}
