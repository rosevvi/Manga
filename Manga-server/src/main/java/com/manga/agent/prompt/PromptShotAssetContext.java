package com.manga.agent.prompt;

import com.manga.common.enums.ProjectAssetKind;
import lombok.Builder;

/**
 * 分镜镜头关联到的角色/场景/道具详细视觉摘要及基准设定图提示词锚点。
 */
@Builder
public record PromptShotAssetContext(
        /** 资产类别。 */
        ProjectAssetKind kind,
        /** 资产名称。 */
        String name,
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
        /** 该资产基准设定图（或首张有效设定图）的正向提示词锚点。 */
        String primaryVisualPrompt
) {
}
