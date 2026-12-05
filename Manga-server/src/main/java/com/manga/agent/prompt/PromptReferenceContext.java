package com.manga.agent.prompt;

import com.manga.common.enums.AssetVisualKind;

/**
 * 同资产显式参考图或自动基准锚点图的提示词摘要。
 */
public record PromptReferenceContext(
        /** 图片视觉类型。 */
        AssetVisualKind kind,
        /** 图片展示名称。 */
        String name,
        /** 正向提示词。 */
        String prompt,
        /** 负向约束提示词。 */
        String negativePrompt
) {
}
