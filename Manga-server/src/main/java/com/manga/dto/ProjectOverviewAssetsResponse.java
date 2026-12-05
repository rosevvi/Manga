package com.manga.dto;

import lombok.Builder;

import java.util.List;

/** 跨章节项目级视觉资产库。 */
@Builder
public record ProjectOverviewAssetsResponse(
        /** 项目级资产总数，跨章节引用的资产只计一次。 */
        int totalCount,
        /** 已有图片预览的资产数。 */
        int readyCount,
        /** 角色资产数。 */
        int characterCount,
        /** 场景资产数。 */
        int sceneCount,
        /** 道具资产数。 */
        int propCount,
        /** 用于展示和定位的资产卡片。 */
        List<ProjectOverviewAssetResponse> items
) {
}
