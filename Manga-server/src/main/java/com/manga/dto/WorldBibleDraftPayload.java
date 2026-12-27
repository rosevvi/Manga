package com.manga.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * AI 生成或增量更新《世界美术圣经》时的结构化产出载荷，同时包含 5 维视觉规范与场景空间拓扑建议。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WorldBibleDraftPayload(
        /** 渲染介质与技法铁律。 */
        String renderingMedium,
        /** 全局色彩脚本与光影基调。 */
        String colorScript,
        /** 建筑与人造物材质辞典。 */
        String architectureMaterials,
        /** 自然地貌与植被规范。 */
        String natureLandscape,
        /** 全局美术排斥项。 */
        String avoidRules,
        /** 识别到的场景母子归属与空间方位建议列表。 */
        List<WorldBibleSceneTopologyPatch> sceneTopology
) {

    /**
     * 提取核心 5 维《世界美术圣经》对象用于持久化保存。
     *
     * @return 规范化后的 {@link WorldVisualBible}
     */
    public WorldVisualBible toBible() {
        return new WorldVisualBible(
                renderingMedium,
                colorScript,
                architectureMaterials,
                natureLandscape,
                avoidRules, null).normalized();
    }
}
