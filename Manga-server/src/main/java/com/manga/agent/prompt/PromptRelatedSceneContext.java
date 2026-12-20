package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 场景或实景提示词上下文中附带的关联场景摘要（母场景、同区域兄弟场景或下属子场景），
 * 用于指导模型延续统一的建筑制式、材质色盘与远景地理呼应。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PromptRelatedSceneContext(
        /** 关联关系标识（PARENT_MASTER / SIBLING_SAME_AREA / CHILD_LOCATION / PROJECT_SCENE）。 */
        String relationType,
        /** 关联场景名称。 */
        String name,
        /** 空间方位与地理衔接描述。 */
        String spatialRelation,
        /** 关联场景地点与建筑制式摘要。 */
        String locationDescription,
        /** 关联场景环境、材质与地貌摘要。 */
        String environmentDescription,
        /** 关联场景光照色调摘要。 */
        String lightingDescription,
        /** 关联场景已有主设定图提示词精简视觉锚点。 */
        String visualPromptAnchor,
        /** 该关联场景是否已生成成品图片。 */
        boolean hasGeneratedVisual
) {
}
