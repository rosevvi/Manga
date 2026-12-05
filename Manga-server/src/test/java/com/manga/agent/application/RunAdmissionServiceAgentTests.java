package com.manga.agent.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.blueprint.AgentBlueprint;
import com.manga.agent.blueprint.AgentBlueprintCompiler;
import com.manga.agent.blueprint.AgentKernelKey;
import com.manga.agent.blueprint.CompiledAgentBlueprint;
import com.manga.agent.config.CreativeRuntimeProperties;
import com.manga.agent.collaboration.CreativeRunBudgetService;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeStepStatus;
import com.manga.agent.domain.CreativeStepType;
import com.manga.agent.event.CreativeEventSources;
import com.manga.agent.event.RunAcceptedEventPayload;
import com.manga.agent.event.StepCompletedEventPayload;
import com.manga.agent.event.StepCreatedEventPayload;
import com.manga.agent.execution.CreativeStepDispatcher;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.common.exception.BusinessException;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.entity.ProjectScript;
import com.manga.repository.CreativeConversationRepository;
import com.manga.repository.CreativeDispatchOutboxRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectScriptRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectRevisionService;
import com.manga.service.ProjectAssetService;
import com.manga.service.ProjectService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 验证真实 Agent 操作在受理事务内冻结 Blueprint 与状态会话，而不是执行时临时拼装。
 */
class RunAdmissionServiceAgentTests {

