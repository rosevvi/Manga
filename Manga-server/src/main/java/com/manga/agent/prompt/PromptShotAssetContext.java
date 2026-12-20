package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.common.enums.ProjectAssetKind;
import lombok.Builder;

import java.util.List;

/**
 * 分镜镜头关联到的角色/场景/道具详细视觉摘要、人设身份与已有设定图锚点。
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PromptShotAssetContext(
        /** 资产类别。 */
        ProjectAssetKind kind,
        /** 资产名称。 */
        String name,
        /** 角色定位标签（如主角、器灵、反派）。 */
        String roleLabel,
        /** 资产核心简介与背景设定（帮助识别魂体/本体/变体关系）。 */
        String overview,
        /** 角色身份与特殊形态说明。 */
        String identity,
        /** 角色外观描述。 */
        String appearance,
        /** 角色服饰描述。 */
        String costume,
        /** 场景环境描述。 */
        String environment,
        /** 场景光照描述。 */
        String lighting,
        /** 道具材质描述。 */
        String material,
        /** 该资产已创建的视觉设定图清单（含视觉类型与是否已生成图片），便于推荐挂载参考图。 */
        List<String> availableVisuals,
        /** 该资产基准设定图（或首张有效设定图）的正向提示词锚点。 */
        String primaryVisualPrompt
) {
}
