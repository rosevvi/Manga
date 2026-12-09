package com.manga.agent.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeRunTriggerSource;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.CreativeStepType;
import com.manga.agent.event.RunAcceptedEventPayload;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.VideoGenerationChange;
import com.manga.agent.generation.VideoGenerationMode;
import com.manga.common.enums.CommonResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.entity.CreativeEvent;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeEventRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证 CreativeRunRetryService 按原参数安全重试失败或已停止任务。
 */
class CreativeRunRetryServiceTests {

    private CreativeRunRepository runRepository;
    private CreativeStepRepository stepRepository;
    private CreativeEventRepository eventRepository;
    private CreativeRuntime creativeRuntime;
    private ChangeSetCodec codec;
    private CreativeRunRetryService service;

    @BeforeEach
    void setUp() {
        runRepository = mock(CreativeRunRepository.class);
        stepRepository = mock(CreativeStepRepository.class);
        eventRepository = mock(CreativeEventRepository.class);
        creativeRuntime = mock(CreativeRuntime.class);
        codec = new ChangeSetCodec(new ObjectMapper(), mock(Validator.class));
        service = new CreativeRunRetryService(runRepository, stepRepository, eventRepository, creativeRuntime, codec);
    }

    @Test
    void shouldRetryFailedShotVideoPreservingOriginalParameters() {
        String videoJson = codec.write(new VideoGenerationChange(
                35L, 9L, "Close-up of sword light piercing dark mist", 11, "16:9", null, null,
                VideoGenerationMode.REFERENCE, null, null, List.of("/uploads/ref1.png"), List.of()));
        CreativeRun failed = CreativeRun.builder()
                .runId("run-video-1")
                .userId(101L)
                .projectId(7L)
                .triggerSource(CreativeRunTriggerSource.MANUAL)
                .operationType(CreativeOperationType.GENERATE_SHOT_VIDEO)
                .targetType(CreativeResourceType.STORYBOARD_SHOT)
                .targetId(35L)
                .permissionPolicy(AgentPermissionPolicy.PROPOSE_CHANGES)
                .status(CreativeRunStatus.FAILED)
                .build();
        CreativeStep root = CreativeStep.builder()
                .stepId("step-video-1")
                .runId("run-video-1")
                .stepType(CreativeStepType.VIDEO_PROPOSAL)
                .inputJson(codec.write(new CreativeStepInput(
                        videoJson,
                        CreativeOperationType.GENERATE_SHOT_VIDEO,
                        new CreativeResourceReference(CreativeResourceType.STORYBOARD_SHOT, 35L))))
                .build();
        CreativeRunStartResult expected = new CreativeRunStartResult(
                "run-video-2", null, 7L, CreativeRunStatus.QUEUED, null, null, null, null);
        when(runRepository.findOwned("run-video-1", 101L)).thenReturn(Optional.of(failed));
        when(stepRepository.findByRunId("run-video-1")).thenReturn(List.of(root));
        when(eventRepository.findBatchAfter("run-video-1", 0L, 1)).thenReturn(List.of());
        when(creativeRuntime.start(any())).thenReturn(expected);

        CreativeRunStartResult actual = service.retry("run-video-1", 101L, "retry-req-1");

        assertThat(actual).isEqualTo(expected);
        ArgumentCaptor<StartCreativeRunCommand> captor = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        verify(creativeRuntime).start(captor.capture());
        StartCreativeRunCommand command = captor.getValue();
        assertThat(command.requestId()).isEqualTo("retry-req-1");
        assertThat(command.operationType()).isEqualTo(CreativeOperationType.GENERATE_SHOT_VIDEO);
        assertThat(command.target()).isEqualTo(new CreativeResourceReference(CreativeResourceType.STORYBOARD_SHOT, 35L));
        assertThat(command.instruction()).isEqualTo(videoJson);
        assertThat(command.autoApplyChanges()).isTrue();
        assertThat(command.autoApproveRiskyChanges()).isTrue();
    }

