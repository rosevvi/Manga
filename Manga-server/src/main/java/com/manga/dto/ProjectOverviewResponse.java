package com.manga.dto;

import com.manga.agent.api.ProjectScriptAnalysis;
import com.manga.common.enums.ProjectWorkflowStage;
import lombok.Builder;

import java.util.List;

/** 返回项目概览所需的制片进度、全剧视觉资产、章节推进、待办任务与产出画廊。 */
@Builder
public record ProjectOverviewResponse(
        /** 项目详情。 */
        ProjectResponse project,
        /** 当前推荐的创作阶段。 */
        ProjectWorkflowStage workflowStage,
        /** 项目画风摘要，未设置画风时为空。 */
        ProjectOverviewStyleResponse artStyle,
        /** 项目级剧本、资产和分镜统计。 */
        ProjectOverviewPipelineResponse pipeline,
        /** 跨章节共用的视觉资产库。 */
        ProjectOverviewAssetsResponse assets,
        /** 按剧本顺序排列的章节进度。 */
        List<ProjectOverviewChapterResponse> chapters,
        /** 当前用户在本项目中的待办摘要。 */
        ProjectOverviewAttentionResponse attention,
        /** 当前用户的剧本分析进度和最近报告。 */
        ProjectScriptAnalysis scriptAnalysis,
        /** 当前用户在本项目中的最近已发布生成产物。 */
        List<ProjectOverviewOutputResponse> recentOutputs
) {
}
