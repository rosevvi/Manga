package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;

/**
 * 显式参考图（支持同资产及跨资产）或自动基准锚点图的提示词摘要与参考角色元数据。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PromptReferenceContext(
        /** 图片视觉类型。 */
        AssetVisualKind kind,
        /** 图片展示名称。 */
        String name,
        /** 正向提示词或精简视觉摘要。 */
        String prompt,
        /** 负向约束提示词。 */
        String negativePrompt,
        /** 参考图所属资产类别（跨资产引用时用于区分来源）。 */
        ProjectAssetKind assetKind,
        /** 参考图所属资产名称（跨资产引用时用于标识母场景或风格锚点来源）。 */
        String assetName,
        /** 参考图作用角色（SUBJECT / STYLE_ANCHOR / WORLD_ENV）。 */
        AssetReferenceRole role
) {

    /** 兼容仅携带同资产 4 个基础字段的旧构造调用。 */
    public PromptReferenceContext(AssetVisualKind kind, String name, String prompt, String negativePrompt) {
        this(kind, name, prompt, negativePrompt, null, null, AssetReferenceRole.SUBJECT);
    }
}
