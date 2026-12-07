package com.manga.agent.changeset;

import com.manga.agent.application.CreativeEventService;
import com.manga.agent.application.CreativeIdentifierGenerator;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.config.CreativeRuntimeProperties;
import com.manga.agent.domain.CreativeActor;
import com.manga.agent.domain.CreativeDispatchOutboxStatus;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeRunTriggerSource;
import com.manga.agent.domain.CreativeStepStateMachine;
import com.manga.agent.domain.CreativeStepStatus;
import com.manga.agent.domain.SystemActor;
import com.manga.agent.event.CreativeEventSources;
import com.manga.agent.execution.ClaimedCreativeStep;
import com.manga.agent.execution.CreativeDispatchSignal;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.generation.GenerationJobService;
import com.manga.agent.generation.GenerationConstants;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.common.exception.BusinessException;
import com.manga.entity.CreativeApproval;
import com.manga.entity.CreativeChangeSet;
import com.manga.entity.CreativeDispatchOutbox;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeApprovalRepository;
import com.manga.repository.CreativeChangeSetRepository;
import com.manga.repository.CreativeDispatchOutboxRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 用 Run 行锁串行化开放审批、批准、拒绝、过期和取消竞争。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChangeSetApprovalService {
    private final CreativeChangeSetRepository proposals;
    private final CreativeApprovalRepository approvals;
    private final CreativeRunRepository runs;
    private final CreativeStepRepository steps;
    private final CreativeDispatchOutboxRepository outbox;
    private final AgentStateSessionService sessions;
    private final CreativeEventService events;
    private final ChangeSetApplicationService application;
    private final ChangeSetCodec codec;
    private final ApprovalProperties properties;
    private final CreativeRuntimeProperties runtimeProperties;
    private final CreativeIdentifierGenerator identifiers;
    private final ApplicationEventPublisher publisher;
    private final GenerationJobService generationJobs;
    private final DirectorProjectTaskService projectTasks;

    /** 工具结果后停止流，也用于进程重启后发现已落库草稿的步骤。 */
    @Transactional(readOnly = true)
    public boolean hasDraft(String stepId) {
        return proposals.findByStep(stepId).filter(value -> value.getStatus() == ChangeSetStatus.DRAFT).isPresent();
    }

    /** 手动生成只有在正确类型的提案已经审批并形成恢复结果后才能结束；普通聊天允许纯文本。 */
    @Transactional(readOnly = true)
    public void requireGenerationResult(ClaimedCreativeStep claim, CreativeOperationType operation) {
        ChangeSetKind required = switch (operation) {
            case GENERATE_SCRIPT_CHAPTER -> ChangeSetKind.SCRIPT;
            case GENERATE_CHAPTER_STORYBOARD -> ChangeSetKind.STORYBOARD;
            case GENERATE_SHOT_IMAGE, GENERATE_ASSET_IMAGE -> ChangeSetKind.IMAGE_GENERATION;
            case GENERATE_SHOT_VIDEO -> ChangeSetKind.VIDEO_GENERATION;
            default -> null;
        };
        if (Objects.isNull(required)) return;
        boolean valid = proposals.findByStep(claim.stepId())
                .filter(proposal -> proposal.getKind() == required && Objects.nonNull(proposal.getResultJson()))
                .filter(proposal -> proposal.getStatus() == ChangeSetStatus.APPLIED
                        || proposal.getStatus() == ChangeSetStatus.REJECTED
                        || proposal.getStatus() == ChangeSetStatus.CONFLICTED
                        || proposal.getStatus() == ChangeSetStatus.EXPIRED).isPresent();
        if (!valid) throw new AgentRuntimeException(CreativeErrorCode.PROPOSAL_REQUIRED, ChangeSetConstants.PROPOSAL_REQUIRED);
    }

    /** 释放执行资源后进入审批；显式预授权的内容提案复用同一应用和审计事务。 */
    @Transactional
    public boolean suspendIfProposed(ClaimedCreativeStep claim) {
        CreativeRun run = runs.lockByRunId(claim.runId());
        CreativeChangeSet proposal = proposals.findByStep(claim.stepId()).orElse(null);
        if (Objects.isNull(proposal) || proposal.getStatus() != ChangeSetStatus.DRAFT) return false;
        if (run.getStatus() != CreativeRunStatus.ACTIVE) return false;
        LocalDateTime now = LocalDateTime.now();
        CreativeStepStateMachine.requireTransition(CreativeStepStatus.RUNNING, CreativeStepStatus.WAITING_APPROVAL);
        if (!steps.pauseOwned(claim.stepId(), claim.ownerInstanceId(), claim.ownerEpoch(), now, SystemActor.CREATIVE_RUNTIME.code())) {
            throw new BusinessException(ChangeSetResponseCode.OWNER_LOST, HttpStatus.CONFLICT);
        }
        ChangeSetStateMachine.requireTransition(proposal.getStatus(), ChangeSetStatus.PENDING);
        proposal.setStatus(ChangeSetStatus.PENDING);
        proposal.setUpdatedBy(SystemActor.CREATIVE_RUNTIME.code());
        proposals.update(proposal);
        CreativeApproval approval = CreativeApproval.builder().changeSetId(proposal.getChangeSetId()).status(ApprovalStatus.PENDING)
                .expiresAt(now.plus(properties.ttl())).createdBy(proposal.getCreatedBy()).updatedBy(proposal.getUpdatedBy()).build();
        approvals.create(approval);
        run.setStatus(CreativeRunStatus.WAITING);
        run.setLeaseUntil(null);
        runs.update(run);
        sessions.retireSession(claim.stateSessionId());
        events.append(run.getRunId(), claim.stepId(), CreativeEventType.CHANGESET_PROPOSED,
                CreativeEventSources.RUNTIME, proposal.getChangeSetId(), new ProposalEvent(proposal.getChangeSetId(), proposal.getKind()));
        boolean fullAccess = Boolean.TRUE.equals(run.getAutoApproveRiskyChanges());
        if (Boolean.TRUE.equals(run.getAutoApplyChanges()) && (fullAccess || isLowRisk(proposal))
                && !requiresExplicitApproval(proposal)) {
            long userId = run.getUserId();
            boolean directMediaTask = run.getTriggerSource() == CreativeRunTriggerSource.MANUAL
                    && run.getOperationType().isMediaGeneration();
            boolean directStoryboardTask = run.getTriggerSource() == CreativeRunTriggerSource.MANUAL
                    && run.getOperationType() == CreativeOperationType.GENERATE_CHAPTER_STORYBOARD
                    && proposal.getKind() == ChangeSetKind.STORYBOARD;
            String comment = directMediaTask
                    ? ChangeSetConstants.DIRECT_MEDIA_GENERATION_COMMENT
                    : directStoryboardTask
                            ? ChangeSetConstants.DIRECT_STORYBOARD_GENERATION_COMMENT
                            : fullAccess ? ChangeSetConstants.FULL_ACCESS_APPROVAL_COMMENT : ChangeSetConstants.AUTO_APPLIED_COMMENT;
            ApprovalResult result = application.apply(proposal, userId, CreativeActor.user(userId), comment);
            ApprovalSource source = directMediaTask
                    ? ApprovalSource.DIRECT_MEDIA
                    : directStoryboardTask ? ApprovalSource.DIRECT_STORYBOARD : ApprovalSource.PREAUTHORIZED;
            finish(proposal, approval, run, result.status(), comment, userId, result.resourceIds(), result.taskRunId(), true, source);
            return true;
        }
        events.append(run.getRunId(), claim.stepId(), CreativeEventType.APPROVAL_REQUIRED,
                CreativeEventSources.RUNTIME, proposal.getChangeSetId(), new ProposalEvent(proposal.getChangeSetId(), proposal.getKind()));
        log.info("Creative Step awaiting approval runId={} stepId={} changeSetId={}", run.getRunId(), claim.stepId(), proposal.getChangeSetId());
        return true;
    }

    /** 新增章节和追加分镜不会覆盖已保存内容，也不会提交外部生成。 */
    private boolean isLowRisk(CreativeChangeSet proposal) {
        return proposal.getKind() == ChangeSetKind.STORYBOARD
                || proposal.getKind() == ChangeSetKind.PROJECT_TASK
                || proposal.getKind() == ChangeSetKind.SCRIPT && Objects.isNull(proposal.getChapterId());
    }

    /** 涉及删除、可见性或产物替换的项目操作始终单独确认。 */
    private boolean requiresExplicitApproval(CreativeChangeSet proposal) {
        return proposal.getKind() == ChangeSetKind.PROJECT_EDIT
                && codec.read(proposal.getPayloadJson(), ProjectEdit.class).requiresExplicitApproval();
    }

    /** 同一决定可幂等重放；批准、领域写入、审批人、结果和恢复 Outbox 在同一事务提交。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApprovalResult decide(String id, long userId, ApprovalDecision decision, String comment) {
        if (Objects.isNull(decision)) throw new BusinessException(ChangeSetResponseCode.INVALID);
        CreativeChangeSet candidate = requireProposal(id, userId);
        CreativeRun run = runs.lockOwned(candidate.getRunId(), userId)
                .orElseThrow(() -> new BusinessException(ChangeSetResponseCode.NOT_FOUND, HttpStatus.NOT_FOUND));
        CreativeChangeSet proposal = requireProposal(id, userId);
        CreativeApproval approval = approvals.find(id)
                .orElseThrow(() -> new BusinessException(ChangeSetResponseCode.STATE_CONFLICT, HttpStatus.CONFLICT));
        if (approval.getStatus() != ApprovalStatus.PENDING) {
            boolean sameDecision = decision == ApprovalDecision.APPROVE
                    ? approval.getStatus() == ApprovalStatus.APPROVED || approval.getStatus() == ApprovalStatus.CONFLICTED
                    : approval.getStatus() == ApprovalStatus.REJECTED;
            if (!sameDecision && approval.getStatus() != ApprovalStatus.EXPIRED && approval.getStatus() != ApprovalStatus.CANCELLED) {
                throw new BusinessException(ChangeSetResponseCode.STATE_CONFLICT, HttpStatus.CONFLICT);
            }
            return codec.read(proposal.getResultJson(), ApprovalResult.class);
        }
        if (run.getStatus().isTerminal() || run.getStatus() == CreativeRunStatus.CANCEL_REQUESTED) {
            return finish(proposal, approval, run, ApprovalStatus.CANCELLED, ChangeSetConstants.CANCELLED_COMMENT, null, List.of(), false);
        }
        requireWaiting(proposal);
        if (!approval.getExpiresAt().isAfter(LocalDateTime.now())) {
            return finish(proposal, approval, run, ApprovalStatus.EXPIRED, ChangeSetConstants.EXPIRED_COMMENT, null, List.of(), true);
        }
        if (decision == ApprovalDecision.REJECT) {
            return finish(proposal, approval, run, ApprovalStatus.REJECTED, comment, userId, List.of(), true);
        }
        ApprovalResult applied = application.apply(proposal, userId, CreativeActor.user(userId), comment);
        return finish(proposal, approval, run, applied.status(), comment, userId, applied.resourceIds(), applied.taskRunId(), true);
    }

    /** 有界扫描的单项补偿；和用户决定共用 Run 锁，不会重复恢复或应用。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void expire(String id) {
        CreativeChangeSet candidate = proposals.find(id).orElse(null);
        if (Objects.isNull(candidate)) return;
        CreativeRun run = runs.lockByRunId(candidate.getRunId());
        CreativeChangeSet proposal = proposals.find(id).orElseThrow();
        CreativeApproval approval = approvals.find(id).orElse(null);
        if (Objects.isNull(approval) || approval.getStatus() != ApprovalStatus.PENDING
                || approval.getExpiresAt().isAfter(LocalDateTime.now())) return;
        boolean resume = run.getStatus() == CreativeRunStatus.WAITING;
        finish(proposal, approval, run, resume ? ApprovalStatus.EXPIRED : ApprovalStatus.CANCELLED,
                resume ? ChangeSetConstants.EXPIRED_COMMENT : ChangeSetConstants.CANCELLED_COMMENT, null, List.of(), resume);
    }

    /** 只恢复仍在等待同一已批准任务的父步骤，允许提交后唤醒和补偿扫描竞态。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public void resumeAfterProjectTask(String changeSetId) {
        var candidate = proposals.find(changeSetId).orElse(null);
        if (candidate == null) {
            return;
        }
        CreativeRun run = runs.lockByRunId(candidate.getRunId());
        if (run == null || run.getStatus() != CreativeRunStatus.WAITING) {
            return;
        }
        CreativeChangeSet proposal = proposals.find(changeSetId).orElseThrow();
        if (proposal.getKind() != ChangeSetKind.PROJECT_TASK || proposal.getStatus() != ChangeSetStatus.APPLIED
                || terminalProjectTask(proposal).isEmpty() || steps.findByStepId(proposal.getStepId())
                .filter(step -> step.getStatus() == CreativeStepStatus.WAITING_CHILDREN).isEmpty()) {
            return;
        }
        resume(run, proposal, SystemActor.CREATIVE_RUNTIME.code(), CreativeStepStatus.WAITING_CHILDREN);
        log.info("Creative approval task settled runId={} stepId={} taskRunId={}",
                run.getRunId(), proposal.getStepId(), proposal.getTaskRunId());
    }

    /** 即使任务被多个审批复用，报告也以项目、用户及章节都一致的终态为准。 */
    private Optional<CreativeRun> terminalProjectTask(CreativeChangeSet proposal) {
        if (proposal.getTaskRunId() == null) {
            return Optional.empty();
        }
        return runs.findOwned(proposal.getTaskRunId(), proposal.getUserId())
                .filter(task -> task.getStatus().isTerminal() && Objects.equals(task.getProjectId(), proposal.getProjectId())
                        && task.getOperationType() == CreativeOperationType.EXTRACT_CHAPTER_ASSETS
                        && task.getTargetType() == CreativeResourceType.CHAPTER
                        && Objects.equals(task.getTargetId(), proposal.getChapterId()));
    }

    /** 将审批结果注入原始输入；恢复不读取当前 Profile 或重新编译 Blueprint。 */
    @Transactional(readOnly = true)
    public String instruction(ClaimedCreativeStep claim, String original) {
        CreativeStep step = steps.findByStepId(claim.stepId()).orElseThrow();
        if (Objects.isNull(step.getApprovalResultJson())) return original;
        CreativeChangeSet proposal = proposals.findByStep(claim.stepId()).orElseThrow();
        String title = null;
        int resourceCount;
        if (proposal.getKind() == ChangeSetKind.SCRIPT) {
            title = codec.read(proposal.getPayloadJson(), ScriptChangeSet.class).title();
            resourceCount = 1;
        } else if (proposal.getKind() == ChangeSetKind.STORYBOARD) {
            resourceCount = codec.read(proposal.getPayloadJson(), StoryboardChangeSet.class).shots().size();
        } else {
            resourceCount = 1;
        }
        ProposalResumeSummary summary = new ProposalResumeSummary(proposal.getChangeSetId(), proposal.getKind(),
                proposal.getChapterId(), title, resourceCount);
        // 正文留在不可变提案中；恢复只解释审批结果，避免把完整长章节再次灌入模型上下文。
        String instruction = ChangeSetConstants.RESUME_TEMPLATE.formatted(original, codec.write(summary), step.getApprovalResultJson());
        if (proposal.getTaskRunId() != null) {
            var task = terminalProjectTask(proposal)
                    .orElseThrow(() -> new BusinessException(ChangeSetResponseCode.STATE_CONFLICT, HttpStatus.CONFLICT));
            return instruction + ChangeSetConstants.PROJECT_TASK_RESUME.formatted(codec.write(projectTasks.describe(task)));
        }
        return Objects.isNull(step.getGenerationResultJson()) ? instruction
                : instruction + GenerationConstants.RESUME.formatted(step.getGenerationResultJson());
    }

    /** 记录终态并创建逻辑恢复命令；在此之前发生的任何异常都会回滚业务写入。 */
    private ApprovalResult finish(CreativeChangeSet proposal, CreativeApproval approval, CreativeRun run,
            ApprovalStatus status, String comment, Long actorId, List<Long> ids, boolean resume) {
        return finish(proposal, approval, run, status, comment, actorId, ids, null, resume);
    }

    private ApprovalResult finish(CreativeChangeSet proposal, CreativeApproval approval, CreativeRun run,
            ApprovalStatus status, String comment, Long actorId, List<Long> ids, String taskRunId, boolean resume) {
        ApprovalSource source = actorId == null ? null : ApprovalSource.MANUAL;
        return finish(proposal, approval, run, status, comment, actorId, ids, taskRunId, resume, source);
    }

    private ApprovalResult finish(CreativeChangeSet proposal, CreativeApproval approval, CreativeRun run,
            ApprovalStatus status, String comment, Long actorId, List<Long> ids, String taskRunId, boolean resume,
            ApprovalSource source) {
        ChangeSetStatus target = switch (status) {
            case APPROVED -> ChangeSetStatus.APPLIED;
            case REJECTED -> ChangeSetStatus.REJECTED;
            case CONFLICTED -> ChangeSetStatus.CONFLICTED;
            case EXPIRED -> ChangeSetStatus.EXPIRED;
            case CANCELLED -> ChangeSetStatus.CANCELLED;
            default -> throw new BusinessException(ChangeSetResponseCode.STATE_CONFLICT, HttpStatus.CONFLICT);
        };
        ChangeSetStateMachine.requireTransition(proposal.getStatus(), target);
        ApprovalStateMachine.requireDecision(approval.getStatus(), status);
        String actor = Objects.isNull(actorId) ? SystemActor.CREATIVE_RUNTIME.code() : CreativeActor.user(actorId);
        ApprovalResult result = new ApprovalResult(proposal.getChangeSetId(), status, comment, ids, taskRunId, source);
        proposal.setStatus(target);
        proposal.setResultJson(codec.write(result));
        proposal.setTaskRunId(taskRunId);
        proposal.setUpdatedBy(actor);
        proposals.update(proposal);
        approval.setStatus(status);
        approval.setComment(comment);
        approval.setDecidedAt(LocalDateTime.now());
        approval.setDecidedBy(actorId);
        approval.setUpdatedBy(actor);
        approvals.update(approval);
        events.append(run.getRunId(), proposal.getStepId(), CreativeEventType.APPROVAL_DECIDED,
                CreativeEventSources.RUNTIME, proposal.getChangeSetId(), result);
        if (status == ApprovalStatus.APPROVED || status == ApprovalStatus.CONFLICTED) {
            events.append(run.getRunId(), proposal.getStepId(), status == ApprovalStatus.APPROVED
                            ? CreativeEventType.CHANGESET_APPLIED : CreativeEventType.CHANGESET_CONFLICTED,
                    CreativeEventSources.RUNTIME, proposal.getChangeSetId(), result);
        }
        if (resume && taskRunId != null) {
            CreativeStepStateMachine.requireTransition(CreativeStepStatus.WAITING_APPROVAL, CreativeStepStatus.WAITING_CHILDREN);
            if (!steps.awaitProjectTask(proposal.getStepId(), actor)) {
                throw new BusinessException(ChangeSetResponseCode.STATE_CONFLICT, HttpStatus.CONFLICT);
            }
        } else if (resume && status == ApprovalStatus.APPROVED && proposal.getKind().waitsForJob()) {
            generationJobs.await(proposal, proposal.getResultJson(), actor);
        } else if (resume) {
            resume(run, proposal, actor, CreativeStepStatus.WAITING_APPROVAL);
        }
        log.info("Creative approval decided runId={} stepId={} changeSetId={} status={} actorId={}",
                run.getRunId(), proposal.getStepId(), proposal.getChangeSetId(), status, actorId);
        return result;
    }

    /** 新 StateSession 隔离旧 Harness 晚到写入，调度重试不重复执行业务应用。 */
    private void resume(CreativeRun run, CreativeChangeSet proposal, String actor, CreativeStepStatus waitingStatus) {
        // 前面的审批事件已推进 sequence/cursor，更新 deadline 前必须重新读取，不能覆盖事件水位。
        run = runs.lockByRunId(run.getRunId());
        CreativeStep waitingStep = steps.findByStepId(proposal.getStepId()).orElseThrow();
        String sessionId = waitingStep.getStepType().usesManualMediaProposal() ? null : identifiers.nextStateSessionId();
        CreativeStepStateMachine.requireTransition(waitingStatus, CreativeStepStatus.READY);
        if (!steps.resumeApproval(proposal.getStepId(), sessionId, proposal.getResultJson(),
                ChangeSetConstants.RESUME_MAX_ATTEMPTS, actor, waitingStatus)) {
            throw new BusinessException(ChangeSetResponseCode.STATE_CONFLICT, HttpStatus.CONFLICT);
        }
        run.setDeadlineAt(LocalDateTime.now().plus(runtimeProperties.executionTimeout(run.getOperationType())));
        run.setUpdatedBy(actor);
        runs.update(run);
        if (Objects.nonNull(sessionId)) sessions.register(run, sessionId);
        CreativeStep step = steps.findByStepId(proposal.getStepId()).orElseThrow();
        outbox.create(CreativeDispatchOutbox.builder().stepId(step.getStepId()).scheduleVersion(step.getScheduleVersion())
                .status(CreativeDispatchOutboxStatus.PENDING).attempts(0).createdBy(actor).updatedBy(actor).build());
        publisher.publishEvent(new CreativeDispatchSignal(step.getStepId(), step.getScheduleVersion()));
    }

    /** 校验提案归属，不通过客户端参数选择审批人。 */
    private CreativeChangeSet requireProposal(String id, long userId) {
        return proposals.find(id).filter(proposal -> proposal.getUserId() == userId)
                .orElseThrow(() -> new BusinessException(ChangeSetResponseCode.NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    /** 仅持久化等待中的 Step 才能批准，不允许抢在资源释放前处理草稿。 */
    private void requireWaiting(CreativeChangeSet proposal) {
        if (proposal.getStatus() != ChangeSetStatus.PENDING || steps.findByStepId(proposal.getStepId())
                .filter(step -> step.getStatus() == CreativeStepStatus.WAITING_APPROVAL).isEmpty()) {
            throw new BusinessException(ChangeSetResponseCode.STATE_CONFLICT, HttpStatus.CONFLICT);
        }
    }

    /** SSE 仅传递提案引用，完整差异通过有权限校验的接口读取。 */
    public record ProposalEvent(
            /** 提案稳定标识。 */ String changeSetId,
            /** 提案业务类型。 */ ChangeSetKind kind
    ) { }

    /** 恢复阶段仅需引用和数量，完整差异仍由提案查询接口提供。 */
    private record ProposalResumeSummary(
            /** 不可变提案标识。 */ String changeSetId,
            /** 提案业务类型。 */ ChangeSetKind kind,
            /** 可选目标章节。 */ Long chapterId,
            /** 可选章节标题。 */ String title,
            /** 计划生成或修改的业务记录数量。 */ int resourceCount
    ) { }
}
