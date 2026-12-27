package com.manga.dto;

import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;

/**
 * 供跨资产参考图选择器展示的项目内已生图视觉选项，支持按当前对象、画风锚点、母场景及同项目资产分组。
 */
public record ProjectReferenceVisualOption(
        /** 图片项主键。 */
        long visualId,
        long artifactId,
        /** 所属项目资产主键。 */
        long assetId,
        /** 所属资产类别（CHARACTER / SCENE / PROP）。 */
        ProjectAssetKind assetKind,
        /** 所属资产名称。 */
        String assetName,
        /** 图片项视觉类型。 */
        AssetVisualKind visualKind,
        /** 图片项展示名称。 */
        String visualName,
        /** 所属场景的归属母场景主键（非场景或顶层母场景为空）。 */
        Long parentAssetId,
        /** 是否为其所属资产的基准图。 */
        boolean primaryVisual,
        /** 是否为当前项目的画风锚点图。 */
        boolean projectStyleAnchor,
        /** 短期签名预览地址。 */
        String previewUrl
) {
}
