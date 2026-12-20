package com.manga.agent.application;

import com.manga.repository.CreativeMessageProjectionRepository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.config.CreativeRuntimeProperties;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.event.CreativeEventsCommitted;
import com.manga.agent.event.CreativeEventRedisSignalService;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.entity.CreativeEvent;
import com.manga.entity.CreativeRun;
import com.manga.repository.CreativeEventRepository;
import com.manga.repository.CreativeRunRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 验证事件事实提交和 Redis 唤醒之间的事务边界。 */
class CreativeEventServiceTests {

    @AfterEach
    void clearTransactionState() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void shouldPublishRedisWakeupOnlyAfterTransactionCommit() {
        CreativeRunRepository runRepository = mock(CreativeRunRepository.class);
        CreativeEventRepository eventRepository = mock(CreativeEventRepository.class);
        CreativeEventRedisSignalService signals = mock(CreativeEventRedisSignalService.class);
        CreativeRun run = CreativeRun.builder().runId("run-test").nextSequence(7L).build();
        when(runRepository.lockByRunId("run-test")).thenReturn(run);
        when(eventRepository.create(any(CreativeEvent.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(signals.publishWakeup("run-test", 7L)).thenReturn(Mono.empty());
        CreativeEventService service = new CreativeEventService(
                runRepository,
                eventRepository,
                signals,
                new ObjectMapper(),
                new CreativeRuntimeProperties("durable-v1", "v1", 1, Duration.ofMinutes(30), Duration.ofHours(4)),
                mock(AgentStateSessionService.class), mock(ApplicationEventPublisher.class),
                mock(CreativeMessageProjectionRepository.class));
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();

        service.append("run-test", CreativeEventType.RUN_ACCEPTED, Map.of("accepted", true));

        verify(signals, never()).publishWakeup("run-test", 7L);
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);
        verify(signals).publishWakeup("run-test", 7L);
        verify(runRepository).update(run);
    }

    /** 无会话手动任务应在事件事务内直接同步推进投影水位，不创建检查点也不唤醒消息投影器。 */
    @Test
    void shouldAdvanceProjectionCursorInlineAndSkipProjectorForManualRun() {
        CreativeRunRepository runRepository = mock(CreativeRunRepository.class);
        CreativeEventRepository eventRepository = mock(CreativeEventRepository.class);
        CreativeEventRedisSignalService signals = mock(CreativeEventRedisSignalService.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        CreativeMessageProjectionRepository checkpoints = mock(CreativeMessageProjectionRepository.class);
        CreativeRun run = CreativeRun.builder().runId("run-manual").conversationId(null).nextSequence(1L).build();
        when(runRepository.lockByRunId("run-manual")).thenReturn(run);
        when(eventRepository.create(any(CreativeEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(signals.publishWakeup("run-manual", 1L)).thenReturn(Mono.empty());
        CreativeEventService service = new CreativeEventService(
                runRepository, eventRepository, signals, new ObjectMapper(),
                new CreativeRuntimeProperties("durable-v1", "v1", 1, Duration.ofMinutes(30), Duration.ofHours(4)),
                mock(AgentStateSessionService.class), publisher, checkpoints);

        service.append("run-manual", CreativeEventType.REASONING_DELTA, Map.of("delta", "思考中"));

        assertThat(run.getProjectedThroughSequence()).isEqualTo(1L);
        verify(checkpoints, never()).create(anyString(), anyString());
        verify(publisher, never()).publishEvent(any(CreativeEventsCommitted.class));
    }

    /** 有会话运行中，思考增量不唤醒投影器，正文增量则正常唤醒消息投影器。 */
    @Test
    void shouldSkipProjectionWakeupForReasoningDeltaButWakeForContentDeltaInConversationRun() {
        CreativeRunRepository runRepository = mock(CreativeRunRepository.class);
        CreativeEventRepository eventRepository = mock(CreativeEventRepository.class);
        CreativeEventRedisSignalService signals = mock(CreativeEventRedisSignalService.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        CreativeMessageProjectionRepository checkpoints = mock(CreativeMessageProjectionRepository.class);
        CreativeRun run = CreativeRun.builder()
                .runId("run-conv")
                .conversationId("conv-1")
                .nextSequence(2L)
                .projectedThroughSequence(1L)
                .build();
        when(runRepository.lockByRunId("run-conv")).thenReturn(run);
        when(eventRepository.create(any(CreativeEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(signals.publishWakeup("run-conv", 2L)).thenReturn(Mono.empty());
        when(signals.publishWakeup("run-conv", 3L)).thenReturn(Mono.empty());
        CreativeEventService service = new CreativeEventService(
                runRepository, eventRepository, signals, new ObjectMapper(),
                new CreativeRuntimeProperties("durable-v1", "v1", 1, Duration.ofMinutes(30), Duration.ofHours(4)),
                mock(AgentStateSessionService.class), publisher, checkpoints);

        service.append("run-conv", CreativeEventType.REASONING_DELTA, Map.of("delta", "分析片段"));
        verify(publisher, never()).publishEvent(any(CreativeEventsCommitted.class));

        service.append("run-conv", CreativeEventType.CONTENT_DELTA, Map.of("delta", "正式回答"));
        verify(publisher).publishEvent(new CreativeEventsCommitted("run-conv", 3L));
    }
}
