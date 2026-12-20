package com.manga.agent.generation;

import com.manga.agent.domain.SystemActor;
import com.manga.repository.GenerationCallbackRepository;
import com.manga.repository.GenerationJobRepository;
import com.manga.service.MediaStorageService;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 验证媒体作业释放并发槽位后立即唤醒同供应商下被延后的待提交作业。 */
class GenerationJobWorkerWakeupTests {

    /** 收到槽位释放信号后，应唤醒同供应商延后作业并立即投递执行。 */
    @Test
    void shouldWakeAndDispatchDeferredPendingJobsWhenCapacityFreed() {
        GenerationJobService lifecycle = mock(GenerationJobService.class);
        GenerationJobRepository jobs = mock(GenerationJobRepository.class);
        GenerationProviderRegistry providers = mock(GenerationProviderRegistry.class);
        MediaStorageService storage = mock(MediaStorageService.class);
        GenerationCallbackRepository inbox = mock(GenerationCallbackRepository.class);
        GenerationCallbackService callbacks = mock(GenerationCallbackService.class);
        Executor directExecutor = Runnable::run;
        GenerationProperties properties = new GenerationProperties(
                8, 40, 20, 8, 6,
                Duration.ofMinutes(20), Duration.ofSeconds(10),
                Duration.ofMinutes(5), Duration.ofHours(24),
                Duration.ofSeconds(15), 20971520, Duration.ofMinutes(5),
                "", Duration.ofMinutes(5));
        when(jobs.wakeDeferredPending(
                eq(GenerationProviderKey.AGNES),
                any(LocalDateTime.class),
                eq(20),
                eq(SystemActor.CREATIVE_RUNTIME.code())))
                .thenReturn(List.of("job-deferred-1", "job-deferred-2"));

        GenerationJobWorker worker = new GenerationJobWorker(
                lifecycle, jobs, providers, properties, storage, directExecutor, inbox, callbacks);
        worker.capacityFreed(new GenerationCapacityFreedSignal(GenerationProviderKey.AGNES));

        verify(lifecycle).claim("job-deferred-1");
        verify(lifecycle).claim("job-deferred-2");
    }

    /** 空信号或缺失供应商标识时应安全跳过，不触发无效查询。 */
    @Test
    void shouldIgnoreNullCapacityFreedSignal() {
        GenerationJobService lifecycle = mock(GenerationJobService.class);
        GenerationJobRepository jobs = mock(GenerationJobRepository.class);
        GenerationProperties properties = mock(GenerationProperties.class);
        GenerationJobWorker worker = new GenerationJobWorker(
                lifecycle, jobs, mock(GenerationProviderRegistry.class), properties,
                mock(MediaStorageService.class), Runnable::run,
                mock(GenerationCallbackRepository.class), mock(GenerationCallbackService.class));

        worker.capacityFreed(null);
        worker.capacityFreed(new GenerationCapacityFreedSignal(null));

        verifyNoInteractions(jobs, lifecycle);
    }
}
