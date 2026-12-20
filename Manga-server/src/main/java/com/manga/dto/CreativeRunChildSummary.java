package com.manga.dto;

/** 父创作任务下挂子任务的聚合状态统计（避免项目任务列表逐条回查）。 */
public record CreativeRunChildSummary(
        /** 父运行标识。 */
        String parentRunId,
        /** 子任务总数。 */
        int totalCount,
        /** 仍在执行或排队中的子任务数。 */
        int activeCount
) {
}
