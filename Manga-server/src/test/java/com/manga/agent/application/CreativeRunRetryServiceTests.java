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
    void shouldRetryFailedAssetImagePreservingOriginalParameters() {
        String instruction = "生成已配置的资产图";
        CreativeRun failed = CreativeRun.builder()
                .runId("run-image-1")
                .userId(101L)
                .projectId(7L)
                .triggerSource(CreativeRunTriggerSource.MANUAL)
                .operationType(CreativeOperationType.GENERATE_ASSET_IMAGE)
                .targetType(CreativeResourceType.ASSET_VISUAL)
                .targetId(35L)
                .permissionPolicy(AgentPermissionPolicy.PROPOSE_CHANGES)
                .status(CreativeRunStatus.FAILED)
                .build();
        CreativeStep root = CreativeStep.builder()
                .stepId("step-image-1")
                .runId("run-image-1")
                .stepType(CreativeStepType.ASSET_IMAGE_PROPOSAL)
                .inputJson(codec.write(new CreativeStepInput(
                        instruction,
                        CreativeOperationType.GENERATE_ASSET_IMAGE,
                        new CreativeResourceReference(CreativeResourceType.ASSET_VISUAL, 35L))))
                .build();
        CreativeRunStartResult expected = new CreativeRunStartResult(
                "run-image-2", null, 7L, CreativeRunStatus.QUEUED, null, null, null, null);
        when(runRepository.findOwned("run-image-1", 101L)).thenReturn(Optional.of(failed));
        when(stepRepository.findByRunId("run-image-1")).thenReturn(List.of(root));
        when(eventRepository.findBatchAfter("run-image-1", 0L, 1)).thenReturn(List.of());
        when(creativeRuntime.start(any())).thenReturn(expected);

        CreativeRunStartResult actual = service.retry("run-image-1", 101L, "retry-req-1");

        assertThat(actual).isEqualTo(expected);
        ArgumentCaptor<StartCreativeRunCommand> captor = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        verify(creativeRuntime).start(captor.capture());
        StartCreativeRunCommand command = captor.getValue();
        assertThat(command.requestId()).isEqualTo("retry-req-1");
        assertThat(command.operationType()).isEqualTo(CreativeOperationType.GENERATE_ASSET_IMAGE);
        assertThat(command.target()).isEqualTo(new CreativeResourceReference(CreativeResourceType.ASSET_VISUAL, 35L));
        assertThat(command.instruction()).isEqualTo(instruction);
        assertThat(command.autoApplyChanges()).isTrue();
        assertThat(command.autoApproveRiskyChanges()).isTrue();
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
                        CreativeOperationType.ASSISTANT_CHAT, "帮我优化第1章叙事节奏")))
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
        assertThat(command.instruction()).isEqualTo("帮我优化第1章叙事节奏");
        assertThat(command.autoApplyChanges()).isTrue();
        assertThat(command.autoApproveRiskyChanges()).isTrue();
    }

    @Test
    void shouldRejectRetryingActiveOrCompletedRun() {
        CreativeRun active = CreativeRun.builder()
                .runId("run-active")
                .userId(101L)
                .status(CreativeRunStatus.ACTIVE)
                .operationType(CreativeOperationType.GENERATE_ASSET_IMAGE)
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
