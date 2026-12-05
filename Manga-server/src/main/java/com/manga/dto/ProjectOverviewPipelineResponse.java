package com.manga.dto;

import lombok.Builder;

/** 四阶段漫剧制片管线核心指标。 */
@Builder
public record ProjectOverviewPipelineResponse(
        /** 项目是否已创建剧本。 */
        boolean hasScript,
        /** 剧本主键，尚未创建剧本时为空。 */
        Long scriptId,
        /** 剧本标题。 */
        String scriptTitle,
        /** 剧本梗概。 */
        String scriptSynopsis,
        /** 剧本结构化解析状态。 */
        String scriptParseStatus,
        /** 剧本章节总数。 */
        int chapterCount,
        /** 各章节原文的字符数之和。 */
        long totalWordCount,
        /** 剧本中已登记的场景总数。 */
        int sceneCount,
        /** 当前用户是否已有剧本分析报告。 */
        boolean scriptAnalyzed,
        /** 项目资产总数，跨章节复用的资产只计一次。 */
        int totalAssetCount,
        /** 角色资产数。 */
        int characterCount,
        /** 场景资产数。 */
        int sceneAssetCount,
        /** 道具资产数。 */
        int propCount,
        /** 已有图片预览的资产数。 */
        int assetReadyCount,
        /** 分镜镜头总数，包含未归入当前剧本章节的镜头。 */
        int shotCount,
        /** 未关联当前剧本章节的镜头数。 */
        int unassignedShotCount,
        /** 所有镜头的时长之和，单位为秒。 */
        int totalDurationSeconds,
        /** 已设置画面图片的镜头数。 */
        int shotWithImageCount,
        /** 状态为 READY 或 COMPLETED 的镜头数。 */
        int shotReadyCount,
        /** 状态为 COMPLETED 的镜头数。 */
        int shotCompletedCount,
        /** 当前用户已有成功发布视频的镜头数。 */
        int shotWithVideoCount
) {
}
