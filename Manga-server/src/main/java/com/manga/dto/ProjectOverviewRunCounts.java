package com.manga.dto;

/** 用户在项目内的进行中及等待运行数。 */
public record ProjectOverviewRunCounts(
        /** 排队中、执行中及取消待处理的运行数。 */
        int activeCount,
        /** 等待审批、外部作业或子任务的运行数。 */
        int waitingCount
) {
}
