package com.manga.agent.application;

import com.manga.agent.capability.AgentRuntimeContext;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeStepStatus;
import com.manga.agent.generation.GenerationConstants;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.agent.generation.ShotImageGenerationInput;
import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.exception.BusinessException;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 覆盖助手调度的项目围栏与重复工具调用。 */
class DirectorProjectTaskServiceTests {
    private static final long USER = 11;
    private static final long PROJECT = 21;
    private static final long TARGET = 31;
    private final CreativeRunRepository runs = mock(CreativeRunRepository.class);
    private final CreativeStepRepository steps = mock(CreativeStepRepository.class);
    private final CreativeRunCancellationService cancellation = mock(CreativeRunCancellationService.class);
    private final RunAdmissionService admission = mock(RunAdmissionService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<RunAdmissionService> admissionProvider = mock(ObjectProvider.class);
    private final PromptDraftService promptDrafts = mock(PromptDraftService.class);
    private final DirectorProjectTaskService service = new DirectorProjectTaskService(runs, steps,
            mock(ChangeSetCodec.class), cancellation, promptDrafts, admissionProvider);

    @Test
    void launchesOwnedTargetWithStableRequestIdOnReplay() {
        var context = directorContext();
        when(admissionProvider.getObject()).thenReturn(admission);
        var task = new DirectorProjectTask(DirectorProjectTask.Operation.GENERATE_ASSET_IMAGE, TARGET, null, null);

        service.start(task, context);
        service.start(task, context);

        var commands = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        verify(admission, times(2)).admit(commands.capture());
        assertThat(commands.getAllValues()).hasSize(2).allSatisfy(command -> {
            assertThat(command.requestId()).isEqualTo(commands.getAllValues().getFirst().requestId());
            assertThat(command.userId()).isEqualTo(USER);
            assertThat(command.projectId()).isEqualTo(PROJECT);
            assertThat(command.operationType()).isEqualTo(CreativeOperationType.GENERATE_ASSET_IMAGE);
            assertThat(command.target().resourceType()).isEqualTo(CreativeResourceType.ASSET_VISUAL);
            assertThat(command.target().resourceId()).isEqualTo(TARGET);
            assertThat(command.autoApplyChanges()).isFalse();
            assertThat(command.autoApproveRiskyChanges()).isFalse();
        });
    }

    @Test
    void inheritsConversationMediaApprovalPolicyAndDefaultsSystemMediaTasksToDirectExecution() {
        when(admissionProvider.getObject()).thenReturn(admission);
        var task = new DirectorProjectTask(DirectorProjectTask.Operation.GENERATE_ASSET_IMAGE, TARGET, null, null);

        // 1. 助手对话在“帮我批准”（仅常规自动应用，不含风险媒体）模式下，调起的资产图任务仍须审批
        var assistedContext = directorContext("director-assisted", true, false);
        service.start(task, assistedContext);

        // 2. 助手对话在“完全访问权限”模式下，调起的资产图任务继承自动执行授权
        var fullAccessContext = directorContext("director-full", true, true);
        service.start(task, fullAccessContext);

        // 2.5 助手对话调起分镜生成任务时，遵循会话的常规自动应用设置（ASK 需审批，ASSISTED 自动应用分镜）
        var storyboardTask = new DirectorProjectTask(DirectorProjectTask.Operation.GENERATE_CHAPTER_STORYBOARD, TARGET, "生成本章分镜", null);
        service.start(storyboardTask, directorContext("director-ask-sb", false, false));
        service.start(storyboardTask, directorContext("director-assisted-sb", true, false));

        var commands = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        verify(admission, times(4)).admit(commands.capture());
        assertThat(commands.getAllValues().get(0).autoApplyChanges()).isFalse();
        assertThat(commands.getAllValues().get(0).autoApproveRiskyChanges()).isFalse();
        assertThat(commands.getAllValues().get(1).autoApplyChanges()).isTrue();
        assertThat(commands.getAllValues().get(1).autoApproveRiskyChanges()).isTrue();
        assertThat(commands.getAllValues().get(2).autoApplyChanges()).isFalse();
        assertThat(commands.getAllValues().get(2).autoApproveRiskyChanges()).isFalse();
        assertThat(commands.getAllValues().get(3).autoApplyChanges()).isTrue();
        assertThat(commands.getAllValues().get(3).autoApproveRiskyChanges()).isFalse();

        // 3. 系统任务直接发起图片、视频和分镜生成默认免审批，剧本生成仍保持需审批
        var directAssetImage = StartCreativeRunCommand.manual(USER, "req-asset", PROJECT,
                CreativeOperationType.GENERATE_ASSET_IMAGE,
                new CreativeResourceReference(CreativeResourceType.ASSET_VISUAL, TARGET),
                AgentPermissionPolicy.PROPOSE_CHANGES, "生成资产图片");
        var directShotImage = StartCreativeRunCommand.manual(USER, "req-shot-img", null, PROJECT,
                CreativeOperationType.GENERATE_SHOT_IMAGE,
                new CreativeResourceReference(CreativeResourceType.STORYBOARD_SHOT, TARGET),
                AgentPermissionPolicy.PROPOSE_CHANGES, "生成镜头图片",
                new ShotImageGenerationInput(GenerationProviderKey.FAKE, null, GenerationConstants.FAKE_MODEL,
                        "A quiet harbor", 1024, 1024));
        var directShotVideo = StartCreativeRunCommand.manual(USER, "req-shot-video", PROJECT,
                CreativeOperationType.GENERATE_SHOT_VIDEO,
                new CreativeResourceReference(CreativeResourceType.STORYBOARD_SHOT, TARGET),
                AgentPermissionPolicy.PROPOSE_CHANGES, "{}");
        var manualStoryboard = StartCreativeRunCommand.manual(USER, "req-storyboard", PROJECT,
                CreativeOperationType.GENERATE_CHAPTER_STORYBOARD,
                new CreativeResourceReference(CreativeResourceType.CHAPTER, TARGET),
                AgentPermissionPolicy.PROPOSE_CHANGES, "生成分镜");
        var manualScriptChapter = StartCreativeRunCommand.manual(USER, "req-script-chapter", PROJECT,
                CreativeOperationType.GENERATE_SCRIPT_CHAPTER,
                new CreativeResourceReference(CreativeResourceType.PROJECT, PROJECT),
                AgentPermissionPolicy.PROPOSE_CHANGES, "生成新章节");

        assertThat(directAssetImage.autoApplyChanges()).isTrue();
        assertThat(directAssetImage.autoApproveRiskyChanges()).isTrue();
        assertThat(directShotImage.autoApplyChanges()).isTrue();
        assertThat(directShotImage.autoApproveRiskyChanges()).isTrue();
        assertThat(directShotVideo.autoApplyChanges()).isTrue();
        assertThat(directShotVideo.autoApproveRiskyChanges()).isTrue();
        assertThat(manualStoryboard.autoApplyChanges()).isTrue();
        assertThat(manualStoryboard.autoApproveRiskyChanges()).isFalse();
        assertThat(manualScriptChapter.autoApplyChanges()).isFalse();
        assertThat(manualScriptChapter.autoApproveRiskyChanges()).isFalse();
    }

    @Test
    void rejectsCancellingAnOwnedTaskFromAnotherProject() {
        var context = directorContext();
        when(runs.findOwned("foreign-task", USER)).thenReturn(Optional.of(CreativeRun.builder().projectId(PROJECT + 1)
                .operationType(CreativeOperationType.GENERATE_SHOT_VIDEO).build()));

        assertThatThrownBy(() -> service.cancel("foreign-task", context)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(cancellation);
    }

    @Test
    void startsUnsavedVisualPromptDraftWithUserInstructionAndAwaitsCompletion() {
        var context = directorContext();
        var accepted = new PromptDraftService.Result("draft-run-1", CreativeRunStatus.ACTIVE, null, null);
        var completed = new PromptDraftService.Result("draft-run-1", CreativeRunStatus.COMPLETED,
                "Official character turnaround model sheet, pure white background (#FFFFFF).", null);
        when(promptDrafts.start(eq(PROJECT), eq(USER), any(PromptDraftRequest.class))).thenReturn(accepted);
        when(promptDrafts.awaitResult(eq(PROJECT), eq(USER), eq("draft-run-1"), any(Duration.class)))
                .thenReturn(completed);

        DirectorPromptDraftCommand command = DirectorPromptDraftCommand.builder()
                .field(PromptDraftRequest.Field.IMAGE_PROMPT)
                .chapterId(5L)
                .assetId(TARGET)
                .visualKind(AssetVisualKind.TURNAROUND)
                .referenceVisualIds(List.of())
                .width(1536)
                .height(1024)
                .userInstruction("Hold a cracked bronze mirror in right hand")
                .build();
        var started = service.startPromptDraft(command, context);
        var settled = service.awaitPromptDraft(started, context);

        var captor = ArgumentCaptor.forClass(PromptDraftRequest.class);
        verify(promptDrafts).start(eq(PROJECT), eq(USER), captor.capture());
        assertThat(captor.getValue().visualId()).isNull();
        assertThat(captor.getValue().image()).isNotNull();
        assertThat(captor.getValue().image().visualKind()).isEqualTo(AssetVisualKind.TURNAROUND);
        assertThat(captor.getValue().userInstruction()).isEqualTo("Hold a cracked bronze mirror in right hand");
        assertThat(settled.status()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(settled.value()).contains("pure white background (#FFFFFF)");
    }

    @Test
    void restoredDraftToolKeepsItsOriginalChildRequestId() {
        var context = directorContext();
        service.startPromptDraft(PromptDraftRequest.Field.VIDEO_PROMPT, 5L, null, null, TARGET, context);

        var captor = ArgumentCaptor.forClass(PromptDraftRequest.class);
        verify(promptDrafts).start(eq(PROJECT), eq(USER), captor.capture());
        assertThat(captor.getValue().requestId()).isEqualTo("assistant-task-d67ee0e0-3dc1-33ad-810b-d442d3665161");
    }

    private AgentRuntimeContext directorContext() {
        return directorContext("director-run", false, false);
    }

    private AgentRuntimeContext directorContext(String runId, boolean autoApplyChanges, boolean autoApproveRiskyChanges) {
        var until = LocalDateTime.now().plusMinutes(1);
        String stepId = runId + "-step";
        when(runs.lockByRunId(runId)).thenReturn(CreativeRun.builder().runId(runId).userId(USER)
                .projectId(PROJECT).status(CreativeRunStatus.ACTIVE).deadlineAt(until)
                .operationType(CreativeOperationType.ASSISTANT_CHAT).permissionPolicy(AgentPermissionPolicy.PROPOSE_CHANGES)
                .autoApplyChanges(autoApplyChanges).autoApproveRiskyChanges(autoApproveRiskyChanges).build());
        when(steps.findByStepId(stepId)).thenReturn(Optional.of(CreativeStep.builder().stepId(stepId).runId(runId)
                .status(CreativeStepStatus.RUNNING).ownerInstanceId("owner").ownerEpoch(1L).stateSessionId("state").leaseUntil(until).build()));
        return new AgentRuntimeContext(USER, PROJECT, "conversation", runId, stepId, "state", "owner", 1,
                Instant.now().plusSeconds(60), AgentPermissionPolicy.PROPOSE_CHANGES);
    }
}
