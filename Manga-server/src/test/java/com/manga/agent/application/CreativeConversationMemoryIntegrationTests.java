package com.manga.agent.application;

import com.manga.agent.capability.InMemoryCapabilitySchemaStore;

import com.manga.repository.CreativeMessageProjectionRepository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.CreativeAgentTestSupport;
import com.manga.agent.api.CreativeConversationHistory;
import com.manga.agent.blueprint.AgentBlueprintCompiler;
import com.manga.agent.blueprint.CompiledAgentBlueprint;
import com.manga.agent.config.CreativeMemoryProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunTriggerSource;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.domain.CreativeMemoryConstants;
import com.manga.agent.domain.CreativeMessageRole;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.CreativeToolStatus;
import com.manga.agent.event.ContentDeltaEventPayload;
import com.manga.agent.event.CreativeEventSources;
import com.manga.agent.event.ToolExecutionEventPayload;
import com.manga.agent.execution.AgentCreativeStepExecutor;
import com.manga.agent.execution.ClaimedCreativeStep;
import com.manga.agent.execution.CreativeStepClaimService;
import com.manga.agent.execution.CreativeStepDispatcher;
import com.manga.agent.execution.CreativeStepLifecycleService;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.harness.MangaAgentInvoker;
import com.manga.agent.profile.AgentProfileSelection;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.common.enums.UserRole;
import com.manga.common.exception.BusinessException;
import com.manga.entity.AgentStateSession;
import com.manga.entity.CreativeConversation;
import com.manga.entity.CreativeEvent;
import com.manga.entity.CreativeMessage;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.entity.MangaProject;
import com.manga.mapper.AgentStateSessionMapper;
import com.manga.mapper.CreativeEventMapper;
import com.manga.repository.AgentStateSessionRepository;
import com.manga.repository.CreativeConversationRepository;
import com.manga.repository.CreativeEventRepository;
import com.manga.repository.CreativeMessageRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.MangaAgentStateRepository;
import com.manga.repository.ProjectRepository;
import com.manga.service.TokenService;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.state.AgentState;
import io.agentscope.core.state.AgentStateStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 使用真实事务、Mapper、投影与执行器验收连续对话，仅替换外部模型和自动调度边界。 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:manga_stage3;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "manga.creative.memory.projection-batch-size=2",
        "manga.creative.memory.history-page-size=10",
        "manga.creative.memory.context-max-chars=1024",
        "manga.creative.memory.summary-max-chars=256",
        "manga.creative.memory.recent-messages=2",
        "manga.creative.memory.maintenance-interval=1h"
})
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
@AutoConfigureMockMvc
class CreativeConversationMemoryIntegrationTests {
    /** 测试管理员用户，来自真实初始化器。 */
    private static final long USER_ID = 1L;
    @MockitoBean
    private AgentBlueprintCompiler compiler;
    @MockitoBean
    private MangaAgentInvoker invoker;
    @MockitoBean
    private CreativeStepDispatcher dispatcher;
    /** 本组显式推进投影，重启和损坏事件测试不与异步消费者竞争。 */
    @MockitoBean
    private CreativeProjectionDispatcher projectionDispatcher;
    @Autowired
    private CreativeRuntime runtime;
    @Autowired
    private RunAdmissionService admission;
    @Autowired
    private ProjectRepository projects;
    @Autowired
    private CreativeRunRepository runs;
    @Autowired
    private CreativeStepRepository steps;
    @Autowired
    private CreativeMessageRepository messages;
    @Autowired
    private CreativeEventRepository events;
    @Autowired
    private CreativeEventMapper eventMapper;
    @Autowired
    private CreativeEventService eventService;
    @Autowired
    private CreativeMessageProjector projector;
    @Autowired
    private CreativeConversationService conversations;
    @Autowired
    private CreativeConversationRepository conversationRepository;
    @Autowired
    private CreativeStepClaimService claimService;
    @Autowired
    private AgentCreativeStepExecutor executor;
    @Autowired
    private CreativeStepLifecycleService lifecycle;
    @Autowired
    private AgentStateStore stateStore;
    @Autowired
    private AgentStateSessionService stateSessions;
    @Autowired
    private AgentStateSessionRepository sessionRepository;
    @Autowired
    private AgentStateSessionMapper sessionMapper;
    @Autowired
    private CreativeMemoryProperties memoryProperties;
    @Autowired
    private MangaAgentStateRepository storedStates;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TokenService tokenService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private CreativeMessageProjectionRepository checkpoints;

