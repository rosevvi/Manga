package com.manga.agent.generation;

import com.manga.agent.domain.CreativeRunStatus;
import com.manga.entity.CreativeRun;
import com.manga.entity.GenerationJob;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.GenerationJobRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 在素材上传间隙与上游生成提交前复核作业取消标志、执行权归属、租约有效期与所属 Run 状态。
 */
@Component
@RequiredArgsConstructor
public class GenerationCancellationChecker {

    private final GenerationJobRepository jobRepository;
    private final CreativeRunRepository runRepository;

    /**
     * 判断当前作业是否已被取消、进入终态或失去有效执行权（与 {@link GenerationJobService} 的租约归属口径保持一致）。
     *
     * @param claimed 当前领取的作业快照
     * @return 应中止后续上传与提交时返回 {@code true}
     */
    @Transactional(readOnly = true)
    public boolean isCancellationRequested(GenerationJob claimed) {
        if (claimed == null) {
            return false;
        }
        if (Boolean.TRUE.equals(claimed.getCancelRequested())) {
            return true;
        }
        if (claimed.getJobId() == null || claimed.getJobId().isBlank()) {
            return false;
        }
        GenerationJob latest = jobRepository.find(claimed.getJobId()).orElse(null);
        if (latest == null || Boolean.TRUE.equals(latest.getCancelRequested())) {
            return true;
        }
        if (hasLostOwnership(latest, claimed, LocalDateTime.now())) {
            return true;
        }
        if (claimed.getRunId() != null && !claimed.getRunId().isBlank()) {
            CreativeRun run = runRepository.findByRunId(claimed.getRunId()).orElse(null);
            if (run != null && (run.getStatus().isTerminal() || run.getStatus() == CreativeRunStatus.CANCEL_REQUESTED)) {
                return true;
            }
        }
        return false;
    }

    /** 校验终态、执行实例、执行代次与租约有效期，与 GenerationJobService.owned() 保持一致。 */
    private static boolean hasLostOwnership(GenerationJob latest, GenerationJob claimed, LocalDateTime now) {
        return latest.getStatus() == null
                || latest.getStatus().isTerminal()
                || latest.getStatus() == GenerationJobStatus.UNKNOWN
                || !Objects.equals(latest.getOwnerInstanceId(), claimed.getOwnerInstanceId())
                || !Objects.equals(latest.getOwnerEpoch(), claimed.getOwnerEpoch())
                || latest.getLeaseUntil() == null
                || !latest.getLeaseUntil().isAfter(now);
    }
}
