package com.manga.agent.changeset;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.CreativeEventService;
import com.manga.agent.application.CreativeIdentifierGenerator;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.config.CreativeRuntimeProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeRunTriggerSource;
import com.manga.agent.domain.CreativeStepType;
import com.manga.agent.execution.ClaimedCreativeStep;
import com.manga.agent.generation.GenerationJobService;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.entity.CreativeApproval;
import com.manga.entity.CreativeChangeSet;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.agent.domain.CreativeStepStatus;
import com.manga.repository.CreativeApprovalRepository;
import com.manga.repository.CreativeChangeSetRepository;
import com.manga.repository.CreativeDispatchOutboxRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 验证系统媒体生成任务免审批直达作业队列，对话入口继续按用户选择的审批模式执行。 */
class ChangeSetApprovalServiceTests {
    private static final long USER_ID = 9L;
    private static final long PROJECT_ID = 2L;

    @Test
    void autoApprovesDirectSystemMediaTasksWithoutWaitingForApproval() throws Exception {
        for (var operation : List.of(
                CreativeOperationType.GENERATE_ASSET_IMAGE,
                CreativeOperationType.GENERATE_SHOT_IMAGE,
                CreativeOperationType.GENERATE_SHOT_VIDEO)) {
            ChangeSetKind kind = operation == CreativeOperationType.GENERATE_SHOT_VIDEO
                    ? ChangeSetKind.VIDEO_GENERATION : ChangeSetKind.IMAGE_GENERATION;
            var fixture = createFixture(CreativeRunTriggerSource.MANUAL, operation, kind, true, true);
            when(fixture.application().apply(eq(fixture.proposal()), eq(USER_ID), anyString(),
                    eq(ChangeSetConstants.DIRECT_MEDIA_GENERATION_COMMENT)))
                    .thenReturn(new ApprovalResult(fixture.proposal().getChangeSetId(), ApprovalStatus.APPROVED,
                            ChangeSetConstants.DIRECT_MEDIA_GENERATION_COMMENT, List.of()));

            boolean suspended = fixture.service().suspendIfProposed(fixture.claim());

            assertThat(suspended).isTrue();
            assertThat(fixture.proposal().getStatus()).isEqualTo(ChangeSetStatus.APPLIED);
            verify(fixture.application()).apply(eq(fixture.proposal()), eq(USER_ID), anyString(),
                    eq(ChangeSetConstants.DIRECT_MEDIA_GENERATION_COMMENT));
            verify(fixture.generationJobs()).await(eq(fixture.proposal()), anyString(), anyString());
            verify(fixture.events(), never()).append(anyString(), anyString(), eq(CreativeEventType.APPROVAL_REQUIRED),
                    anyString(), anyString(), any());
        }
    }

    @Test
    void autoApprovesDirectSystemStoryboardTaskWithoutWaitingForApproval() throws Exception {
        var fixture = createFixture(CreativeRunTriggerSource.MANUAL, CreativeOperationType.GENERATE_CHAPTER_STORYBOARD,
                ChangeSetKind.STORYBOARD, true, false);
        when(fixture.application().apply(eq(fixture.proposal()), eq(USER_ID), anyString(),
                eq(ChangeSetConstants.DIRECT_STORYBOARD_GENERATION_COMMENT)))
                .thenReturn(new ApprovalResult(fixture.proposal().getChangeSetId(), ApprovalStatus.APPROVED,
                        ChangeSetConstants.DIRECT_STORYBOARD_GENERATION_COMMENT, List.of(101L)));

        boolean suspended = fixture.service().suspendIfProposed(fixture.claim());

        assertThat(suspended).isTrue();
        assertThat(fixture.proposal().getStatus()).isEqualTo(ChangeSetStatus.APPLIED);
        assertThat(fixture.proposal().getResultJson()).contains(ApprovalSource.DIRECT_STORYBOARD.name());
        verify(fixture.application()).apply(eq(fixture.proposal()), eq(USER_ID), anyString(),
                eq(ChangeSetConstants.DIRECT_STORYBOARD_GENERATION_COMMENT));
        verify(fixture.generationJobs(), never()).await(any(), anyString(), anyString());
        verify(fixture.events(), never()).append(anyString(), anyString(), eq(CreativeEventType.APPROVAL_REQUIRED),
                anyString(), anyString(), any());

        // 对话请求批准模式调起的分镜任务（autoApplyChanges=false）仍须等待审批
        var askStoryboard = createFixture(CreativeRunTriggerSource.MANUAL, CreativeOperationType.GENERATE_CHAPTER_STORYBOARD,
                ChangeSetKind.STORYBOARD, false, false);
        assertThat(askStoryboard.service().suspendIfProposed(askStoryboard.claim())).isTrue();
        assertThat(askStoryboard.proposal().getStatus()).isEqualTo(ChangeSetStatus.PENDING);
        verify(askStoryboard.application(), never()).apply(any(), anyLong(), anyString(), anyString());
        verify(askStoryboard.events()).append(eq("run-1"), eq("step-1"), eq(CreativeEventType.APPROVAL_REQUIRED),
                anyString(), eq("cs-1"), any());
    }

