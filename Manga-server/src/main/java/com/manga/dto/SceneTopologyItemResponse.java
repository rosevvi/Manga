package com.manga.dto;

/**
 * 单个场景资产在项目空间拓扑中的归属与预览摘要。
 */
public record SceneTopologyItemResponse(
        /** 场景资产主键。 */
        long assetId,
        /** 场景名称。 */
        String displayName,
        /** 归属母场景资产主键，为空表示顶层/母场景。 */
        Long parentAssetId,
        /** 归属母场景名称，为空表示顶层/母场景。 */
        String parentAssetName,
        /** 相对母场景或周边地点的空间方位与衔接描述。 */
        String spatialRelation,
        /** 是否已有生成的场景图片产物。 */
        boolean hasGeneratedVisual,
        /** 场景主图或首张成品图的预览地址。 */
        String previewUrl
) {
}
