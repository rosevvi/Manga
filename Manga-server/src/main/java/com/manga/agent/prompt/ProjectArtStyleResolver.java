package com.manga.agent.prompt;

import com.manga.common.constant.ProjectConstants;
import com.manga.config.ArtStylePresets;
import com.manga.dto.ArtStylePresetResponse;
import com.manga.entity.MangaProject;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * 项目统一画风解析与防漂移锁定引擎：
 * - 将项目级画风预设及用户自定义画风词统一解析为中英双语的影视/设定图画风锚点与排斥词；
 * - 在资产图、分镜图和视频真正提交给下游模型前，按发送语言做幂等兜底锁，防止单个镜头或场景漂移成异质画风。
 */
public final class ProjectArtStyleResolver {

    /** 避免重复拼接时用于检测已有画风锚点的最小指纹片段长度。 */
    private static final int DEDUP_SIGNATURE_MIN_CHARS = 12;
    /** 用于子串匹配去重的锚点指纹长度上限。 */
    private static final int DEDUP_SIGNATURE_MAX_CHARS = 28;

    private ProjectArtStyleResolver() {
    }

    /** 解析项目生效的完整画风规格；若项目未设置任何画风则返回 {@code null}。 */
    public static ResolvedArtStyle resolve(MangaProject project) {
        if (project == null) {
            return null;
        }
        String rawKey = trimToNull(project.getArtStyle());
        boolean customKey = ProjectConstants.CUSTOM_ART_STYLE_KEY.equals(rawKey);
        ArtStylePresetResponse preset = (rawKey == null || customKey) ? null : ArtStylePresets.getByKey(rawKey);

        String customDescription = trimToNull(project.getArtStyleDescription());
        String customPrompt = trimToNull(project.getArtStyleImagePrompt());
        if (preset == null && customPrompt == null && customDescription == null) {
            return null;
        }

        String description = customDescription != null
                ? customDescription
                : (preset == null ? null : trimToNull(preset.description()));

        String scenePromptEn;
        String scenePromptZh;
        String sheetPromptEn;
        String sheetPromptZh;
        if (customPrompt != null) {
            boolean customIsChinese = VisualPromptFormatter.isLikelyChinese(customPrompt);
            if (customIsChinese) {
                scenePromptZh = customPrompt;
                sheetPromptZh = customPrompt;
                scenePromptEn = preset == null ? customPrompt : trimToNull(preset.imagePrompt());
                sheetPromptEn = preset == null ? customPrompt : firstNonBlank(preset.sheetStylePrompt(), preset.imagePrompt());
            } else {
                scenePromptEn = customPrompt;
                sheetPromptEn = customPrompt;
                scenePromptZh = preset == null ? customPrompt : firstNonBlank(preset.imagePromptZh(), customDescription);
                sheetPromptZh = preset == null ? customPrompt : firstNonBlank(preset.sheetStylePromptZh(), preset.imagePromptZh());
            }
        } else {
            scenePromptEn = preset == null ? null : trimToNull(preset.imagePrompt());
            scenePromptZh = preset == null ? customDescription : firstNonBlank(preset.imagePromptZh(), preset.description());
            sheetPromptEn = preset == null ? null : firstNonBlank(preset.sheetStylePrompt(), preset.imagePrompt());
            sheetPromptZh = preset == null ? customDescription : firstNonBlank(preset.sheetStylePromptZh(), preset.imagePromptZh());
        }

        String negativeEn = preset == null ? null : trimToNull(preset.negativePrompt());
        String negativeZh = preset == null ? null : trimToNull(preset.negativePromptZh());

        return new ResolvedArtStyle(
                rawKey,
                preset == null ? null : preset.name(),
                customKey || customPrompt != null,
                description,
                scenePromptEn,
                scenePromptZh,
                sheetPromptEn,
                sheetPromptZh,
                negativeEn,
                negativeZh);
    }

    /**
     * 为生图提示词（资产设定图 / 场景图 / 分镜图）幂等注入项目统一画风锚点与防漂移排斥词。
     *
     * @param compiledPrompt 已经过模块标签清洗的正向提示词
     * @param existingNegative 已有负向约束提示词（可空）
     * @param style 已解析的项目画风（为空时原样返回）
     * @param pureWhiteSheet 是否为纯白底设定图（决定使用白底安全版还是完整影视版画风词）
     * @param chinese 本次提交是否使用中文提示词
     */
    public static StyledImagePrompt applyToImagePrompt(
            String compiledPrompt,
            String existingNegative,
            ResolvedArtStyle style,
            boolean pureWhiteSheet,
            boolean chinese) {
        if (!StringUtils.hasText(compiledPrompt) || style == null) {
            return new StyledImagePrompt(compiledPrompt, existingNegative);
        }
        String basePrompt = compiledPrompt.strip();
        String styleAnchor = pureWhiteSheet ? style.sheetPrompt(chinese) : style.scenePrompt(chinese);
        String nextPrompt = basePrompt;
        if (StringUtils.hasText(styleAnchor) && !containsStyleAnchor(basePrompt, styleAnchor)) {
            nextPrompt = chinese
                    ? "统一画风：" + stripTrailingPunctuation(styleAnchor) + "。" + basePrompt
                    : "Unified art style: " + stripTrailingPunctuation(styleAnchor) + ". " + basePrompt;
        }
        String styleNegative = style.negativePrompt(chinese);
        String nextNegative = mergeNegativePrompt(existingNegative, styleNegative, chinese);
        return new StyledImagePrompt(nextPrompt, nextNegative);
    }