    @Test
    void respectsConversationApprovalModeAndAssistantSpawnedMediaPolicy() throws Exception {
        // 1. 项目助手对话“请求批准”（ASK）与“帮我批准”（ASSISTED）模式下，图片/视频提案均须等待审批
        for (boolean autoApply : List.of(false, true)) {
            var fixture = createFixture(CreativeRunTriggerSource.CONVERSATION, CreativeOperationType.ASSISTANT_CHAT,
                    ChangeSetKind.IMAGE_GENERATION, autoApply, false);

            assertThat(fixture.service().suspendIfProposed(fixture.claim())).isTrue();
            assertThat(fixture.proposal().getStatus()).isEqualTo(ChangeSetStatus.PENDING);
            verify(fixture.application(), never()).apply(any(), anyLong(), anyString(), anyString());
            verify(fixture.generationJobs(), never()).await(any(), anyString(), anyString());
            verify(fixture.events()).append(eq("run-1"), eq("step-1"), eq(CreativeEventType.APPROVAL_REQUIRED),
                    anyString(), eq("cs-1"), any());
        }

        // 2. 项目助手对话在非完全访问模式下通过 start_project_task 调起的资产图任务同样等待审批
        var assistantSpawned = createFixture(CreativeRunTriggerSource.MANUAL, CreativeOperationType.GENERATE_ASSET_IMAGE,
                ChangeSetKind.IMAGE_GENERATION, false, false);
        assertThat(assistantSpawned.service().suspendIfProposed(assistantSpawned.claim())).isTrue();
        assertThat(assistantSpawned.proposal().getStatus()).isEqualTo(ChangeSetStatus.PENDING);
        verify(assistantSpawned.application(), never()).apply(any(), anyLong(), anyString(), anyString());
        verify(assistantSpawned.events()).append(eq("run-1"), eq("step-1"), eq(CreativeEventType.APPROVAL_REQUIRED),
                anyString(), eq("cs-1"), any());

        // 3. 项目助手对话“完全访问权限”（FULL）模式下，媒体生成提案自动批准并提交生成
        var fullAccess = createFixture(CreativeRunTriggerSource.CONVERSATION, CreativeOperationType.ASSISTANT_CHAT,
                ChangeSetKind.VIDEO_GENERATION, true, true);
        when(fullAccess.application().apply(eq(fullAccess.proposal()), eq(USER_ID), anyString(),
                eq(ChangeSetConstants.FULL_ACCESS_APPROVAL_COMMENT)))
                .thenReturn(new ApprovalResult("cs-1", ApprovalStatus.APPROVED,
                        ChangeSetConstants.FULL_ACCESS_APPROVAL_COMMENT, List.of()));
        assertThat(fullAccess.service().suspendIfProposed(fullAccess.claim())).isTrue();
        assertThat(fullAccess.proposal().getStatus()).isEqualTo(ChangeSetStatus.APPLIED);
        verify(fullAccess.generationJobs()).await(eq(fullAccess.proposal()), anyString(), anyString());
        verify(fullAccess.events(), never()).append(anyString(), anyString(), eq(CreativeEventType.APPROVAL_REQUIRED),
                anyString(), anyString(), any());
    }

