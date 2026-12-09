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
import com.manga.agent.prompt.PromptDraftConstants;
import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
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
import java.time.Duration;
import java.time.Instant;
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
    /** 同步等待提示词草稿完成时为外层主助手保留的截止安全缓冲时长。 */
    private static final Duration DEADLINE_SAFETY_MARGIN = Duration.ofSeconds(2);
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
        boolean allowPropose = task.operationType().getPermission().allows(AgentPermissionPolicy.PROPOSE_CHANGES);
        boolean autoApply = allowPropose && Boolean.TRUE.equals(run.getAutoApplyChanges());
        boolean autoRisky = autoApply && Boolean.TRUE.equals(run.getAutoApproveRiskyChanges());
        boolean childAutoApply = task.operationType().runtimeType().isMediaGeneration()
                ? autoRisky
                : autoApply;
        boolean childAutoRisky = childAutoApply && autoRisky;
        return admit(run.getUserId(), run.getProjectId(), run.getRunId(), task,
                childAutoApply, childAutoRisky);
    }

    /** 恢复首版工具调用时保留已受理子任务的原幂等标识。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PromptDraftService.Result startPromptDraft(PromptDraftRequest.Field field, Long chapterId, Long assetId,
            Long visualId, Long shotId, AgentRuntimeContext context) {
        var run = requireDirector(context);
        String source = "%s:prompt:%s:%s:%s:%s:%s".formatted(run.getRunId(), field, chapterId, assetId, visualId, shotId);
        String requestId = REQUEST_PREFIX + UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8));
        return promptDrafts.start(run.getProjectId(), run.getUserId(),
                new PromptDraftRequest(requestId, field, chapterId, assetId, visualId, shotId, null, null));
    }

    /**
     * 在根助手当前项目中为已有或新建的资产图片项/镜头受理单字段提示词草稿。
     *
     * @param command 主助手传入的结构化起草指令（支持新建设定图直接传 {@code visualKind} 及即时微调说明）
     * @param context 当前主助手运行上下文
     * @return 已受理或幂等重放的任务快照
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PromptDraftService.Result startPromptDraft(DirectorPromptDraftCommand command, AgentRuntimeContext context) {
        var run = requireDirector(context);
        ImageDraft imageDraft = buildImageDraft(command);
        String source = "%s:prompt:%s:%s:%s:%s:%s:%s:%s:%s:%s:%s".formatted(
                run.getRunId(),
                command.field(),
                command.chapterId(),
                command.assetId(),
                command.visualId(),
                command.visualKind(),
                command.referenceVisualIds(),
                command.width(),
                command.height(),
                command.shotId(),
                command.userInstruction());
        String requestId = REQUEST_PREFIX + UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8));
        return promptDrafts.start(run.getProjectId(), run.getUserId(), new PromptDraftRequest(
                requestId,
                command.field(),
                command.chapterId(),
                command.assetId(),
                command.visualId(),
                command.shotId(),
                imageDraft,
                null,
                command.userInstruction()));
    }

    /**
     * 在外层事务提交后有界同步等待提示词草稿完成，使主助手在同一轮工具调用中直接获得英文提示词。
     *
     * @param accepted 已受理的提示词草稿结果
     * @param context 主助手当前运行上下文
     * @return 终态结果或超时前的最新任务快照
     */
    public PromptDraftService.Result awaitPromptDraft(PromptDraftService.Result accepted, AgentRuntimeContext context) {
        if (accepted == null || accepted.status().isTerminal() || context.projectId() == null) {
            return accepted;
        }
        Duration maxWait = computeSyncWaitBudget(context.deadline());
        if (maxWait.isZero() || maxWait.isNegative()) {
            return accepted;
        }
        return promptDrafts.awaitResult(context.projectId(), context.userId(), accepted.runId(), maxWait);
    }

    /** 根据主助手步骤截止时间与工具等待上限计算安全的同步等待预算。 */
    private static Duration computeSyncWaitBudget(Instant stepDeadline) {
        Duration configured = PromptDraftConstants.DIRECTOR_SYNC_WAIT_TIMEOUT;
        if (stepDeadline == null) {
            return configured;
        }
        Duration remaining = Duration.between(Instant.now(), stepDeadline).minus(DEADLINE_SAFETY_MARGIN);
        if (remaining.isZero() || remaining.isNegative()) {
            return Duration.ZERO;
        }
        return remaining.compareTo(configured) < 0 ? remaining : configured;
    }

    /** 当主助手为未保存的新图片项指定 {@code visualKind} 时构造图片草稿参数。 */
    private static ImageDraft buildImageDraft(DirectorPromptDraftCommand command) {
        if (!command.field().isImage() || command.visualKind() == null) {
            return null;
        }
        return new ImageDraft(
                command.visualKind(),
                null,
                null,
                command.referenceVisualIds(),
                command.width(),
                command.height());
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
                .orElseGet(() -> admit(userId, projectId, changeSetId, task, false, false));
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

    private CreativeRunStartResult admit(long userId, long projectId, String source, DirectorProjectTask task,
            boolean autoApplyChanges, boolean autoApproveRiskyChanges) {
        var operation = task.operationType();
        String requestId = REQUEST_PREFIX + UUID.nameUUIDFromBytes((source + ":" + operation.name() + ":" + task.resourceId())
                .getBytes(StandardCharsets.UTF_8));
        String instruction = switch (operation) {
            case GENERATE_SHOT_VIDEO -> codec.write(new VideoGenerationChange(task.resourceId(), task.video().configId(),
                    task.video().prompt(), task.video().seconds(), task.video().aspectRatio(), null, null,
                    task.video().mode(), task.video().firstFrameImage(), task.video().lastFrameImage(),
                    task.video().referenceImages(), task.video().referenceAudios()));
            case EXTRACT_CHAPTER_ASSETS, GENERATE_ASSET_IMAGE -> operation.getLabel();
            default -> StringUtils.hasText(task.instruction()) ? task.instruction().strip() : operation.getLabel();
        };
        return admission.getObject().admit(StartCreativeRunCommand.manual(userId, requestId, projectId, operation.runtimeType(),
                new CreativeResourceReference(operation.getTargetType(), task.resourceId()), operation.getPermission(), instruction,
                autoApplyChanges, autoApproveRiskyChanges));
    }
}
