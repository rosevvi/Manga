package com.manga.agent.changeset;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** 持久化恢复命令；Agent 只能解释结果，不能据此自行批准其他提案。 */
public record ApprovalResult(
        /** 已处理提案的稳定标识。 */ String changeSetId,
        /** 审批最终结果，包含拒绝、过期和冲突。 */ ApprovalStatus status,
        /** 审批人的评论或系统结束原因。 */ String comment,
        /** 实际创建或更新的业务主键。 */ List<Long> resourceIds,
        /** 审批后启动的独立任务。 */ String taskRunId,
        /** 决策来源，历史记录和系统终止操作可为空。 */
        @JsonInclude(JsonInclude.Include.NON_NULL) ApprovalSource approvalSource
) {
    /** 现有内容与媒体审批没有独立运行。 */
    public ApprovalResult(String changeSetId, ApprovalStatus status, String comment, List<Long> resourceIds) {
        this(changeSetId, status, comment, resourceIds, null);
    }

    /** 应用提案时先记录业务结果，审批事务补齐决策来源。 */
    public ApprovalResult(String changeSetId, ApprovalStatus status, String comment, List<Long> resourceIds, String taskRunId) {
        this(changeSetId, status, comment, resourceIds, taskRunId, null);
    }
}
