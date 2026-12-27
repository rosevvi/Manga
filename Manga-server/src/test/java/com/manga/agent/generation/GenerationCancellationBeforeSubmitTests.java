package com.manga.agent.generation;

import com.manga.agent.domain.CreativeRunStatus;
import com.manga.entity.CreativeRun;
import com.manga.entity.GenerationJob;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.GenerationJobRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GenerationCancellationBeforeSubmitTests {

    /** 验证取消探测器能识别取消标志、租约代次漂移、实例归属变化、租约过期以及所属 Run 取消。 */
    @Test
    void cancellationCheckerDetectsJobCancelEpochDriftAndRunCancellation() {
        GenerationJobRepository jobRepo = mock(GenerationJobRepository.class);
        CreativeRunRepository runRepo = mock(CreativeRunRepository.class);
        GenerationCancellationChecker checker = new GenerationCancellationChecker(jobRepo, runRepo);

        LocalDateTime validLease = LocalDateTime.now().plusMinutes(5);
        GenerationJob claimed = GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").ownerInstanceId("worker-1").ownerEpoch(3L)
                .leaseUntil(validLease).cancelRequested(false).build();

        // 1. 作业、租约与 Run 均正常
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(3L).leaseUntil(validLease).cancelRequested(false).build()));
        when(runRepo.findByRunId("run-probe")).thenReturn(Optional.of(CreativeRun.builder()
                .runId("run-probe").status(CreativeRunStatus.WAITING).build()));
        assertThat(checker.isCancellationRequested(claimed)).isFalse();

        // 2. Run 被取消
        when(runRepo.findByRunId("run-probe")).thenReturn(Optional.of(CreativeRun.builder()
                .runId("run-probe").status(CreativeRunStatus.CANCEL_REQUESTED).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();

        // 3. ownerEpoch 已漂移
        when(runRepo.findByRunId("run-probe")).thenReturn(Optional.of(CreativeRun.builder()
                .runId("run-probe").status(CreativeRunStatus.WAITING).build()));
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(4L).leaseUntil(validLease).cancelRequested(false).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();

        // 4. 执行实例归属已变更为其他实例
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-2").ownerEpoch(3L).leaseUntil(validLease).cancelRequested(false).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();

        // 5. leaseUntil 已过期
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(3L).leaseUntil(LocalDateTime.now().minusSeconds(1))
                .cancelRequested(false).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();

        // 6. leaseUntil 为空
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(3L).leaseUntil(null).cancelRequested(false).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();
    }
}
