package com.manga.service;

import com.manga.dto.AssetVisualReferenceItem;
import com.manga.entity.AssetVisual;
import com.manga.entity.ProjectAsset;

import java.util.List;
import java.util.Map;

/**
 * 经同项目归属与产物有效性校验后的资产参考图集合，同时承载顺序化的参考角色与源资产索引。
 */
public record ValidatedAssetReferences(
        /** 按请求顺序排列并已完成默认角色推导的参考项列表。 */
        List<AssetVisualReferenceItem> items,
        /** 被引用图片项主键到图片实体的映射。 */
        Map<Long, AssetVisual> visualsById,
        /** 被引用图片项所属资产主键到资产实体的映射。 */
        Map<Long, ProjectAsset> assetsById
) {
}