    /**
     * 为即将发给下游视频模型的最终提示词幂等注入项目统一画风锚点与防混搭排斥约束。
     *
     * @param compiledVideoPrompt 已清洗模块标签并编译 {@code <Picture N>} 后的视频提示词
     * @param style 已解析的项目画风（为空时原样返回）
     */
    public static String applyToVideoPrompt(String compiledVideoPrompt, ResolvedArtStyle style) {
        if (!StringUtils.hasText(compiledVideoPrompt) || style == null) {
            return compiledVideoPrompt;
        }
        String basePrompt = compiledVideoPrompt.strip();
        boolean chinese = VisualPromptFormatter.isLikelyChinese(basePrompt);
        String styleAnchor = style.scenePrompt(chinese);
        String styleNegative = style.negativePrompt(chinese);

        StringBuilder result = new StringBuilder();
        if (StringUtils.hasText(styleAnchor) && !containsStyleAnchor(basePrompt, styleAnchor)) {
            if (chinese) {
                result.append("统一画风：").append(stripTrailingPunctuation(styleAnchor)).append("。");
            } else {
                result.append("Unified art style: ").append(stripTrailingPunctuation(styleAnchor)).append(". ");
            }
        }
        result.append(basePrompt);
        if (StringUtils.hasText(styleNegative) && !containsStyleAnchor(basePrompt, styleNegative)) {
            if (chinese) {
                result.append(" 全片严格统一上述画风，严禁出现：").append(stripTrailingPunctuation(styleNegative)).append("。");
            } else {
                result.append(" Maintain strict visual style consistency across characters, foreground, and background; strictly avoid: ")
                        .append(stripTrailingPunctuation(styleNegative)).append(".");
            }
        }
        return result.toString();
    }

    /** 判断文本是否已包含该画风锚点的核心片段，避免重复拼接。 */
    private static boolean containsStyleAnchor(String prompt, String anchor) {
        String normalizedPrompt = normalizeForMatch(prompt);
        String normalizedAnchor = normalizeForMatch(anchor);
        if (normalizedAnchor.isEmpty()) {
            return true;
        }
        if (normalizedPrompt.contains(normalizedAnchor)) {
            return true;
        }
        String firstClause = normalizedAnchor.split("[,，。.;；]")[0].trim();
        if (firstClause.length() >= DEDUP_SIGNATURE_MIN_CHARS && normalizedPrompt.contains(firstClause)) {
            return true;
        }
        int prefixLen = Math.min(DEDUP_SIGNATURE_MAX_CHARS, normalizedAnchor.length());
        if (prefixLen >= DEDUP_SIGNATURE_MIN_CHARS) {
            return normalizedPrompt.contains(normalizedAnchor.substring(0, prefixLen));
        }
        return false;
    }

    /** 合并已有负向词与项目画风排斥词，避免重复追加。 */
    private static String mergeNegativePrompt(String existing, String styleNegative, boolean chinese) {
        String base = trimToNull(existing);
        String extra = trimToNull(styleNegative);
        if (extra == null) {
            return base;
        }
        if (base == null) {
            return extra;
        }
        if (containsStyleAnchor(base, extra)) {
            return base;
        }
        String separator = chinese ? "、" : ", ";
        return stripTrailingPunctuation(base) + separator + extra;
    }

    private static String normalizeForMatch(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private static String stripTrailingPunctuation(String value) {
        return value == null ? "" : value.strip().replaceAll("[。.;；,，]+$", "");
    }

    private static String firstNonBlank(String primary, String fallback) {
        String first = trimToNull(primary);
        return first != null ? first : trimToNull(fallback);
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }

    /** 解析后的项目统一画风快照。 */
    public record ResolvedArtStyle(
            String key,
            String name,
            boolean custom,
            String description,
            String scenePromptEn,
            String scenePromptZh,
            String sheetPromptEn,
            String sheetPromptZh,
            String negativePromptEn,
            String negativePromptZh
    ) {
        /** 按提交语言返回影视/场景/视频统一画风词。 */
        public String scenePrompt(boolean chinese) {
            return chinese
                    ? firstNonBlank(scenePromptZh, scenePromptEn)
                    : firstNonBlank(scenePromptEn, scenePromptZh);
        }

        /** 按提交语言返回白底设定图画风词。 */
        public String sheetPrompt(boolean chinese) {
            return chinese
                    ? firstNonBlank(sheetPromptZh, scenePromptZh)
                    : firstNonBlank(sheetPromptEn, scenePromptEn);
        }

        /** 按提交语言返回画风防漂移排斥词。 */
        public String negativePrompt(boolean chinese) {
            return chinese
                    ? firstNonBlank(negativePromptZh, negativePromptEn)
                    : firstNonBlank(negativePromptEn, negativePromptZh);
        }
    }

    /** 注入统一画风后的正负向生图提示词对。 */
    public record StyledImagePrompt(String prompt, String negativePrompt) {
    }
}
