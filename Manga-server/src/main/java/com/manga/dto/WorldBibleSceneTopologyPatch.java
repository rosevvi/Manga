package com.manga.dto;

import com.manga.common.constant.WorldVisualBibleConstants;
import jakarta.validation.constraints.Size;

/**
 * AI 起草世界美术圣经时产出的单条场景空间拓扑建议，用于自动关联母场景与空间方位。
 */
public record WorldBibleSceneTopologyPatch(
        /** 目标场景资产名称（与项目资产目录中的场景名匹配）。 */
        @Size(max = 120) String sceneName,
        /** 归属母场景资产名称（若本身为母场景/全域定场则为空）。 */
        @Size(max = 120) String parentSceneName,
        /** 相对母场景或周边地点的空间方位与视觉呼应描述。 */
        @Size(max = WorldVisualBibleConstants.SPATIAL_RELATION_MAX_LENGTH) String spatialRelation
) {
}
