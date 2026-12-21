package com.manga.service;

/**
 * 描述经无环与归属校验后待落库的单个场景空间拓扑更新项。
 */
public record SceneTopologyUpdate(
        /** 目标场景资产主键。 */
        long assetId,
        /** 解析后的归属母场景主键（顶层场景为空）。 */
        Long parentAssetId,
        /** 规范化后的空间方位描述（可为空）。 */
        String spatialRelation
) {
}
