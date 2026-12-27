package com.manga.dto;

import lombok.Builder;

/** 剧本与资产概览。 */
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
        /** 项目资产总数，跨章节复用的资产只计一次。 */
        int totalAssetCount,
        /** 角色资产数。 */
        int characterCount,
        /** 场景资产数。 */
        int sceneAssetCount,
        /** 道具资产数。 */
        int propCount,
        /** 已有图片预览的资产数。 */
        int assetReadyCount
) {
}
