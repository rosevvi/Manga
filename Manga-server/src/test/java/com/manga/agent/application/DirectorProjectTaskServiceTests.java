package com.manga.agent.application;

import com.manga.agent.capability.AgentRuntimeContext;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeStepStatus;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.common.exception.BusinessException;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
    private final DirectorProjectTaskService service = new DirectorProjectTaskService(runs, steps,
            mock(ChangeSetCodec.class), cancellation, mock(PromptDraftService.class), admissionProvider);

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
        });
    }

    @Test
    void rejectsCancellingAnOwnedTaskFromAnotherProject() {
        var context = directorContext();
        when(runs.findOwned("foreign-task", USER)).thenReturn(Optional.of(CreativeRun.builder().projectId(PROJECT + 1)
                .operationType(CreativeOperationType.GENERATE_SHOT_VIDEO).build()));

        assertThatThrownBy(() -> service.cancel("foreign-task", context)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(cancellation);
    }

    private AgentRuntimeContext directorContext() {
        var until = LocalDateTime.now().plusMinutes(1);
        when(runs.lockByRunId("director-run")).thenReturn(CreativeRun.builder().runId("director-run").userId(USER)
                .projectId(PROJECT).status(CreativeRunStatus.ACTIVE).deadlineAt(until)
                .operationType(CreativeOperationType.ASSISTANT_CHAT).permissionPolicy(AgentPermissionPolicy.PROPOSE_CHANGES).build());
        when(steps.findByStepId("director-step")).thenReturn(Optional.of(CreativeStep.builder().stepId("director-step").runId("director-run")
                .status(CreativeStepStatus.RUNNING).ownerInstanceId("owner").ownerEpoch(1L).stateSessionId("state").leaseUntil(until).build()));
        return new AgentRuntimeContext(USER, PROJECT, "conversation", "director-run", "director-step", "state", "owner", 1,
                Instant.now().plusSeconds(60), AgentPermissionPolicy.PROPOSE_CHANGES);
    }
}
