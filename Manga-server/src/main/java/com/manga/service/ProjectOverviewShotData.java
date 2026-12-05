package com.manga.service;

import com.manga.entity.StoryboardShot;

import java.util.Map;

/** 保存概览的项目及章节分镜进度和画廊定位数据。 */
record ProjectOverviewShotData(
        /** 以镜头主键索引的分镜，用于定位生成产物。 */
        Map<Long, StoryboardShot> byId,
        /** 以章节主键索引的分镜进度。 */
        Map<Long, ProjectOverviewShotProgress> byChapter,
        /** 项目全部分镜的汇总进度。 */
        ProjectOverviewShotProgress total,
        /** 未归入当前剧本任何章节的镜头数。 */
        int unassignedCount
) {
}
