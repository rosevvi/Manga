package com.manga.agent.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunStatus;

import java.time.LocalDateTime;
import java.util.List;

/** 项目手动生成任务分页，活动任务单独返回，避免历史分页隐藏待审批任务。 */
public record CreativeManualRunPage(
        /** 当前页任务，按受理主键倒序。 */ List<Item> items,
        /** 更早任务游标；没有更多数据时为空。 */ Long nextBeforeId,
        /** 最新未结束任务，不受当前分页范围影响。 */ Item activeRun
) {
    /** 手动任务公开摘要，不包含模型配置或内部状态。 */
    public record Item(
            /** 数据库分页主键。 */ Long id,
            /** 稳定运行标识。 */ String runId,
            /** 业务操作类型。 */ CreativeOperationType operationType,
            /** 可选目标主键。 */ Long targetId,
            /** 当前状态。 */ CreativeRunStatus status,
            /** 受理时间。 */ LocalDateTime createdAt,
            /** 所属项目，用于任务中心跨项目定位。 */ Long projectId,
            /** 可选可读目标名称（如资产名或镜头名）。 */
            @JsonInclude(JsonInclude.Include.NON_NULL) String targetLabel,
            /** 挂在该父任务下的子任务总数（无子任务时为 null）。 */
            @JsonInclude(JsonInclude.Include.NON_NULL) Integer childRunCount,
            /** 仍在运行中的子任务数（无活动子任务时为 null）。 */
            @JsonInclude(JsonInclude.Include.NON_NULL) Integer activeChildRunCount
    ) {
        /** 兼容未携带目标标签和子任务数的旧构造。 */
        public Item(Long id, String runId, CreativeOperationType operationType, Long targetId,
                CreativeRunStatus status, LocalDateTime createdAt, Long projectId) {
            this(id, runId, operationType, targetId, status, createdAt, projectId, null, null, null);
        }
    }
}
