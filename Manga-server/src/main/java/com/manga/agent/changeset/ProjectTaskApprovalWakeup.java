package com.manga.agent.changeset;

import com.manga.agent.config.CreativeExecutionProperties;
import com.manga.repository.CreativeChangeSetRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 子运行落库后推动对话回合恢复，丢失信号时按持久化关联补偿。 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ProjectTaskApprovalWakeup {
    private final CreativeChangeSetRepository proposals;
    private final ChangeSetApprovalService service;
    private final CreativeExecutionProperties properties;

    /** 等待子任务终态提交后再恢复父回合，取消请求尚未结束时不会推进。 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void settled(CreativeRunStopped signal) {
        try {
            resumeReady(signal.runId());
        } catch (RuntimeException failure) {
            log.warn("Creative task approval wake-up deferred taskRunId={}", signal.runId(), failure);
        }
    }

    /** 每轮只扫描有限的可恢复提案，不占用正在等待子任务的执行器。 */
    public void reconcile() {
        resumeReady(null);
    }

    private void resumeReady(String taskRunId) {
        for (String proposalId : proposals.findReadyProjectTaskApprovals(taskRunId, properties.batchSize())) {
            try {
                service.resumeAfterProjectTask(proposalId);
            } catch (RuntimeException failure) {
                log.warn("Creative task approval resumption deferred changeSetId={}", proposalId, failure);
            }
        }
    }
}
