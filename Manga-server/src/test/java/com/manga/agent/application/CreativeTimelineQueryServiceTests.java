package com.manga.agent.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.blueprint.AgentBlueprintCodec;
import com.manga.agent.domain.CreativeEventType;
import com.manga.entity.CreativeEvent;
import com.manga.entity.CreativeRun;
import com.manga.repository.CreativeEventRepository;
import com.manga.repository.CreativeGraphRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 验证时间线大页拉取上限与空页短路，避免恢复任务上下文时触发多次远程查库。 */
class CreativeTimelineQueryServiceTests {

    @Test
    void skipsGraphAndStepQueriesWhenTimelinePageIsEmpty() {
        var runs = mock(CreativeRunRepository.class);
        var steps = mock(CreativeStepRepository.class);
        var events = mock(CreativeEventRepository.class);
        var blueprints = mock(AgentBlueprintCodec.class);
        var graph = mock(CreativeGraphRepository.class);
        var service = new CreativeTimelineQueryService(runs, steps, events, blueprints, new ObjectMapper(), graph);

        when(runs.findOwned("run-empty", 7L)).thenReturn(Optional.of(
                CreativeRun.builder().runId("run-empty").userId(7L).nextSequence(11L).build()));
        when(events.findBatchAfter("run-empty", 10L, 2001)).thenReturn(List.of());

        var page = service.find("run-empty", 7L, 10L, 5000);

        assertThat(page.items()).isEmpty();
        assertThat(page.throughSequence()).isEqualTo(10L);
        assertThat(page.hasMore()).isFalse();
        verify(events).findBatchAfter("run-empty", 10L, 2001);
        verifyNoInteractions(graph, steps, blueprints);
    }

    @Test
    void allowsLargePageSizeUpTo2000ToRestoreLongRunsInSingleRoundTrip() {
        var runs = mock(CreativeRunRepository.class);
        var steps = mock(CreativeStepRepository.class);
        var events = mock(CreativeEventRepository.class);
        var blueprints = mock(AgentBlueprintCodec.class);
        var graph = mock(CreativeGraphRepository.class);
        var service = new CreativeTimelineQueryService(runs, steps, events, blueprints, new ObjectMapper(), graph);

        when(runs.findOwned("run-long", 7L)).thenReturn(Optional.of(
                CreativeRun.builder().runId("run-long").userId(7L).nextSequence(3L).build()));
        when(events.findBatchAfter("run-long", 0L, 1501)).thenReturn(List.of(
                CreativeEvent.builder()
                        .runId("run-long").stepId("step-1").sequenceNo(1L)
                        .eventType(CreativeEventType.CONTENT_DELTA)
                        .payloadJson("{\"delta\":\"hello\"}")
                        .createdAt(LocalDateTime.now())
                        .build()));
        when(graph.plans("run-long")).thenReturn(List.of());
        when(steps.findByRunId("run-long")).thenReturn(List.of());

        var page = service.find("run-long", 7L, 0L, 1500);

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().getFirst().resultSummary()).isEqualTo("hello");
        assertThat(page.throughSequence()).isEqualTo(1L);
        assertThat(page.hasMore()).isFalse();
        verify(events).findBatchAfter("run-long", 0L, 1501);
    }
}
