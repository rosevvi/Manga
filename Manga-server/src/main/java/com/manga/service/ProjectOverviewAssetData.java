package com.manga.service;

import com.manga.dto.ProjectOverviewAssetResponse;
import com.manga.dto.ProjectOverviewAssetsResponse;
import com.manga.entity.AssetVisual;

import java.util.Map;
import java.util.Set;

/** 保存概览的资产汇总和章节、视觉项定位数据。 */
record ProjectOverviewAssetData(
        /** 项目级资产汇总。 */
        ProjectOverviewAssetsResponse summary,
        /** 以资产主键索引的概览卡片。 */
        Map<Long, ProjectOverviewAssetResponse> itemsById,
        /** 以视觉项主键索引的视觉项，用于定位生成产物。 */
        Map<Long, AssetVisual> visualsById,
        /** 以章节主键索引的项目资产引用集合。 */
        Map<Long, Set<Long>> assetsByChapter
) {
}
