package com.manga.agent.prompt;

/** 核心画风适用于所有图片。白底指导只影响设定图的表现细节。 */
public record ResolvedArtStyle(
        String name,
        String description,
        String corePromptZh,
        String sheetPromptZh,
        String negativePromptZh,
        String theme
) {
    public String imageStyle() {
        return VisualPromptCompiler.styleLine(corePromptZh, negativePromptZh);
    }
}
