package com.manga.dto;

import com.manga.common.enums.ProjectAssetKind;
import lombok.Builder;

/** 单个项目资产的定妆概览卡片。 */
@Builder
public record ProjectOverviewAssetResponse(
        /** 项目资产主键。 */
        long id,
        /** 资产类别，取值为角色、场景或道具。 */
        ProjectAssetKind assetKind,
        /** 资产显示名称。 */
        String displayName,
        /** 角色在故事中的定位。 */
        String roleLabel,
        /** 资产概述。 */
        String overview,
        /** 角色身份描述。 */
        String identityDescription,
        /** 角色年龄段。 */
        String ageGroup,
        /** 角色外观描述。 */
        String appearanceDescription,
        /** 角色服饰描述。 */
        String costumeDescription,
        /** 场景地点描述。 */
        String locationDescription,
        /** 场景环境描述。 */
        String environmentDescription,
        /** 场景光照描述。 */
        String lightingDescription,
        /** 道具材质描述。 */
        String materialDescription,
        /** 优先展示主视觉的图片预览地址，缺省时取其他已生成的视觉。 */
        String previewUrl,
        /** 主视觉是否已关联生成产物。 */
        boolean hasPrimaryVisual,
        /** 资产已登记的视觉项总数。 */
        int visualCount,
        /** 当前已关联生成产物的视觉项数量。 */
        int generatedVisualCount,
        /** 是否有视觉项生成任务尚未结束。 */
        boolean generating,
        /** 引用该资产的章节数。 */
        int chapterCount,
        /** 按剧本顺序首个引用该资产的章节主键，未引用时为空。 */
        Long firstChapterId,
        /** 首个引用章节的标题。 */
        String firstChapterTitle
) {
}