    private Fixture createFixture(
            CreativeRunTriggerSource triggerSource,
            CreativeOperationType operationType,
            ChangeSetKind kind,
            boolean autoApplyChanges,
            boolean autoApproveRiskyChanges) throws Exception {
        var proposals = mock(CreativeChangeSetRepository.class);
        var approvals = mock(CreativeApprovalRepository.class);
        var runs = mock(CreativeRunRepository.class);
        var steps = mock(CreativeStepRepository.class);
        var events = mock(CreativeEventService.class);
        var application = mock(ChangeSetApplicationService.class);
        var generationJobs = mock(GenerationJobService.class);

        var run = CreativeRun.builder()
                .runId("run-1").userId(USER_ID).projectId(PROJECT_ID)
                .triggerSource(triggerSource).operationType(operationType)
                .permissionPolicy(AgentPermissionPolicy.PROPOSE_CHANGES)
                .status(CreativeRunStatus.ACTIVE)
                .autoApplyChanges(autoApplyChanges)
                .autoApproveRiskyChanges(autoApproveRiskyChanges)
                .build();
        var proposal = CreativeChangeSet.builder()
                .changeSetId("cs-1").runId("run-1").stepId("step-1")
                .userId(USER_ID).projectId(PROJECT_ID).kind(kind)
                .status(ChangeSetStatus.DRAFT).createdBy("user:9").updatedBy("user:9")
                .build();

        var identifiers = mock(CreativeIdentifierGenerator.class);
        var runtimeProperties = mock(CreativeRuntimeProperties.class);
        var step = CreativeStep.builder()
                .stepId("step-1").runId("run-1")
                .stepType(kind == ChangeSetKind.STORYBOARD ? CreativeStepType.AGENT_INVOCATION : CreativeStepType.ASSET_IMAGE_PROPOSAL)
                .status(CreativeStepStatus.WAITING_APPROVAL)
                .scheduleVersion(1L)
                .build();

        when(runs.lockByRunId("run-1")).thenReturn(run);
        when(proposals.findByStep("step-1")).thenReturn(Optional.of(proposal));
        when(steps.pauseOwned(eq("step-1"), eq("node-1"), eq(1L), any(LocalDateTime.class), anyString())).thenReturn(true);
        when(steps.findByStepId("step-1")).thenReturn(Optional.of(step));
        when(steps.resumeApproval(eq("step-1"), any(), anyString(), eq(ChangeSetConstants.RESUME_MAX_ATTEMPTS),
                anyString(), eq(CreativeStepStatus.WAITING_APPROVAL))).thenReturn(true);
        when(identifiers.nextStateSessionId()).thenReturn("session-next");
        when(runtimeProperties.executionTimeout(any())).thenReturn(Duration.ofMinutes(5));

        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var codec = new ChangeSetCodec(new ObjectMapper(), factory.getValidator());
            var service = new ChangeSetApprovalService(
                    proposals,
                    approvals,
                    runs,
                    steps,
                    mock(CreativeDispatchOutboxRepository.class),
                    mock(AgentStateSessionService.class),
                    events,
                    application,
                    codec,
                    new ApprovalProperties(Duration.ofHours(1), 20),
                    runtimeProperties,
                    identifiers,
                    mock(ApplicationEventPublisher.class),
                    generationJobs,
                    mock(DirectorProjectTaskService.class));
            var claim = new ClaimedCreativeStep(
                    "step-1", "run-1", CreativeStepType.ASSET_IMAGE_PROPOSAL,
                    "node-1", 1L, "{}", USER_ID, PROJECT_ID, null,
                    LocalDateTime.now().plusMinutes(5), AgentPermissionPolicy.PROPOSE_CHANGES,
                    null, null, null);
            return new Fixture(service, proposal, application, generationJobs, events, claim);
        }
    }

    private record Fixture(
            ChangeSetApprovalService service,
            CreativeChangeSet proposal,
            ChangeSetApplicationService application,
            GenerationJobService generationJobs,
            CreativeEventService events,
            ClaimedCreativeStep claim) { }
}