    @Test
    void shouldRetryFailedShotImageReconstructingShotImageInput() {
        String imageJson = codec.write(new ImageGenerationChange(
                42L, GenerationProviderKey.AGNES, 12L, "agnes-image-v2", "Rainy alley neon portrait", 1024, 1536, null));
        CreativeRun failed = CreativeRun.builder()
                .runId("run-img-1")
                .userId(101L)
                .projectId(7L)
                .triggerSource(CreativeRunTriggerSource.MANUAL)
                .operationType(CreativeOperationType.GENERATE_SHOT_IMAGE)
                .targetType(CreativeResourceType.STORYBOARD_SHOT)
                .targetId(42L)
                .permissionPolicy(AgentPermissionPolicy.PROPOSE_CHANGES)
                .status(CreativeRunStatus.FAILED)
                .build();
        CreativeStep root = CreativeStep.builder()
                .stepId("step-img-1")
                .runId("run-img-1")
                .stepType(CreativeStepType.SHOT_IMAGE_PROPOSAL)
                .inputJson(codec.write(new CreativeStepInput(
                        imageJson,
                        CreativeOperationType.GENERATE_SHOT_IMAGE,
                        new CreativeResourceReference(CreativeResourceType.STORYBOARD_SHOT, 42L))))
                .build();
        CreativeRunStartResult expected = new CreativeRunStartResult(
                "run-img-2", null, 7L, CreativeRunStatus.QUEUED, null, null, null, null);
        when(runRepository.findOwned("run-img-1", 101L)).thenReturn(Optional.of(failed));
        when(stepRepository.findByRunId("run-img-1")).thenReturn(List.of(root));
        when(eventRepository.findBatchAfter("run-img-1", 0L, 1)).thenReturn(List.of());
        when(creativeRuntime.start(any())).thenReturn(expected);

        service.retry("run-img-1", 101L, "retry-img-1");

        ArgumentCaptor<StartCreativeRunCommand> captor = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        verify(creativeRuntime).start(captor.capture());
        StartCreativeRunCommand command = captor.getValue();
        assertThat(command.shotImage()).isNotNull();
        assertThat(command.shotImage().provider()).isEqualTo(GenerationProviderKey.AGNES);
        assertThat(command.shotImage().configId()).isEqualTo(12L);
        assertThat(command.shotImage().model()).isEqualTo("agnes-image-v2");
        assertThat(command.shotImage().prompt()).isEqualTo("Rainy alley neon portrait");
        assertThat(command.shotImage().width()).isEqualTo(1024);
        assertThat(command.shotImage().height()).isEqualTo(1536);
        assertThat(command.autoApplyChanges()).isTrue();
    }

    @Test
    void shouldRetryCancelledConversationRunPreservingConversationAndPermissions() {
        CreativeRun cancelled = CreativeRun.builder()
                .runId("run-chat-1")
                .conversationId("conv-1")
                .userId(101L)
                .projectId(7L)
                .triggerSource(CreativeRunTriggerSource.CONVERSATION)
                .operationType(CreativeOperationType.ASSISTANT_CHAT)
                .permissionPolicy(AgentPermissionPolicy.PROPOSE_CHANGES)
                .autoApplyChanges(true)
                .autoApproveRiskyChanges(true)
                .status(CreativeRunStatus.CANCELLED)
                .build();
        CreativeEvent accepted = CreativeEvent.builder()
                .runId("run-chat-1")
                .sequenceNo(1L)
                .eventType(CreativeEventType.RUN_ACCEPTED)
                .payloadJson(codec.write(new RunAcceptedEventPayload(
                        "orig-req", CreativeRunTriggerSource.CONVERSATION,
                        CreativeOperationType.ASSISTANT_CHAT, "帮我优化第1章镜头节奏")))
                .build();
        CreativeRunStartResult expected = new CreativeRunStartResult(
                "run-chat-2", "conv-1", 7L, CreativeRunStatus.QUEUED, null, null, null, null);
        when(runRepository.findOwned("run-chat-1", 101L)).thenReturn(Optional.of(cancelled));
        when(stepRepository.findByRunId("run-chat-1")).thenReturn(List.of());
        when(eventRepository.findBatchAfter("run-chat-1", 0L, 1)).thenReturn(List.of(accepted));
        when(creativeRuntime.start(any())).thenReturn(expected);

        CreativeRunStartResult actual = service.retry("run-chat-1", 101L, "retry-chat-1");

        assertThat(actual).isEqualTo(expected);
        ArgumentCaptor<StartCreativeRunCommand> captor = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        verify(creativeRuntime).start(captor.capture());
        StartCreativeRunCommand command = captor.getValue();
        assertThat(command.triggerSource()).isEqualTo(CreativeRunTriggerSource.CONVERSATION);
        assertThat(command.conversationId()).isEqualTo("conv-1");
        assertThat(command.instruction()).isEqualTo("帮我优化第1章镜头节奏");
        assertThat(command.autoApplyChanges()).isTrue();
        assertThat(command.autoApproveRiskyChanges()).isTrue();
    }

    @Test
    void shouldRejectRetryingActiveOrCompletedRun() {
        CreativeRun active = CreativeRun.builder()
                .runId("run-active")
                .userId(101L)
                .status(CreativeRunStatus.ACTIVE)
                .operationType(CreativeOperationType.GENERATE_SHOT_VIDEO)
                .build();
        when(runRepository.findOwned("run-active", 101L)).thenReturn(Optional.of(active));

        assertThatThrownBy(() -> service.retry("run-active", 101L, "req"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getResponseCode())
                .isEqualTo(CreativeRuntimeResponseCode.RUN_NOT_RETRYABLE);
    }

    @Test
    void shouldRejectRetryingUnownedOrPromptDraftRun() {
        when(runRepository.findOwned("missing", 101L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.retry("missing", 101L, "req"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getResponseCode())
                .isEqualTo(CommonResponseCode.FORBIDDEN);

        CreativeRun draft = CreativeRun.builder()
                .runId("run-draft")
                .userId(101L)
                .status(CreativeRunStatus.FAILED)
                .operationType(CreativeOperationType.GENERATE_PROMPT_DRAFT)
                .build();
        when(runRepository.findOwned("run-draft", 101L)).thenReturn(Optional.of(draft));
        assertThatThrownBy(() -> service.retry("run-draft", 101L, "req"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getResponseCode())
                .isEqualTo(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID);
    }
}
