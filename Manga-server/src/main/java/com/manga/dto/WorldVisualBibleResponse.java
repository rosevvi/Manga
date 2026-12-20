package com.manga.dto;

import java.util.List;

/**
 * 项目级《世界美术圣经》、画风锚点图与场景空间拓扑的完整对外视图。
 */
public record WorldVisualBibleResponse(
        /** 结构化世界美术圣经（尚未生成时返回空对象）。 */
        WorldVisualBible bible,
        /** 项目画风锚点图片项主键（未设置时为空）。 */
        Long styleAnchorVisualId,
        /** 画风锚点所属资产主键（未设置时为空）。 */
        Long styleAnchorAssetId,
        /** 画风锚点所属资产名称（未设置时为空）。 */
        String styleAnchorAssetName,
        /** 画风锚点图片项展示名（未设置时为空）。 */
        String styleAnchorVisualName,
        /** 画风锚点短期签名预览地址（未设置时为空）。 */
        String styleAnchorPreviewUrl,
        /** 当前项目全部场景的母子拓扑关系摘要。 */
        List<SceneTopologyItemResponse> sceneTopology
) {
}
