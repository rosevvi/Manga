package com.manga.dto;

import com.manga.common.enums.ScriptChapterParseStatus;
import lombok.Builder;

import java.time.LocalDateTime;

/** 按章节聚合的剧本与资产推进状态。 */
@Builder
public record ProjectOverviewChapterResponse(
        /** 剧本章节主键。 */
        long id,
        /** 按剧本顺序从 1 开始的章节编号。 */
        int chapterNumber,
        /** 章节标题。 */
        String title,
        /** 章节梗概。 */
        String synopsis,
        /** 章节原文的结构化解析状态。 */
        ScriptChapterParseStatus parseStatus,
        /** 章节原文字符数。 */
        int wordCount,
        /** 本章已登记的剧本场景数。 */
        int sceneCount,
        /** 本章引用的项目资产数。 */
        int assetCount,
        /** 本章引用且已有图片预览的资产数。 */
        int assetReadyCount,
        /** 章节的最后更新时间。 */
        LocalDateTime updatedAt
) {
}
