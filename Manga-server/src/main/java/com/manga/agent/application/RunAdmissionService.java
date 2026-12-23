package com.manga.agent.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.collaboration.CreativeRunBudgetService;
import com.manga.agent.blueprint.AgentBlueprintCompileRequest;
import com.manga.agent.blueprint.AgentBlueprintCompiler;
import com.manga.agent.blueprint.CompiledAgentBlueprint;
import com.manga.agent.config.CreativeRuntimeProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeActor;
import com.manga.agent.domain.CreativeConversationStatus;
import com.manga.agent.domain.CreativeDispatchOutboxStatus;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunRequestFingerprintMaterial;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeRunTriggerSource;
import com.manga.agent.domain.CreativeRuntimeMessages;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.CreativeStepStatus;
import com.manga.agent.domain.CreativeStepType;
import com.manga.agent.domain.CreativeWorkflowType;
import com.manga.agent.event.CreativeEventSources;
import com.manga.agent.event.RunAcceptedEventPayload;
import com.manga.agent.event.StepCompletedEventPayload;
import com.manga.agent.event.StepCreatedEventPayload;
import com.manga.agent.execution.CreativeStepDispatcher;
import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.ShotImageGenerationInput;
import com.manga.agent.profile.AgentOperationBinding;
import com.manga.agent.profile.AgentProfileResponseCode;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.common.enums.CommonResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.entity.CreativeConversation;
import com.manga.entity.CreativeDispatchOutbox;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeConversationRepository;
import com.manga.repository.CreativeDispatchOutboxRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectScriptRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectRevisionService;
import com.manga.service.ProjectAssetService;
import com.manga.service.ProjectService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 在一个事务内完成 Run 受理、根 Step 创建、事件日志和调度 Outbox 落库。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RunAdmissionService {

    /** 从用户指令生成会话标题时允许保留的最大字符数。 */
    private static final int CONVERSATION_TITLE_MAX_LENGTH = 80;
    /** 根 Step 因租约过期而重新领取时允许的最大累计执行次数。 */
    private static final int ROOT_STEP_MAX_ATTEMPTS = 3;

    private final CreativeConversationRepository conversationRepository;
    private final CreativeRunRepository runRepository;
    private final CreativeStepRepository stepRepository;
    private final CreativeDispatchOutboxRepository dispatchOutboxRepository;
    private final CreativeEventService eventService;
    private final ProjectService projectService;
    private final CreativeRuntimeProperties properties;
    private final CreativeIdentifierGenerator identifierGenerator;
    private final CreativeStepDispatcher stepDispatcher;
    private final AgentBlueprintCompiler blueprintCompiler;
    private final ProjectScriptRepository scriptRepository;
    private final ObjectMapper objectMapper;
    private final CreativeConversationMemory conversationMemory;
    private final AgentStateSessionService stateSessions;
    private final ProjectRevisionService revisions;
    private final StoryboardShotRepository shots;
    private final CreativeRunBudgetService budgets;
    private final ProjectAssetService assets;

    /**
     * 幂等受理会话或手动创作请求。新请求会原子创建 Run、READY 根 Step 和 Dispatch Outbox，
     * 仅在事务提交成功后向本实例执行器发送低延迟调度信号。READ_COMMITTED 保证等待会话锁后，
     * 上下文读取能够看到刚结束的上一轮消息，避免 MySQL 可重复读的旧快照遗漏最近回答。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreativeRunStartResult admit(StartCreativeRunCommand command) {
        return admitInternal(command, null);
    }

    /** 已受理请求只校验原请求指纹并返回回执，不重新解析可能已禁用或编辑的配置。 */
    @Transactional(readOnly = true)
    public Optional<CreativeRunStartResult> replayIfAdmitted(StartCreativeRunCommand command) {
        return runRepository.findByRequestId(command.userId(), command.requestId()).map(existing -> {
            requireSameRequest(existing, command, requestFingerprint(command));
            return toResult(existing);
        });
    }

    /** 管理员测试只接收服务端预编译的只读沙箱规格，沿用受理、幂等和恢复链路。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreativeRunStartResult admitSandbox(StartCreativeRunCommand command, CompiledAgentBlueprint blueprint) {
        if (Objects.isNull(command.agentSelection()) || !command.agentSelection().sandbox()
                || Objects.isNull(blueprint.blueprint().executionPolicy()) || !blueprint.blueprint().executionPolicy().sandbox()
                || command.operationType() != CreativeOperationType.ASSISTANT_CHAT
                || command.permissionPolicy() != AgentPermissionPolicy.READ_ONLY) {
            throw new BusinessException(AgentProfileResponseCode.INVALID);
        }
        return admitInternal(command, blueprint);
    }

    /**
     * 为直接命中表内持久化译文的提示词请求登记已完结的只读运行记录：
     * 不创建 Outbox、不派发线程池、不调用模型，同时保持 {@code requestId} 幂等与 {@code GET /{runId}} 查询语义完全一致。
     *
     * @param command 提示词草稿受理命令
     * @param outputJson 序列化后的 {@code AgentStepResult} 输出内容
     * @return 已持久化且处于 {@link CreativeRunStatus#COMPLETED} 状态的运行回执
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreativeRunStartResult admitCompletedPromptDraft(StartCreativeRunCommand command, String outputJson) {
        if (command.operationType() != CreativeOperationType.GENERATE_PROMPT_DRAFT
                || command.permissionPolicy() != AgentPermissionPolicy.READ_ONLY
                || Objects.isNull(command.projectId())
                || !StringUtils.hasText(outputJson)) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
        }
        String requestFingerprint = requestFingerprint(command);
        CreativeRun existing = runRepository.findByRequestId(command.userId(), command.requestId()).orElse(null);
        if (Objects.nonNull(existing)) {
            requireSameRequest(existing, command, requestFingerprint);
            return toResult(existing);
        }
        projectService.requireAccessibleProject(command.projectId(), command.userId());
        LocalDateTime now = LocalDateTime.now();
        CreativeRun run = createRun(command, null, command.projectId(), requestFingerprint);
        run.setStatus(CreativeRunStatus.COMPLETED);
        run.setStartedAt(now);
        run.setFinishedAt(now);
        try {
            runRepository.create(run);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(CreativeRuntimeResponseCode.ACTIVE_RUN_CONFLICT, HttpStatus.CONFLICT);
        }
        String actor = CreativeActor.user(command.userId());
        CreativeStep rootStep = CreativeStep.builder()
                .stepId(identifierGenerator.nextStepId())
                .runId(run.getRunId())
                .stepType(CreativeStepType.AGENT_INVOCATION)
                .status(CreativeStepStatus.COMPLETED)
                .delegationDepth(0)
                .delegationRound(0)
                .reservedEpoch(-1L)
                .scheduleVersion(1L)
                .ownerEpoch(0L)
                .attemptNo(0)
                .maxAttempts(ROOT_STEP_MAX_ATTEMPTS)
                .inputJson(write(new CreativeStepInput(command.instruction(), command.operationType(), command.target())))
                .outputJson(outputJson)
                .startedAt(now)
                .finishedAt(now)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        stepRepository.create(rootStep);
        // 本事务已插入并持有 Run 行锁，终态和事件序号随缓存结果一起提交。
        eventService.appendLocked(run, null, CreativeEventType.RUN_ACCEPTED, CreativeEventSources.RUNTIME, null,
                new RunAcceptedEventPayload(command.requestId(), command.triggerSource(), command.operationType(), null));
        eventService.appendLocked(run, rootStep.getStepId(), CreativeEventType.STEP_CREATED,
                CreativeEventSources.RUNTIME, null,
                new StepCreatedEventPayload(rootStep.getStepId(), rootStep.getStepType(), rootStep.getScheduleVersion()));
        eventService.appendLocked(run, rootStep.getStepId(), CreativeEventType.STEP_COMPLETED,
                CreativeEventSources.RUNTIME, null, new StepCompletedEventPayload(rootStep.getStepId(), rootStep.getOwnerEpoch()));
        eventService.appendLocked(run, null, CreativeEventType.RUN_COMPLETED, CreativeEventSources.RUNTIME, null, null);
        log.info("Cached prompt translation completed without model call runId={} stepId={} userId={} projectId={}",
                run.getRunId(), rootStep.getStepId(), command.userId(), command.projectId());
        return toResult(run);
    }

    /** 两类入口共享一份事务实现，沙箱没有额外后台执行管道。 */
    private CreativeRunStartResult admitInternal(StartCreativeRunCommand command, CompiledAgentBlueprint sandbox) {
        String requestFingerprint = requestFingerprint(command);
        CreativeRun existing = runRepository.findByRequestId(command.userId(), command.requestId()).orElse(null);
        if (Objects.nonNull(existing)) {
            requireSameRequest(existing, command, requestFingerprint);
            return toResult(existing);
        }
        if (Objects.nonNull(command.projectId())) {
            projectService.requireAccessibleProject(command.projectId(), command.userId());
        }
        CreativeConversation conversation = resolveConversation(command);
        Long projectId = resolveProjectId(command, conversation);
        if (Objects.nonNull(projectId) && !projectId.equals(command.projectId())) {
            projectService.requireAccessibleProject(projectId, command.userId());
        }
        ShotImageGenerationInput shotImage = command.shotImage();
        boolean directShotMedia = command.operationType() == CreativeOperationType.GENERATE_SHOT_VIDEO || shotImage != null;
        if (directShotMedia && (command.target().resourceType() != CreativeResourceType.STORYBOARD_SHOT
                || !command.permissionPolicy().allows(AgentPermissionPolicy.PROPOSE_CHANGES)
                || shots.findByProjectAndId(projectId, command.target().resourceId()).isEmpty())) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
        }
        if (command.operationType() == CreativeOperationType.GENERATE_ASSET_IMAGE) {
            if (command.target().resourceType() != CreativeResourceType.ASSET_VISUAL
                    || !command.permissionPolicy().allows(AgentPermissionPolicy.PROPOSE_CHANGES)) {
                throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
            }
            assets.admitGeneration(projectId, command.target().resourceId(), command.userId(),
                    ProjectAssetService.resolveAssetPromptLanguage(command.instruction()));
        }
        if (command.operationType() == CreativeOperationType.AUTO_DIRECT_CHAPTER) {
            if (command.target().resourceType() != CreativeResourceType.CHAPTER
                    || !command.permissionPolicy().allows(AgentPermissionPolicy.PROPOSE_CHANGES)) {
                throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
            }
            revisions.lock(projectId, command.userId());
            revisions.chapter(projectId, command.target().resourceId());
            var latest = runRepository.findLatestManualForTarget(command.userId(), projectId,
                    command.target().resourceId(), command.operationType(), null);
            if (latest.filter(run -> !run.getStatus().isTerminal()).isPresent()) {
                throw new BusinessException(CreativeRuntimeResponseCode.ACTIVE_RUN_CONFLICT, HttpStatus.CONFLICT);
            }
        }
        AgentStepConfiguration agentStep = null;
        if (sandbox != null) {
            agentStep = new AgentStepConfiguration(sandbox, identifierGenerator.nextStateSessionId());
        } else if (shotImage == null) {
            agentStep = resolveAgentStep(command, projectId);
        }
        CreativeRun run = createRun(command, conversation, projectId, requestFingerprint);
        String executionInstruction = shotImage == null ? conversationMemory.compose(conversation, command.instruction())
                : write(new ImageGenerationChange(command.target().resourceId(), shotImage.provider(), shotImage.configId(),
                        shotImage.model(), shotImage.prompt(), shotImage.width(), shotImage.height(), null));
        try {
            runRepository.create(run);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(CreativeRuntimeResponseCode.ACTIVE_RUN_CONFLICT, HttpStatus.CONFLICT);
        }
        budgets.initialize(run.getRunId());
        if (Objects.nonNull(agentStep)) budgets.constrain(run.getRunId(), agentStep.blueprint().blueprint());
        CreativeStep rootStep = createRootStep(command, run, agentStep, executionInstruction);
        stepRepository.create(rootStep);
        if (Objects.nonNull(agentStep)) {
            stateSessions.register(run, agentStep.stateSessionId());
        }
        dispatchOutboxRepository.create(CreativeDispatchOutbox.builder()
                .stepId(rootStep.getStepId())
                .scheduleVersion(rootStep.getScheduleVersion())
                .status(CreativeDispatchOutboxStatus.PENDING)
                .attempts(0)
                .createdBy(rootStep.getCreatedBy())
                .updatedBy(rootStep.getUpdatedBy())
                .build());
        String journalInstruction = command.operationType().isFieldDraft()
                ? null : command.instruction();
        eventService.append(run.getRunId(), CreativeEventType.RUN_ACCEPTED,
                new RunAcceptedEventPayload(command.requestId(), command.triggerSource(), command.operationType(), journalInstruction));
        eventService.append(run.getRunId(), rootStep.getStepId(), CreativeEventType.STEP_CREATED,
                CreativeEventSources.RUNTIME, null,
                new StepCreatedEventPayload(rootStep.getStepId(), rootStep.getStepType(),
                        rootStep.getScheduleVersion()));
        dispatchAfterCommit(rootStep, command.operationType());
        log.info("Creative Run admitted runId={} rootStepId={} userId={} projectId={} triggerSource={} operationType={}",
                run.getRunId(), rootStep.getStepId(), command.userId(), projectId,
                command.triggerSource(), command.operationType());
        return toResult(run);
    }

    /** 创建初始 READY 根 Step，并将类型化输入序列化为 JSON。 */
    private CreativeStep createRootStep(
            StartCreativeRunCommand command,
            CreativeRun run,
            AgentStepConfiguration agentStep,
            String executionInstruction) {
        String actor = CreativeActor.user(command.userId());
        return CreativeStep.builder()
                .stepId(identifierGenerator.nextStepId())
                .runId(run.getRunId())
                .stepType(Objects.isNull(agentStep) ? switch (command.operationType()) {
                    case EXTRACT_CHAPTER_ASSETS -> CreativeStepType.AGENT_INVOCATION;
                    case GENERATE_SHOT_VIDEO -> CreativeStepType.VIDEO_PROPOSAL;
                    case GENERATE_ASSET_IMAGE -> CreativeStepType.ASSET_IMAGE_PROPOSAL;
                    case GENERATE_SHOT_IMAGE -> CreativeStepType.SHOT_IMAGE_PROPOSAL;
                    case AUTO_DIRECT_CHAPTER -> CreativeStepType.AUTO_DIRECT_CHAPTER;
                    default -> CreativeStepType.ROOT_WORKFLOW;
                } : CreativeStepType.AGENT_INVOCATION)
                .status(CreativeStepStatus.READY)
                .delegationDepth(0).delegationRound(0).reservedEpoch(-1L)
                .scheduleVersion(1L)
                .ownerEpoch(0L)
                .attemptNo(0)
                .maxAttempts(ROOT_STEP_MAX_ATTEMPTS)
                .inputJson(write(new CreativeStepInput(executionInstruction, command.operationType(), command.target())))
                .baseProjectRevision(Objects.nonNull(run.getProjectId())
                        && command.permissionPolicy().allows(AgentPermissionPolicy.PROPOSE_CHANGES)
                        ? revisions.lock(run.getProjectId(), run.getUserId()).getRevision() : null)
                .blueprintSnapshotJson(Objects.isNull(agentStep) ? null : agentStep.blueprint().snapshotJson())
                .blueprintFingerprint(Objects.isNull(agentStep)
                        ? null
                        : agentStep.blueprint().blueprint().fingerprint())
                .stateSessionId(Objects.isNull(agentStep) ? null : agentStep.stateSessionId())
                .createdBy(actor)
                .updatedBy(actor)
                .build();
    }

    /**
     * 为真实 Agent 操作校验目标资源并冻结执行 Blueprint；非 Agent 操作继续使用阶段一执行器。
     */
    private AgentStepConfiguration resolveAgentStep(StartCreativeRunCommand command, Long projectId) {
        AgentOperationBinding binding = AgentOperationBinding.find(command.operationType()).orElse(null);
        if (Objects.isNull(binding)) {
            return null;
        }
        if ((command.operationType() == CreativeOperationType.GENERATE_CHAPTER_STORYBOARD
                || command.operationType() == CreativeOperationType.GENERATE_SCRIPT_CHAPTER
                || command.operationType() == CreativeOperationType.GENERATE_SHOT_IMAGE)
                && !command.permissionPolicy().allows(AgentPermissionPolicy.PROPOSE_CHANGES)) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
        }
        if (Objects.nonNull(binding.targetType())
                && (Objects.isNull(command.target()) || command.target().resourceType() != binding.targetType())) {
            throw new BusinessException(
                    CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID,
                    CreativeRuntimeMessages.AGENT_OPERATION_TARGET_TYPE_INVALID_TEMPLATE
                            .formatted(command.operationType(), binding.targetType()),
                    HttpStatus.BAD_REQUEST);
        }
        boolean validTarget = Objects.isNull(binding.targetType());
        if (Objects.nonNull(projectId) && Objects.nonNull(command.target())) {
            if (binding.targetType() == CreativeResourceType.SCRIPT) {
                validTarget = scriptRepository.findByProjectId(projectId)
                        .filter(script -> Objects.equals(script.getId(), command.target().resourceId())).isPresent();
            } else if (binding.targetType() == CreativeResourceType.CHAPTER) {
                revisions.lock(projectId, command.userId());
                revisions.chapter(projectId, command.target().resourceId());
                validTarget = true;
            } else if (binding.targetType() == CreativeResourceType.PROJECT) {
                validTarget = Objects.equals(projectId, command.target().resourceId());
            } else if (binding.targetType() == CreativeResourceType.STORYBOARD_SHOT) {
                validTarget = shots.findByProjectAndId(projectId, command.target().resourceId()).isPresent();
            }
        }
        if (!validTarget) {
            throw new BusinessException(
                    CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID,
                    CreativeRuntimeMessages.AGENT_OPERATION_SCRIPT_TARGET_INVALID,
                    HttpStatus.BAD_REQUEST);
        }
        if (Objects.nonNull(command.agentSelection()) && (command.operationType() != CreativeOperationType.ASSISTANT_CHAT
                || command.agentSelection().sandbox() || Objects.nonNull(command.agentSelection().version()))) {
            throw new BusinessException(AgentProfileResponseCode.INVALID);
        }
        if (command.operationType().isFieldDraft()
                && command.permissionPolicy() != AgentPermissionPolicy.READ_ONLY) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
        }
        if (command.operationType() == CreativeOperationType.EXTRACT_CHAPTER_ASSETS) {
            if (command.permissionPolicy() != AgentPermissionPolicy.AUTOMATION) {
                throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
            }
            var latest = runRepository.findLatestManualForTarget(command.userId(), projectId,
                    command.target().resourceId(), command.operationType(), null);
            if (latest.filter(run -> !run.getStatus().isTerminal()).isPresent()) {
                throw new BusinessException(CreativeRuntimeResponseCode.ACTIVE_RUN_CONFLICT, HttpStatus.CONFLICT);
            }
            // 章节与任务一起提交。模型未配置时由执行器记录失败，原文仍可使用。
            return null;
        }
        CompiledAgentBlueprint compiled = blueprintCompiler.compile(new AgentBlueprintCompileRequest(
                command.userId(),
                binding.profileKey(),
                command.permissionPolicy(),
                Objects.isNull(command.agentSelection()) ? null : command.agentSelection().modelConfigId(),
                Map.of(), Objects.isNull(command.agentSelection()) ? null : command.agentSelection().profileId()
        ));
        return new AgentStepConfiguration(compiled, identifierGenerator.nextStateSessionId());
    }

    /** 注册事务提交回调，避免执行器读取到尚未提交的 Step，并按操作类型路由至隔离线程池。 */
    private void dispatchAfterCommit(CreativeStep step, CreativeOperationType operationType) {
        Runnable dispatch = () -> {
            try { stepDispatcher.dispatchAsync(step.getStepId(), step.getScheduleVersion(), operationType); }
            catch (RuntimeException failure) {
                // 受理事实已经提交；线程池饱和不能把已创建的 Run 变成 HTTP 失败。
                log.warn("Creative root dispatch deferred to outbox runId={} stepId={}", step.getRunId(), step.getStepId(), failure);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch.run();
                }
            });
            return;
        }
        dispatch.run();
    }

    /** 复用已有会话，或为新的会话触发请求创建会话。 */
    private CreativeConversation resolveConversation(StartCreativeRunCommand command) {
        if (command.triggerSource() != CreativeRunTriggerSource.CONVERSATION) {
            return null;
        }
        if (StringUtils.hasText(command.conversationId())) {
            CreativeConversation conversation = conversationRepository
                    .lockOwned(command.conversationId(), command.userId())
                    .orElseThrow(() -> new BusinessException(CommonResponseCode.FORBIDDEN, HttpStatus.FORBIDDEN));
            bindProjectIfNecessary(conversation, command.projectId(), command.userId());
            return conversation;
        }
        String actor = CreativeActor.user(command.userId());
        return conversationRepository.create(CreativeConversation.builder()
                .conversationId(identifierGenerator.nextConversationId())
                .userId(command.userId())
                .projectId(command.projectId())
                .title(title(command.instruction()))
                .status(CreativeConversationStatus.ACTIVE)
                .stateGeneration(1L)
                .summarizedThroughMessageId(0L)
                .createdBy(actor)
                .updatedBy(actor)
                .build());
    }

    /** 首次显式绑定项目时更新会话，拒绝把已有会话切换到其他项目。 */
    private void bindProjectIfNecessary(CreativeConversation conversation, Long requestedProjectId, long userId) {
        if (Objects.isNull(requestedProjectId)) {
            return;
        }
        if (Objects.nonNull(conversation.getProjectId()) && !requestedProjectId.equals(conversation.getProjectId())) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR,
                    CreativeRuntimeMessages.CONVERSATION_PROJECT_CONFLICT, HttpStatus.BAD_REQUEST);
        }
        if (Objects.isNull(conversation.getProjectId())) {
            conversation.setProjectId(requestedProjectId);
            conversation.setUpdatedBy(CreativeActor.user(userId));
            conversationRepository.update(conversation);
        }
    }

    /** 解析本次 Run 最终绑定的项目主键。 */
    private Long resolveProjectId(StartCreativeRunCommand command, CreativeConversation conversation) {
        return Objects.nonNull(command.projectId()) ? command.projectId()
                : Objects.isNull(conversation) ? null : conversation.getProjectId();
    }

    /** 构造受理阶段的 QUEUED Run。 */
    private CreativeRun createRun(StartCreativeRunCommand command, CreativeConversation conversation, Long projectId,
            String requestFingerprint) {
        LocalDateTime now = LocalDateTime.now();
        String actor = CreativeActor.user(command.userId());
        return CreativeRun.builder()
                .runId(identifierGenerator.nextRunId())
                .requestId(command.requestId())
                .requestFingerprint(requestFingerprint)
                .conversationId(Objects.isNull(conversation) ? null : conversation.getConversationId())
                .parentRunId(StringUtils.hasText(command.parentRunId()) ? command.parentRunId().strip() : null)
                .userId(command.userId())
                .projectId(projectId)
                .autoApplyChanges(command.autoApplyChanges())
                .autoApproveRiskyChanges(command.autoApproveRiskyChanges())
                .engineVersion(properties.engineVersion())
                .workflowType(CreativeWorkflowType.fromOperation(command.operationType()))
                .workflowVersion(properties.workflowVersion())
                .permissionPolicy(command.permissionPolicy())
                .triggerSource(command.triggerSource())
                .operationType(command.operationType())
                .targetType(Objects.isNull(command.target()) ? null : command.target().resourceType())
                .targetId(Objects.isNull(command.target()) ? null : command.target().resourceId())
                .targetLabel(normalizeTargetLabel(command.targetLabel()))
                .status(CreativeRunStatus.QUEUED)
                .activeConversationId(Objects.isNull(conversation) ? null : conversation.getConversationId())
                .ownerEpoch(0L)
                .deadlineAt(now.plus(properties.executionTimeout(command.operationType())))
                .nextSequence(1L)
                .projectedThroughSequence(0L)
                .stateGeneration(Objects.isNull(conversation) ? 1L : conversation.getStateGeneration())
                .createdBy(actor)
                .updatedBy(actor)
                .build();
    }

    /** 手动媒体任务可按原受理策略重放，实际输入仍须与原指纹一致。 */
    private void requireSameRequest(CreativeRun existing, StartCreativeRunCommand command, String requestFingerprint) {
        if (requestFingerprint.equals(existing.getRequestFingerprint())) {
            return;
        }
        boolean sameMediaRequest = command.triggerSource() == CreativeRunTriggerSource.MANUAL
                && command.operationType().isMediaGeneration()
                && requestFingerprint(command, Boolean.TRUE.equals(existing.getAutoApplyChanges()),
                        Boolean.TRUE.equals(existing.getAutoApproveRiskyChanges())).equals(existing.getRequestFingerprint());
        if (!sameMediaRequest) {
            throw new BusinessException(CreativeRuntimeResponseCode.IDEMPOTENCY_KEY_CONFLICT, HttpStatus.CONFLICT);
        }
    }

    /** 将类型化请求材料序列化并计算稳定 SHA-256 指纹。 */
    private String requestFingerprint(StartCreativeRunCommand command) {
        return requestFingerprint(command, command.autoApplyChanges(), command.autoApproveRiskyChanges());
    }

    private String requestFingerprint(StartCreativeRunCommand command, boolean autoApply, boolean autoApproveRisky) {
        CreativeRunRequestFingerprintMaterial material = new CreativeRunRequestFingerprintMaterial(
                command.triggerSource(), command.operationType(), command.conversationId(), command.projectId(),
                command.target(), command.permissionPolicy(), command.instruction(), command.agentSelection(),
                autoApply ? Boolean.TRUE : null, autoApproveRisky ? Boolean.TRUE : null, command.shotImage());
        try {
            byte[] json = objectMapper.writeValueAsBytes(material);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(CreativeRuntimeMessages.REQUEST_FINGERPRINT_SERIALIZATION_FAILED, exception);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(CreativeRuntimeMessages.SHA_256_UNAVAILABLE, exception);
        }
    }

    /** 序列化稳定 Step 输入。 */
    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(CreativeRuntimeMessages.EVENT_PAYLOAD_SERIALIZATION_FAILED, exception);
        }
    }

    /** 将持久化 Run 投影为运行时门面返回值。 */
    private CreativeRunStartResult toResult(CreativeRun run) {
        return new CreativeRunStartResult(run.getRunId(), run.getConversationId(), run.getProjectId(),
                run.getStatus(), run.getStartedAt(), run.getFinishedAt(), run.getErrorCode(), run.getErrorMessage());
    }

    /** 裁剪可读目标名称至列上限。 */
    private static String normalizeTargetLabel(String label) {
        if (!StringUtils.hasText(label)) {
            return null;
        }
        String normalized = label.strip().replaceAll("\\s+", " ");
        return normalized.length() <= 120 ? normalized : normalized.substring(0, 120);
    }

    /** 从用户指令生成长度受控的会话标题。 */
    private String title(String instruction) {
        String normalized = instruction.trim().replaceAll("\\s+", " ");
        return normalized.length() <= CONVERSATION_TITLE_MAX_LENGTH
                ? normalized : normalized.substring(0, CONVERSATION_TITLE_MAX_LENGTH);
    }

    /** 保存创建 Agent Step 所需的不可变配置。 */
    private record AgentStepConfiguration(
            /** 已编译且不含密钥的 Blueprint。 */ CompiledAgentBlueprint blueprint,
            /** AgentScope 状态隔离会话标识。 */ String stateSessionId
    ) {
    }
}