    /** 投影检查点被慢消费者锁住时，事件追加和历史读取仍可独立完成。 */
    @Test
    void slowProjectionDoesNotBlockJournalOrHistory() throws Exception {
        var started = start(null, "独立投影锁");
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var projection = workers.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                checkpoints.lock(started.runId(), "test:slow-projection");
                locked.countDown(); await(release);
            }));
            assertThat(locked.await(1, TimeUnit.SECONDS)).isTrue();
            try {
                var appended = workers.submit(() -> eventService.append(started.runId(), CreativeEventType.CONTENT_DELTA,
                        new ContentDeltaEventPayload("投影阻塞期间的正文")));
                assertThat(appended.get(2, TimeUnit.SECONDS).getSequenceNo()).isPositive();
                var history = workers.submit(() -> conversations.history(USER_ID, started.conversationId(), null));
                assertThat(history.get(2, TimeUnit.SECONDS).projections()).anySatisfy(watermark -> {
                    assertThat(watermark.runId()).isEqualTo(started.runId());
                    assertThat(watermark.throughSequence()).isGreaterThan(watermark.projectedThroughSequence());
                });
            } finally { release.countDown(); }
            projection.get(2, TimeUnit.SECONDS);
        }
        while (projector.project(started.runId()) > 0) { /* 恢复后从旧水位补齐。 */ }
        assertThat(assistant(started.runId()).getContent()).isEqualTo("投影阻塞期间的正文");
        runtime.cancel(new CancelCreativeRunCommand(started.runId(), USER_ID));
    }

    /** 提供真实 Codec 可验证的 Blueprint 和确定性模型流。 */
    @BeforeEach
    void modelBoundary() {
        when(compiler.compile(any())).thenReturn(CreativeAgentTestSupport.blueprint());
        when(invoker.invokeUntil(any(), any(), any(), any())).thenReturn(Flux.<AgentEvent>just(
                new TextBlockDeltaEvent("reply", "text", "已完成分析")));
    }

    @Test
    void projectChatResumesWithoutClientIdAndProjectsThePreviousAnswerBeforeContinuing() {
        long projectId = project();
        assertThat(conversations.projectConversationId(USER_ID, projectId)).isNull();
        var first = chat(projectId, null, "把主角命名为清和");
        assertThat(conversations.projectConversationId(USER_ID, projectId)).isEqualTo(first.conversationId());
        assertThat(conversations.projectConversationId(USER_ID + 1, projectId)).isNull();
        assertThatThrownBy(() -> chat(projectId, null, "并发提交")).isInstanceOf(BusinessException.class);
        executor.execute(claim(first));
        var next = chat(projectId, null, "主角叫什么？");
        assertThat(next.conversationId()).isEqualTo(first.conversationId());
        assertThat(steps.findByRunId(next.runId()).getFirst().getInputJson()).contains("把主角命名为清和", "已完成分析");
        execute(next);
        assertThat(conversations.list(USER_ID, projectId, null)).hasSize(1);
        assertThat(conversations.history(USER_ID, first.conversationId(), null).messages())
                .filteredOn(message -> message.role() == CreativeMessageRole.USER)
                .extracting(message -> message.content()).containsExactly("把主角命名为清和", "主角叫什么？");
    }

    @Test
    void projectSwitchDoesNotMoveAnUnboundConversationOrMixProjectHistories() {
        var free = start(null, "普通会话私有内容");
        execute(free);
        var otherFree = start(null, "另一段普通会话");
        execute(otherFree);
        assertThat(otherFree.conversationId()).isNotEqualTo(free.conversationId());
        long firstId = project(), secondId = project();
        var first = chat(firstId, free.conversationId(), "进入第一个项目");
        assertThat(first.conversationId()).isNotEqualTo(free.conversationId());
        assertThat(steps.findByRunId(first.runId()).getFirst().getInputJson()).doesNotContain("普通会话私有内容");
        assertThat(conversations.history(USER_ID, free.conversationId(), null).conversation().projectId()).isNull();
        execute(first);
        assertThatThrownBy(() -> chat(secondId, first.conversationId(), "跨项目请求")).isInstanceOf(BusinessException.class);
        assertThat(conversations.projectConversationId(USER_ID, secondId)).isNull();
        var second = chat(secondId, null, "进入第二个项目");
        assertThat(second.conversationId()).isNotEqualTo(first.conversationId());
        execute(second);
        var again = chat(firstId, otherFree.conversationId(), "继续第一个项目");
        assertThat(again.conversationId()).isEqualTo(first.conversationId());
        assertThat(steps.findByRunId(again.runId()).getFirst().getInputJson())
                .contains("进入第一个项目").doesNotContain("另一段普通会话", "进入第二个项目");
        execute(again);
    }

    @Test
    void sandboxChatsDoNotOccupyOrResumeTheProjectConversation() {
        long projectId = project();
        var blueprint = mock(CompiledAgentBlueprint.class, RETURNS_DEEP_STUBS);
        when(blueprint.blueprint().executionPolicy().sandbox()).thenReturn(true);
        when(blueprint.blueprint().fingerprint()).thenReturn("a".repeat(64));
        when(blueprint.snapshotJson()).thenReturn("{}");
        var first = sandbox(projectId, blueprint);
        var second = sandbox(projectId, blueprint);
        assertThat(first.conversationId()).isNotEqualTo(second.conversationId());
        assertThat(conversations.projectConversationId(USER_ID, projectId)).isNull();
        assertThat(conversations.list(USER_ID, projectId, null)).isEmpty();
        assertThatThrownBy(() -> chat(projectId, first.conversationId(), "复用沙箱")).isInstanceOf(BusinessException.class);
        var regular = chat(projectId, null, "正式项目对话");
        execute(regular);
        assertThat(conversations.projectConversationId(USER_ID, projectId)).isEqualTo(regular.conversationId());
        runtime.cancel(new CancelCreativeRunCommand(first.runId(), USER_ID));
        runtime.cancel(new CancelCreativeRunCommand(second.runId(), USER_ID));
    }

    private long project() {
        return projects.create(MangaProject.builder().ownerUserId(USER_ID).name("对话测试-" + UUID.randomUUID())
                .createdBy("test:memory").updatedBy("test:memory").build()).getId();
    }

    private CreativeRunStartResult chat(long projectId, String conversationId, String instruction) {
        return runtime.start(StartCreativeRunCommand.conversation(USER_ID, UUID.randomUUID().toString(),
                conversationId, projectId, instruction));
    }

    private CreativeRunStartResult sandbox(long projectId, CompiledAgentBlueprint blueprint) {
        var selection = new AgentProfileSelection("manga_director", 1L, null, true, "a".repeat(64));
        return admission.admitSandbox(new StartCreativeRunCommand(USER_ID, UUID.randomUUID().toString(),
                CreativeRunTriggerSource.CONVERSATION, CreativeOperationType.ASSISTANT_CHAT, null, projectId, null,
                AgentPermissionPolicy.READ_ONLY, "沙箱测试", selection), blueprint);
    }

    @Test
    void duplicateProjectionAndRebuildPreserveTextToolsAndTerminalStatus() {
        CreativeRunStartResult run = start(null, "请记住角色叫阿青");
        eventService.append(run.runId(), CreativeEventType.TOOL_STARTED,
                new ToolExecutionEventPayload("call-1", "get_project_overview", CreativeToolStatus.RUNNING));
        eventService.append(run.runId(), CreativeEventType.TOOL_COMPLETED,
                new ToolExecutionEventPayload("call-1", "get_project_overview", CreativeToolStatus.SUCCESS));
        execute(run);
        CreativeConversationHistory before = conversations.history(USER_ID, run.conversationId(), null);

        assertThat(projector.project(run.runId())).isZero();
        assertThat(projector.project(run.runId())).isZero();
        conversations.rebuild(USER_ID, run.conversationId());
        CreativeConversationHistory rebuilt = conversations.history(USER_ID, run.conversationId(), null);

        assertThat(rebuilt.messages()).usingRecursiveComparison()
                .ignoringFields("id").isEqualTo(before.messages());
        assertThat(rebuilt.messages()).filteredOn(message -> message.role() == CreativeMessageRole.ASSISTANT)
                .singleElement().satisfies(message -> {
                    assertThat(message.content()).isEqualTo("已完成分析");
                    assertThat(message.status()).isEqualTo(CreativeRunStatus.COMPLETED);
                });
        assertThat(rebuilt.messages()).filteredOn(message -> message.role() == CreativeMessageRole.TOOL)
                .singleElement().satisfies(message -> assertThat(message.toolStatus()).isEqualTo(CreativeToolStatus.SUCCESS));
        assertThat(rebuilt.activeRun()).isNull();
        assertThat(runs.findByRunId(run.runId()).orElseThrow().getProjectedThroughSequence())
                .isEqualTo(runs.findByRunId(run.runId()).orElseThrow().getTerminalSequence());
    }

    @Test
    void projectionFailureRollsBackWholeBatchAndResumesFromCommittedCursor() {
        CreativeRunStartResult started = start(null, "检查投影恢复");
        CreativeRun run = runs.findByRunId(started.runId()).orElseThrow();
        long cursor = run.getProjectedThroughSequence();
        appendRaw(run, cursor + 1L, "{\"delta\":\"A\"}");
        CreativeEvent broken = appendRaw(run, cursor + 2L, "{broken");
        run.setNextSequence(cursor + 3L);
        runs.update(run);

        assertThatThrownBy(() -> projector.project(run.getRunId())).isInstanceOf(IllegalStateException.class);
        assertThat(runs.findByRunId(run.getRunId()).orElseThrow().getProjectedThroughSequence()).isEqualTo(cursor);
        assertThat(assistant(run.getRunId()).getContent()).isEmpty();

        broken.setPayloadJson("{\"delta\":\"B\"}");
        eventMapper.updateById(broken);
        assertThat(projector.project(run.getRunId())).isEqualTo(2);
        assertThat(assistant(run.getRunId()).getContent()).isEqualTo("AB");
        assertThat(projector.project(run.getRunId())).isZero();
    }

    @Test
    void concurrentProjectorsDoNotDuplicateText() throws Exception {
        CreativeRunStartResult started = start(null, "并发消息投影");
        CreativeRun run = runs.findByRunId(started.runId()).orElseThrow();
        appendRaw(run, run.getNextSequence(), "{\"delta\":\"只追加一次\"}");
        run.setNextSequence(run.getNextSequence() + 1L);
        runs.update(run);
        CountDownLatch ready = new CountDownLatch(1);
        try (ExecutorService tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Integer> first = tasks.submit(() -> {
                await(ready);
                return projector.project(run.getRunId());
            });
            Future<Integer> second = tasks.submit(() -> {
                await(ready);
                return projector.project(run.getRunId());
            });
            ready.countDown();
            assertThat(first.get(3, TimeUnit.SECONDS)
                    + second.get(3, TimeUnit.SECONDS)).isEqualTo(1);
        }
        assertThat(assistant(run.getRunId()).getContent()).isEqualTo("只追加一次");
        runtime.cancel(new CancelCreativeRunCommand(run.getRunId(), USER_ID));
    }

    @Test
    void cancellationRevokesLateStateAndNextRunUsesNewGenerationAndCleanContext() throws Exception {
        CreativeRunStartResult first = start(null, "成功轮次中的角色约定");
        execute(first);
        CreativeRunStartResult cancelled = start(first.conversationId(), "取消轮次中的污染标记");
        ClaimedCreativeStep claimed = claim(cancelled);
        eventService.append(cancelled.runId(), CreativeEventType.TOOL_STARTED,
                new ToolExecutionEventPayload("call-cancel", "get_script_structure", CreativeToolStatus.RUNNING));
        stateStore.save("1", claimed.stateSessionId(), "director", state(claimed.stateSessionId(), "old memory"));
        runtime.cancel(new CancelCreativeRunCommand(cancelled.runId(), USER_ID));
        assertThat(conversations.history(USER_ID, first.conversationId(), null).activeRun().runId())
                .isEqualTo(cancelled.runId());

        assertThatThrownBy(() -> stateStore.save("1", claimed.stateSessionId(), "director",
                state(claimed.stateSessionId(), "late memory"))).isInstanceOf(AgentRuntimeException.class);
        assertThatThrownBy(() -> stateStore.saveIfVersion("1", claimed.stateSessionId(), "director",
                state(claimed.stateSessionId(), "late CAS"), 1L)).isInstanceOf(AgentRuntimeException.class);
        assertThatThrownBy(() -> stateStore.save("1", claimed.stateSessionId(), "list",
                List.of(state(claimed.stateSessionId(), "late list")))).isInstanceOf(AgentRuntimeException.class);

        CreativeRunStartResult next = start(first.conversationId(), "继续创作");
        // 新轮已受理后，旧 owner 才确认取消；旧终态不能撤销新轮状态会话或再次推进代次。
        lifecycle.acknowledgeCancellation(claimed);
        while (projector.project(cancelled.runId()) > 0) { /* 旧轮终态在独立消费者提交后收敛工具状态。 */ }
        CreativeRun nextRun = runs.findByRunId(next.runId()).orElseThrow();
        CreativeStep nextStep = steps.findByRunId(next.runId()).getFirst();
        CreativeStepInput input = objectMapper.readValue(nextStep.getInputJson(), CreativeStepInput.class);
        assertThat(nextRun.getStateGeneration()).isEqualTo(2L);
        assertThat(nextStep.getStateSessionId()).isNotEqualTo(claimed.stateSessionId());
        assertThat(input.instruction()).contains("成功轮次中的角色约定", "已完成分析", "继续创作")
                .doesNotContain("取消轮次中的污染标记", "late memory");
        execute(next);
        assertThat(conversations.history(USER_ID, first.conversationId(), null).messages())
                .filteredOn(message -> message.role() == CreativeMessageRole.TOOL)
                .singleElement().satisfies(message -> assertThat(message.toolStatus()).isEqualTo(CreativeToolStatus.INTERRUPTED));
    }

    @Test
    void failedRunDoesNotEnterNextTurnsContext() throws Exception {
        CreativeRunStartResult failed = start(null, "失败轮次污染标记");
        ClaimedCreativeStep claimed = claim(failed);
        lifecycle.appendDelta(claimed, "未完成的错误回答");
        lifecycle.fail(claimed, new AgentRuntimeException(CreativeErrorCode.MODEL_INVOCATION_FAILED, "test failure"));
        CreativeRunStartResult next = start(failed.conversationId(), "新一轮请求");
        String input = objectMapper.readValue(steps.findByRunId(next.runId()).getFirst().getInputJson(),
                CreativeStepInput.class).instruction();
        assertThat(input).isEqualTo("新一轮请求");
        assertThat(runs.findByRunId(next.runId()).orElseThrow().getStateGeneration()).isEqualTo(2L);
        assertThatThrownBy(() -> stateStore.save("1", claimed.stateSessionId(), "director",
                state(claimed.stateSessionId(), "late"))).isInstanceOf(AgentRuntimeException.class);
        execute(next);
    }

    @Test
    void longConversationCompactsAndStillExecutesNextTurn() throws Exception {
        String conversationId = null;
        for (int turn = 0; turn < 8; turn++) {
            CreativeRunStartResult run = start(conversationId, "第" + turn + "轮约定：" + "剧情资料".repeat(120));
            conversationId = run.conversationId();
            execute(run);
        }
        CreativeRunStartResult next = start(conversationId, "压缩后继续推进故事");
        CreativeConversation stored = conversationRepository.findOwned(conversationId, USER_ID).orElseThrow();
        String context = objectMapper.readValue(steps.findByRunId(next.runId()).getFirst().getInputJson(),
                CreativeStepInput.class).instruction();
        assertThat(stored.getMemorySummary()).isNotBlank().hasSizeLessThanOrEqualTo(memoryProperties.summaryMaxChars());
        assertThat(stored.getSummarizedThroughMessageId()).isPositive();
        assertThat(context).contains("压缩后继续推进故事", "ASSISTANT", "<history>")
                .hasSizeLessThan(memoryProperties.contextMaxChars() + 200);
        execute(next);
        assertThat(runs.findByRunId(next.runId()).orElseThrow().getStatus()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(messages.history(conversationId, null, 100)).hasSize(18);
    }

    @Test
    void expiredStateCleanupKeepsEventsAndPreventsSessionResurrection() {
        CreativeRun run = runs.create(CreativeAgentTestSupport.run(USER_ID));
        String sessionId = UUID.randomUUID().toString();
        stateSessions.register(run, sessionId);
        stateStore.save("1", sessionId, "director", state(sessionId, "expired memory"));
        AgentStateSession session = sessionRepository.lock("1", sessionId).orElseThrow();
        session.setExpiresAt(LocalDateTime.now().minusDays(10));
        sessionMapper.updateById(session);
        stateSessions.purge(session, LocalDateTime.now().minusDays(7));

        assertThat(storedStates.exists("1", sessionId)).isFalse();
        assertThat(sessionRepository.lock("1", sessionId)).isEmpty();
        assertThatThrownBy(() -> stateStore.save("1", sessionId, "director", state(sessionId, "resurrect")))
                .isInstanceOf(AgentRuntimeException.class);
        assertThat(runs.findByRunId(run.getRunId())).isPresent();
    }

    @Test
    void historyChecksOwnershipAndRebuildRejectsActiveRun() {
        CreativeRunStartResult run = start(null, "私有会话");
        assertThatThrownBy(() -> conversations.history(USER_ID + 999L, run.conversationId(), null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> conversations.rebuild(USER_ID, run.conversationId()))
                .isInstanceOf(BusinessException.class);
        runtime.cancel(new CancelCreativeRunCommand(run.runId(), USER_ID));
    }

    @Test
    void cancellationWaitsForInFlightStateWriteAndThenRejectsAllLateWrites() throws Exception {
        CreativeRunStartResult started = start(null, "并发状态隔离");
        String sessionId = steps.findByRunId(started.runId()).getFirst().getStateSessionId();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);
        try (ExecutorService tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?> writer = tasks.submit(() -> transaction.executeWithoutResult(status -> {
                stateStore.save("1", sessionId, "director", state(sessionId, "before cancellation"));
                locked.countDown();
                await(release);
            }));
            try {
                assertThat(locked.await(2, TimeUnit.SECONDS)).isTrue();
                Future<?> cancellation = tasks.submit(
                        () -> runtime.cancel(new CancelCreativeRunCommand(started.runId(), USER_ID)));
                assertThatThrownBy(() -> cancellation.get(100, TimeUnit.MILLISECONDS))
                        .isInstanceOf(TimeoutException.class);
                release.countDown();
                writer.get(3, TimeUnit.SECONDS);
                cancellation.get(3, TimeUnit.SECONDS);
                assertThatThrownBy(() -> stateStore.save("1", sessionId, "director", state(sessionId, "late")))
                        .isInstanceOf(AgentRuntimeException.class);
            } finally { release.countDown(); }
        }
    }

    @Test
    void projectTimelinePagesWholeTurnsAndNeverMixesProjectsOrUsers() throws Exception {
        long projectId = project();
        String token = tokenService.issue(USER_ID, "admin", "Administrator", Set.of(UserRole.ADMIN), null, false).accessToken();
        String path = "/api/v1/projects/" + projectId + "/assistant/timeline";
        mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        var first = chat(projectId, null, "主角的身份");
        mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.activeRun.runId").value(first.runId()))
                .andExpect(jsonPath("$.data.conversationId").value(first.conversationId()));
        execute(first);
        execute(chat(project(), null, "另一个项目"));
        for (int i = 1; i <= 10; i++) execute(chat(projectId, null, "继续第" + i + "轮"));
        var page = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(10))
                .andExpect(jsonPath("$.data.items[0].content").value("继续第1轮"))
                .andExpect(jsonPath("$.data.items[9].content").value("继续第10轮"))
                .andExpect(jsonPath("$.data.items[9].stages").isArray())
                .andExpect(jsonPath("$.data.items[9].answer").value("已完成分析"))
                .andReturn().getResponse().getContentAsByteArray();
        String cursor = objectMapper.readTree(page).path("data").path("nextBeforeId").asText();
        mockMvc.perform(get(path).param("beforeId", cursor).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].content").value("主角的身份"))
                .andExpect(jsonPath("$.data.nextBeforeId").doesNotExist());
        String other = tokenService.issue(USER_ID + 1, "other", "Other", Set.of(UserRole.ADMIN), null, false).accessToken();
        mockMvc.perform(get(path).header("Authorization", "Bearer " + other)).andExpect(status().is4xxClientError());
    }

    @Test
    void historyHttpEndpointRestoresSameMessagesAndChecksOwnership() throws Exception {
        CreativeRunStartResult run = start(null, "服务端历史恢复");
        execute(run);
        String token = tokenService.issue(USER_ID, "admin", "Administrator",
                Set.of(UserRole.ADMIN), null, false).accessToken();
        String path = "/api/v1/creative-conversations/" + run.conversationId() + "/messages";
        mockMvc.perform(get(path)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages[0].content")
                        .value("服务端历史恢复"))
                .andExpect(jsonPath("$.data.messages[1].content")
                        .value("已完成分析"));
        String first = mockMvc.perform(get(path)
                        .header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString();
        String second = mockMvc.perform(get(path)
                        .header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(second).get("data")).isEqualTo(objectMapper.readTree(first).get("data"));
        mockMvc.perform(get(path))
                .andExpect(status().isUnauthorized());
        String otherToken = tokenService.issue(USER_ID + 100L, "another-user", "Another User",
                Set.of(UserRole.ADMIN), null, false).accessToken();
        mockMvc.perform(get(path)
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isForbidden());
    }

    /** 等待测试事务释放锁，超时或中断都立即失败，避免无界挂起。 */
    private void await(CountDownLatch latch) {
        try { assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue(); }
        catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Test state writer interrupted", exception);
        }
    }

    /** 创建实际受理事务；测试调度替身避免与手动领取竞争。 */
    private CreativeRunStartResult start(String conversationId, String instruction) {
        var result = runtime.start(StartCreativeRunCommand.conversation(USER_ID,
                UUID.randomUUID().toString(), conversationId, null, instruction));
        while (projector.project(result.runId()) > 0) { /* 等待已受理事件的显式投影水位。 */ }
        return result;
    }

    /** 使用真实数据库领取 Step。 */
    private ClaimedCreativeStep claim(CreativeRunStartResult run) {
        CreativeStep step = steps.findByRunId(run.runId()).getFirst();
        return claimService.claim(step.getStepId(), step.getScheduleVersion()).orElseThrow();
    }

    /** 执行真实 Agent Step、事件投影和 Run 聚合。 */
    private void execute(CreativeRunStartResult run) {
        executor.execute(claim(run));
        while (projector.project(run.runId()) > 0) { /* 验证最终一致后的业务内容。 */ }
    }

    /** 查询当前助手正文，供投影事务回滚断言使用。 */
    private CreativeMessage assistant(String runId) {
        return messages.find(CreativeMessageProjector.projectionKey(runId, CreativeMemoryConstants.ASSISTANT_KEY)).orElseThrow();
    }

    /** 绕过投影写入事实，模拟进程中断或存在损坏事件后的恢复。 */
    private CreativeEvent appendRaw(CreativeRun run, long sequence, String payload) {
        return events.create(CreativeEvent.builder().runId(run.getRunId()).sequenceNo(sequence).schemaVersion(1)
                .eventType(CreativeEventType.CONTENT_DELTA).source(CreativeEventSources.AGENT_SCOPE)
                .payloadJson(payload).createdBy("test:projection").updatedBy("test:projection").build());
    }

    /** 创建可序列化的内部 Agent 状态。 */
    private AgentState state(String sessionId, String summary) {
        return AgentState.builder().userId("1").sessionId(sessionId).summary(summary).build();
    }
}