    @Test
    void shouldCreateAgentInvocationStepForScriptParseOperation() {
        CreativeConversationRepository conversationRepository = mock(CreativeConversationRepository.class);
        CreativeRunRepository runRepository = mock(CreativeRunRepository.class);
        CreativeStepRepository stepRepository = mock(CreativeStepRepository.class);
        CreativeDispatchOutboxRepository outboxRepository = mock(CreativeDispatchOutboxRepository.class);
        CreativeEventService eventService = mock(CreativeEventService.class);
        ProjectService projectService = mock(ProjectService.class);
        CreativeIdentifierGenerator identifierGenerator = mock(CreativeIdentifierGenerator.class);
        CreativeStepDispatcher dispatcher = mock(CreativeStepDispatcher.class);
        AgentBlueprintCompiler blueprintCompiler = mock(AgentBlueprintCompiler.class);
        ProjectScriptRepository scriptRepository = mock(ProjectScriptRepository.class);
        ObjectMapper objectMapper = new ObjectMapper();
        when(runRepository.findByRequestId(11L, "request-1")).thenReturn(Optional.empty());
        when(scriptRepository.findByProjectId(21L)).thenReturn(Optional.of(ProjectScript.builder()
                .id(31L)
                .projectId(21L)
                .build()));
        when(identifierGenerator.nextRunId()).thenReturn("run-1");
        when(identifierGenerator.nextStepId()).thenReturn("step-1");
        when(identifierGenerator.nextStateSessionId()).thenReturn("state-session-1");
        when(blueprintCompiler.compile(any())).thenReturn(new CompiledAgentBlueprint(
                blueprint(), "{\"profileKey\":\"SCRIPT_PARSER\"}"));
        CreativeConversationMemory memory = mock(CreativeConversationMemory.class);
        when(memory.compose(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        when(memory.compose(isNull(), any()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        RunAdmissionService service = new RunAdmissionService(
                conversationRepository,
                runRepository,
                stepRepository,
                outboxRepository,
                eventService,
                projectService,
                new CreativeRuntimeProperties("engine-v2", "workflow-v2", 1, Duration.ofMinutes(30), Duration.ofHours(4)),
                identifierGenerator,
                dispatcher,
                blueprintCompiler,
                scriptRepository,
                objectMapper,
                memory,
                mock(AgentStateSessionService.class), mock(ProjectRevisionService.class), mock(StoryboardShotRepository.class),
                mock(CreativeRunBudgetService.class), mock(ProjectAssetService.class));
        StartCreativeRunCommand command = StartCreativeRunCommand.manual(
                11L,
                "request-1",
                21L,
                CreativeOperationType.PARSE_SCRIPT,
                new CreativeResourceReference(CreativeResourceType.SCRIPT, 31L),
                AgentPermissionPolicy.READ_ONLY,
                "解析剧本结构与连续性");

        CreativeRunStartResult result = service.admit(command);

        ArgumentCaptor<CreativeStep> step = ArgumentCaptor.forClass(CreativeStep.class);
        verify(stepRepository).create(step.capture());
        assertThat(result.runId()).isEqualTo("run-1");
        assertThat(step.getValue().getStepType()).isEqualTo(CreativeStepType.AGENT_INVOCATION);
        assertThat(step.getValue().getBlueprintSnapshotJson()).contains("SCRIPT_PARSER");
        assertThat(step.getValue().getBlueprintFingerprint()).isEqualTo("fingerprint-1");
        assertThat(step.getValue().getStateSessionId()).isEqualTo("state-session-1");
        assertThat(step.getValue().getInputJson()).contains("PARSE_SCRIPT", "解析剧本结构与连续性");
        verify(projectService).requireAccessibleProject(21L, 11L);
        verify(dispatcher).dispatchAsync("step-1", 1L, CreativeOperationType.PARSE_SCRIPT);
        verify(blueprintCompiler).compile(any());
    }

    @Test
    void shouldAdmitCompletedPromptDraftWithoutOutboxDispatchOrModelCompilation() {
        CreativeConversationRepository conversationRepository = mock(CreativeConversationRepository.class);
        CreativeRunRepository runRepository = mock(CreativeRunRepository.class);
        CreativeStepRepository stepRepository = mock(CreativeStepRepository.class);
        CreativeDispatchOutboxRepository outboxRepository = mock(CreativeDispatchOutboxRepository.class);
        CreativeEventService eventService = mock(CreativeEventService.class);
        ProjectService projectService = mock(ProjectService.class);
        CreativeIdentifierGenerator identifierGenerator = mock(CreativeIdentifierGenerator.class);
        CreativeStepDispatcher dispatcher = mock(CreativeStepDispatcher.class);
        AgentBlueprintCompiler blueprintCompiler = mock(AgentBlueprintCompiler.class);
        ObjectMapper objectMapper = new ObjectMapper();
        when(runRepository.findByRequestId(11L, "tr-cached-1")).thenReturn(Optional.empty());
        when(identifierGenerator.nextRunId()).thenReturn("run-cached-1");
        when(identifierGenerator.nextStepId()).thenReturn("step-cached-1");

        RunAdmissionService service = new RunAdmissionService(
                conversationRepository,
                runRepository,
                stepRepository,
                outboxRepository,
                eventService,
                projectService,
                new CreativeRuntimeProperties("engine-v2", "workflow-v2", 1, Duration.ofMinutes(30), Duration.ofHours(4)),
                identifierGenerator,
                dispatcher,
                blueprintCompiler,
                mock(ProjectScriptRepository.class),
                objectMapper,
                mock(CreativeConversationMemory.class),
                mock(AgentStateSessionService.class),
                mock(ProjectRevisionService.class),
                mock(StoryboardShotRepository.class),
                mock(CreativeRunBudgetService.class),
                mock(ProjectAssetService.class));

        StartCreativeRunCommand command = StartCreativeRunCommand.manual(
                11L,
                "tr-cached-1",
                21L,
                CreativeOperationType.GENERATE_PROMPT_DRAFT,
                new CreativeResourceReference(CreativeResourceType.PROJECT, 21L),
                AgentPermissionPolicy.READ_ONLY,
                "{\"mode\":\"TRANSLATE\",\"requestFingerprint\":\"fp-1\"}");
        String outputJson = "{\"content\":\"官方角色正面设定图，纯白无影底。\"}";

        CreativeRunStartResult result = service.admitCompletedPromptDraft(command, outputJson);

        ArgumentCaptor<CreativeRun> runCaptor = ArgumentCaptor.forClass(CreativeRun.class);
        ArgumentCaptor<CreativeStep> stepCaptor = ArgumentCaptor.forClass(CreativeStep.class);
        verify(runRepository).create(runCaptor.capture());
        verify(stepRepository).create(stepCaptor.capture());
        assertThat(result.runId()).isEqualTo("run-cached-1");
        assertThat(result.status()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(runCaptor.getValue().getStatus()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(runCaptor.getValue().getRequestId()).isEqualTo("tr-cached-1");
        assertThat(stepCaptor.getValue().getStatus()).isEqualTo(CreativeStepStatus.COMPLETED);
        assertThat(stepCaptor.getValue().getParentStepId()).isNull();
        assertThat(stepCaptor.getValue().getOutputJson()).isEqualTo(outputJson);
        CreativeRun persistedRun = runCaptor.getValue();
        CreativeStep persistedStep = stepCaptor.getValue();
        var events = inOrder(eventService);
        events.verify(eventService).appendLocked(persistedRun, null, CreativeEventType.RUN_ACCEPTED,
                CreativeEventSources.RUNTIME, null,
                new RunAcceptedEventPayload(command.requestId(), command.triggerSource(), command.operationType(), null));
        events.verify(eventService).appendLocked(persistedRun, persistedStep.getStepId(), CreativeEventType.STEP_CREATED,
                CreativeEventSources.RUNTIME, null,
                new StepCreatedEventPayload(persistedStep.getStepId(), persistedStep.getStepType(), persistedStep.getScheduleVersion()));
        events.verify(eventService).appendLocked(persistedRun, persistedStep.getStepId(), CreativeEventType.STEP_COMPLETED,
                CreativeEventSources.RUNTIME, null,
                new StepCompletedEventPayload(persistedStep.getStepId(), persistedStep.getOwnerEpoch()));
        events.verify(eventService).appendLocked(persistedRun, null, CreativeEventType.RUN_COMPLETED,
                CreativeEventSources.RUNTIME, null, null);
        verifyNoInteractions(outboxRepository, dispatcher, blueprintCompiler);

        when(runRepository.findByRequestId(11L, "tr-cached-1")).thenReturn(Optional.of(persistedRun));
        assertThat(service.admitCompletedPromptDraft(command, outputJson)).isEqualTo(result);
        events.verifyNoMoreInteractions();

        // 同 requestId 不同请求体必须返回 409 幂等冲突。
        StartCreativeRunCommand conflicting = StartCreativeRunCommand.manual(
                11L,
                "tr-cached-1",
                21L,
                CreativeOperationType.GENERATE_PROMPT_DRAFT,
                new CreativeResourceReference(CreativeResourceType.PROJECT, 21L),
                AgentPermissionPolicy.READ_ONLY,
                "{\"mode\":\"TRANSLATE\",\"requestFingerprint\":\"fp-different\"}");
        assertThatThrownBy(() -> service.admitCompletedPromptDraft(conflicting, outputJson))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getResponseCode())
                        .isEqualTo(CreativeRuntimeResponseCode.IDEMPOTENCY_KEY_CONFLICT));
    }

    /** 构造测试用剧本解析 Blueprint。 */
    private AgentBlueprint blueprint() {
        return new AgentBlueprint(
                new AgentKernelKey("kernel-1"),
                AgentProfileKey.SCRIPT_PARSER,
                1L,
                null,
                "只读解析剧本",
                Map.of(),
                List.of(),
                AgentPermissionPolicy.READ_ONLY,
                12,
                "fingerprint-1");
    }
}
