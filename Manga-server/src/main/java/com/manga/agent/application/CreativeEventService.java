package com.manga.agent.application;

import org.springframework.transaction.annotation.Propagation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.CreativeRunStopped;
import com.manga.agent.config.CreativeRuntimeProperties;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.domain.CreativeRuntimeMessages;
import com.manga.agent.domain.SystemActor;
import com.manga.agent.event.CreativeEventRedisSignalService;
import com.manga.agent.event.CreativeEventsCommitted;
import com.manga.repository.CreativeMessageProjectionRepository;
import com.manga.agent.event.CreativeEventSources;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.entity.CreativeEvent;
import com.manga.entity.CreativeRun;
import com.manga.repository.CreativeEventRepository;
import com.manga.repository.CreativeRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 以运行级递增序号提交 Creative Event，并在事务提交后发布 Redis 唤醒提示。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CreativeEventService {

    private final CreativeRunRepository runRepository;
    private final CreativeEventRepository eventRepository;
    private final CreativeEventRedisSignalService redisSignalService;
    private final ObjectMapper objectMapper;
    private final CreativeRuntimeProperties runtimeProperties;
    private final AgentStateSessionService stateSessions;
    private final ApplicationEventPublisher publisher;
    private final CreativeMessageProjectionRepository projectionCheckpoints;

    /** 在同一事务内追加由 Creative Runtime 产生的事件。 */
    @Transactional
    public CreativeEvent append(String runId, CreativeEventType eventType, Object payload) {
        return append(runId, null, eventType, CreativeEventSources.RUNTIME, null, payload);
    }

    /** 在同一事务内分配序号、追加事件，并注册提交后的实时唤醒。 */
    @Transactional
    public CreativeEvent append(String runId, String stepId, CreativeEventType eventType,
            String source, String correlationId, Object payload) {
        CreativeRun run = runRepository.lockByRunId(runId);
        if (Objects.isNull(run)) {
            throw new IllegalArgumentException(CreativeRuntimeMessages.RUN_NOT_FOUND);
        }
        return appendLocked(run, stepId, eventType, source, correlationId, payload);
    }

    /** 调用方已经持有 Run 行锁时复用该快照，避免每条正文重复执行同一锁查询。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public CreativeEvent appendLocked(CreativeRun run, String stepId, CreativeEventType eventType,
            String source, String correlationId, Object payload) {
        String runId = run.getRunId();
        long sequence = Objects.isNull(run.getNextSequence()) ? 1L : run.getNextSequence();
        String actor = SystemActor.CREATIVE_RUNTIME.code();
        CreativeEvent event = eventRepository.create(CreativeEvent.builder()
                .runId(runId)
                .stepId(stepId)
                .sequenceNo(sequence)
                .schemaVersion(runtimeProperties.eventSchemaVersion())
                .eventType(eventType)
                .source(source)
                .correlationId(correlationId)
                .payloadJson(write(payload))
                .createdBy(actor)
                .updatedBy(actor)
                .build());
        boolean hasConversation = Objects.nonNull(run.getConversationId());
        run.setNextSequence(sequence + 1L);
        if (!hasConversation) {
            run.setProjectedThroughSequence(sequence);
        }
        if (isTerminal(eventType)) {
            run.setTerminalSequence(sequence);
        }
        run.setUpdatedBy(actor);
        runRepository.update(run);
        if (sequence == 1L && hasConversation) {
            projectionCheckpoints.create(runId, actor);
        }
        if (shouldWakeProjection(hasConversation, eventType)) {
            publisher.publishEvent(new CreativeEventsCommitted(runId, sequence));
        }
        if (eventType == CreativeEventType.RUN_CANCEL_REQUESTED || isTerminal(eventType)) {
            stateSessions.retire(run, eventType != CreativeEventType.RUN_COMPLETED);
            publisher.publishEvent(new CreativeRunStopped(runId));
        }
        publishAfterCommit(runId, sequence);
        return event;
    }

    /**
     * 只在数据库事务成功提交后发布。Redis 发布失败不会回滚事实数据，SSE 会通过 MySQL 补偿查询恢复。
     */
    private void publishAfterCommit(String runId, long sequence) {
        Runnable publish = () -> redisSignalService.publishWakeup(runId, sequence)
                .subscribe(
                        ignored -> { },
                        failure -> log.debug(
                                "Creative event Redis wake-up unavailable; MySQL polling will recover runId={} sequence={} type={}",
                                runId, sequence, failure.getClass().getSimpleName()));
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publish.run();
                }
            });
            return;
        }
        publish.run();
    }

    /** 查询指定序号之后已经提交的事件。 */
    @Transactional(readOnly = true)
    public List<CreativeEvent> findAfter(String runId, long afterSequence) {
        return eventRepository.findAfter(runId, afterSequence);
    }

    /** 将持久化事件载荷解析为 JSON 树。 */
    public JsonNode payload(CreativeEvent event) {
        try {
            return objectMapper.readTree(event.getPayloadJson());
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(CreativeRuntimeMessages.EVENT_PAYLOAD_CORRUPTED, exception);
        }
    }

    /** 将事件载荷序列化为稳定 JSON 文本。 */
    private String write(Object payload) {
        try {
            return objectMapper.writeValueAsString(Objects.isNull(payload) ? Map.of() : payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(CreativeRuntimeMessages.EVENT_PAYLOAD_SERIALIZATION_FAILED, exception);
        }
    }

    /** 判断当前事件是否需要唤醒消息投影器；无会话手动任务与不落消息表的思考增量直接跳过以消除行锁争用。 */
    private boolean shouldWakeProjection(boolean hasConversation, CreativeEventType eventType) {
        return hasConversation && eventType != CreativeEventType.REASONING_DELTA;
    }

    /** 判断事件是否结束 Run 的事件流。 */
    private boolean isTerminal(CreativeEventType eventType) {
        return eventType == CreativeEventType.RUN_COMPLETED
                || eventType == CreativeEventType.RUN_FAILED
                || eventType == CreativeEventType.RUN_CANCELLED;
    }
}
