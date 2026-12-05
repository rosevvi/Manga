package com.manga.dto;

import lombok.Builder;

import java.util.List;

/** 当前用户在本项目中的进行中任务与待审批提醒。 */
@Builder
public record ProjectOverviewAttentionResponse(
        /** 当前用户排队中、执行中及取消待处理的运行总数。 */
        int activeRunCount,
        /** 当前用户正在等待审批、外部作业或子任务的运行总数。 */
        int waitingRunCount,
        /** 当前用户尚未审批的提案总数，同一运行可包含多个提案。 */
        int pendingApprovalCount,
        /** 当前用户排队中或执行中的剧本导入任务总数。 */
        int activeScriptTaskCount,
        /** 概览展示的待关注运行列表，包含近期失败运行。 */
        List<ProjectOverviewRunResponse> runs,
        /** 概览展示的剧本导入待办，排队中和执行中的任务优先。 */
        List<TaskResponse> scriptTasks
) {
}
