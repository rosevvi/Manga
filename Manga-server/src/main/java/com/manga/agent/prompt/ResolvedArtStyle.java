package com.manga.agent.prompt;

import org.springframework.util.StringUtils;

/** 资产图片编辑器显示的项目画风与参考说明。 */
public record ResolvedArtStyle(
        String name,
        String description,
        String corePromptZh,
        String sheetPromptZh,
        String negativePromptZh,
        String theme
) {
    public String imageStyle() {
        if (!StringUtils.hasText(corePromptZh)) return null;
        String style = "【统一画风】" + corePromptZh.strip();
        if (StringUtils.hasText(negativePromptZh)) {
            style = style.replaceFirst("[。；]+$", "") + "。避免：" + negativePromptZh.strip();
        }
        return style.replaceAll("\\R+", " ");
    }
}
