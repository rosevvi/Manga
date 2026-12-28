package com.manga.dto;

import com.manga.common.enums.ProjectWorkflowStage;
import lombok.Builder;

import java.util.List;

/** 返回项目概览所需的制片进度、全剧视觉资产、章节推进、待办任务。 */
@Builder
public record ProjectOverviewResponse(
        /** 项目详情。 */
        ProjectResponse project,
        /** 当前推荐的创作阶段。 */
        ProjectWorkflowStage workflowStage,
        /** 项目画风摘要，未设置画风时为空。 */
        ProjectOverviewStyleResponse artStyle,
        /** 项目级剧本和资产统计。 */
        ProjectOverviewPipelineResponse pipeline,
        /** 只统计当前制作版本对应的分镜与导演脚本。 */
        BoardProgress boards,
        /** 跨章节共用的视觉资产库。 */
        ProjectOverviewAssetsResponse assets,
        /** 按剧本顺序排列的章节进度。 */
        List<ProjectOverviewChapterResponse> chapters,
        /** 当前用户在本项目中的待办摘要。 */
        ProjectOverviewAttentionResponse attention
) {
}
