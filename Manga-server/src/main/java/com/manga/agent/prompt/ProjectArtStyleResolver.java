package com.manga.agent.prompt;

import com.manga.entity.MangaProject;
import com.manga.service.ArtStylePresetService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 解析项目媒介、题材与自定义指导，仅在起草阶段使用。 */
@Component
@RequiredArgsConstructor
public class ProjectArtStyleResolver {

    private final ArtStylePresetService presets;

    /** 解析项目生效的完整画风规格；若项目未设置任何画风则返回 {@code null}。 */
    public ResolvedArtStyle resolve(MangaProject project) {
        if (project == null) {
            return null;
        }
        String rawKey = trimToNull(project.getArtStyle());
        var preset = presets.find(rawKey);

        String customDescription = trimToNull(project.getArtStyleDescription());
        String customPrompt = trimToNull(project.getArtStyleImagePrompt());
        String theme = trimToNull(project.getVisualTheme());
        if (preset == null && customPrompt == null && customDescription == null && theme == null) {
            return null;
        }

        String description = customDescription != null
                ? customDescription
                : (preset == null ? null : trimToNull(preset.getDescription()));

        String corePromptZh = customPrompt != null ? customPrompt :
                preset == null ? customDescription : firstNonBlank(preset.getImagePromptZh(), preset.getDescription());
        String sheetPromptZh = preset == null || customPrompt != null ? null : trimToNull(preset.getSheetStylePromptZh());
        String negativeZh = preset == null ? null : trimToNull(preset.getNegativePromptZh());

        return new ResolvedArtStyle(
                preset == null ? null : preset.getName(),
                description,
                corePromptZh,
                sheetPromptZh,
                negativeZh,
                theme);
    }

    private static String firstNonBlank(String primary, String fallback) {
        String first = trimToNull(primary);
        return first != null ? first : trimToNull(fallback);
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
