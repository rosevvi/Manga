package com.manga.dto;

import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunStatus;
import lombok.Builder;

import java.time.LocalDateTime;

/** 概览侧栏可一键定位到任务中心的运行条目。 */
@Builder
public record ProjectOverviewRunResponse(
        /** 创作运行标识。 */
        String runId,
        /** 来源会话标识，手动触发的运行可为空。 */
        String conversationId,
        /** 创作运行的业务操作类型。 */
        CreativeOperationType operationType,
        /** 操作目标主键，具体含义由操作类型决定。 */
        Long targetId,
        /** 创作运行当前状态。 */
        CreativeRunStatus status,
        /** 该运行是否存在待审批提案。 */
        boolean hasPendingApproval,
        /** 运行失败原因，未记录错误时为空。 */
        String errorMessage,
        /** 运行创建时间。 */
        LocalDateTime createdAt,
        /** 运行最后更新时间。 */
        LocalDateTime updatedAt
) {
}
