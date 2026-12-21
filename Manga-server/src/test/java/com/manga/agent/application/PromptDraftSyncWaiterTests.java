package com.manga.agent.application;

import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.service.WorldVisualBibleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证 {@link PromptDraftSyncWaiter} 的预算计算、批量轮询结算、异常隔离以及 {@link WorldVisualBibleOrchestrationService} 委托行为。
 */
@ExtendWith(MockitoExtension.class)
class PromptDraftSyncWaiterTests {

    @Mock
    private PromptDraftService promptDrafts;
    @Mock
    private WorldVisualBibleService worldVisualBibleService;

    @Test
    void computesRemainingBudgetClampedByDeadlineAndSafetyMargin() {
        Instant now = Instant.parse("2026-12-22T00:00:00Z");
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        PromptDraftSyncWaiter waiter = new PromptDraftSyncWaiter(promptDrafts);

        assertThat(waiter.remainingBudget(null, Duration.ofSeconds(30), Duration.ofSeconds(5), fixedClock))
                .isEqualTo(Duration.ofSeconds(30));
        assertThat(waiter.remainingBudget(now.plusSeconds(20), Duration.ofSeconds(30), Duration.ofSeconds(5), fixedClock))
                .isEqualTo(Duration.ofSeconds(15));
        assertThat(waiter.remainingBudget(now.plusSeconds(4), Duration.ofSeconds(30), Duration.ofSeconds(5), fixedClock))
                .isEqualTo(Duration.ZERO);
    }

    @Test
    void settlesPersistedFlagFallbackPersistenceAndIsolatesPerItemErrors() {
        PromptDraftSyncWaiter waiter = new PromptDraftSyncWaiter(promptDrafts);
        when(promptDrafts.find(10L, 1L, "run-1"))
                .thenReturn(new PromptDraftService.Result("run-1", CreativeRunStatus.COMPLETED, "{\"ok\":1}", null, true, null, null));
        when(promptDrafts.find(10L, 1L, "run-2"))
                .thenReturn(new PromptDraftService.Result("run-2", CreativeRunStatus.COMPLETED, "{\"ok\":2}", null, false, "已被手工修改", null));
        when(promptDrafts.find(10L, 1L, "run-3"))
                .thenReturn(new PromptDraftService.Result("run-3", CreativeRunStatus.COMPLETED, "{\"ok\":3}", null, null, null, null));
        when(promptDrafts.find(10L, 1L, "run-4"))
                .thenReturn(new PromptDraftService.Result("run-4", CreativeRunStatus.COMPLETED, "{\"ok\":4}", null, null, null, null));

        AtomicInteger fallbackCalls = new AtomicInteger();
        PromptDraftSyncBatchResult batch = waiter.submitAndAwait(
                10L,
                20L,
                1L,
                List.of(1L, 2L, 3L, 4L, 5L),
                Duration.ofSeconds(5),
                "test-batch",
                target -> {
                    if (target == 5L) {
                        throw new BusinessException(ProjectAssetError.NOT_FOUND, HttpStatus.NOT_FOUND);
                    }
                    return new PromptDraftService.Result("run-" + target, CreativeRunStatus.QUEUED, null, null);
                },
                (target, completed) -> {
                    fallbackCalls.incrementAndGet();
                    if (target == 4L) {
                        throw new DataAccessResourceFailureException("simulated db error after rollback");
                    }
                    return target == 3L;
                },
                0L,
                Clock.systemUTC());

        assertThat(batch.submittedCount()).isEqualTo(4);
        assertThat(batch.succeededCount()).isEqualTo(2);
        assertThat(batch.stillRunningCount()).isZero();
        assertThat(batch.anySucceeded()).isTrue();
        assertThat(fallbackCalls.get()).isEqualTo(2);
    }

    @Test
    void stopsPollingWhenWaitBudgetExpiresAndReportsStillRunningCount() {
        Instant t0 = Instant.parse("2026-12-22T00:00:00Z");
        Clock advancingClock = new Clock() {
            private int calls = 0;

            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return calls++ == 0 ? t0 : t0.plusSeconds(10);
            }
        };
        PromptDraftSyncWaiter waiter = new PromptDraftSyncWaiter(promptDrafts);
        when(promptDrafts.find(10L, 1L, "run-slow"))
                .thenReturn(new PromptDraftService.Result("run-slow", CreativeRunStatus.ACTIVE, null, null));

        PromptDraftSyncBatchResult batch = waiter.submitAndAwait(
                10L,
                20L,
                1L,
                List.of(100L),
                Duration.ofSeconds(5),
                "slow-batch",
                target -> new PromptDraftService.Result("run-slow", CreativeRunStatus.QUEUED, null, null),
                (target, completed) -> true,
                0L,
                advancingClock);

        assertThat(batch.submittedCount()).isEqualTo(1);
        assertThat(batch.succeededCount()).isZero();
        assertThat(batch.stillRunningCount()).isEqualTo(1);
    }

    @Test
    void worldVisualBibleOrchestrationDelegatesToSyncWaiterAndSkipsWhenUnchanged() {
        PromptDraftSyncWaiter waiter = new PromptDraftSyncWaiter(promptDrafts);
        WorldVisualBibleOrchestrationService orchestration = new WorldVisualBibleOrchestrationService(
                promptDrafts, worldVisualBibleService, waiter);

        when(worldVisualBibleService.hasWorldVisualBible(10L)).thenReturn(true);
        assertThat(orchestration.refreshAfterChapterExtraction(10L, 20L, 1L, false, Instant.now().plusSeconds(60), "parent-1"))
                .isFalse();
        verify(promptDrafts, never()).startAutoWorldVisualBible(anyLong(), anyLong(), anyLong(), anyString());

        when(worldVisualBibleService.hasWorldVisualBible(10L)).thenReturn(false);
        when(promptDrafts.startAutoWorldVisualBible(10L, 1L, 20L, "parent-1"))
                .thenReturn(new PromptDraftService.Result("run-wb-1", CreativeRunStatus.QUEUED, null, null));
        when(promptDrafts.find(10L, 1L, "run-wb-1"))
                .thenReturn(new PromptDraftService.Result("run-wb-1", CreativeRunStatus.COMPLETED, "{\"renderingMedium\":\"2D\"}", null, true, null, null));

        assertThat(orchestration.refreshAfterChapterExtraction(10L, 20L, 1L, false, Instant.now().plusSeconds(60), "parent-1"))
                .isTrue();
        verify(worldVisualBibleService, never()).applyRunIfApplicable(anyLong(), anyLong(), anyString());
    }
}
