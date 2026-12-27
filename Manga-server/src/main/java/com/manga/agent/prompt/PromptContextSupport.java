package com.manga.agent.prompt;

import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectAssetContracts;
import com.manga.entity.AssetVisual;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScriptChapter;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

import java.util.Objects;

/**
 * 提示词上下文构建器共用的无状态纯函数辅助工具，集中处理资产摘要投影、棚拍样板剥离、
 * 章节线索摘录、基准图优先级排序与文本规范裁剪。
 */
final class PromptContextSupport {

    /** 同项目资产摘要各字段裁剪上限常量。 */
    private static final int COMPACT_OVERVIEW_MAX_CHARS = 180;
    private static final int COMPACT_SHORT_FIELD_MAX_CHARS = 140;
    private static final int COMPACT_LONG_FIELD_MAX_CHARS = 260;
    private static final int COMPACT_SPATIAL_MAX_CHARS = 160;

    /** 禁止实例化工具类。 */
    private PromptContextSupport() {
    }

    /** 将项目资产转换为完整上下文投影（包含场景母子归属与空间方位）。 */
    static PromptAssetContext toAssetContext(ProjectAsset asset) {
        return new PromptAssetContext(asset.getAssetKind(), new ProjectAssetContracts.Fields(
                asset.getDisplayName(),
                asset.getOverview(),
                asset.getRoleLabel(),
                asset.getIdentityDescription(),
                asset.getAgeGroup(),
                asset.getAppearanceDescription(),
                asset.getCostumeDescription(),
                asset.getLocationDescription(),
                asset.getEnvironmentDescription(),
                asset.getLightingDescription(),
                asset.getMaterialDescription(),
                asset.getParentAssetId(),
                asset.getSpatialRelation()));
    }

    /** 将同项目其他资产裁剪为紧凑摘要投影，供概念设计师进行世界观协同或角色差异化对照。 */
    static PromptAssetContext toCompactSiblingAssetContext(ProjectAsset asset) {
        return new PromptAssetContext(asset.getAssetKind(), new ProjectAssetContracts.Fields(
                asset.getDisplayName(),
                truncateOptional(asset.getOverview(), COMPACT_OVERVIEW_MAX_CHARS),
                normalizeOptional(asset.getRoleLabel()),
                truncateOptional(asset.getIdentityDescription(), COMPACT_SHORT_FIELD_MAX_CHARS),
                normalizeOptional(asset.getAgeGroup()),
                truncateOptional(asset.getAppearanceDescription(), COMPACT_LONG_FIELD_MAX_CHARS),
                truncateOptional(asset.getCostumeDescription(), COMPACT_LONG_FIELD_MAX_CHARS),
                truncateOptional(asset.getLocationDescription(), COMPACT_SHORT_FIELD_MAX_CHARS),
                truncateOptional(asset.getEnvironmentDescription(), COMPACT_LONG_FIELD_MAX_CHARS),
                truncateOptional(asset.getLightingDescription(), COMPACT_SHORT_FIELD_MAX_CHARS),
                truncateOptional(asset.getMaterialDescription(), COMPACT_SPATIAL_MAX_CHARS),
                asset.getParentAssetId(),
                truncateOptional(asset.getSpatialRelation(), COMPACT_SPATIAL_MAX_CHARS)));
    }

    /** 计算同资产视觉项作为一致性基准锚点的优先级（数值越小越优先）。 */
    static int anchorPriority(ProjectAsset asset, AssetVisual visual) {
        if (Objects.equals(asset.getPrimaryVisualId(), visual.getId())) {
            return 0;
        }
        return switch (visual.getVisualKind()) {
            case FRONT -> 1;
            case TURNAROUND -> 2;
            case SCENE_DESIGN, PROP_DESIGN -> 3;
            default -> 4;
        };
    }

    /** 将资产视觉实体转换为轻量级参考上下文。 */
    static PromptReferenceContext toReferenceContext(AssetVisual visual) {
        return new PromptReferenceContext(
                visual.getVisualKind(),
                visual.getDisplayName(),
                visual.getPrompt(),
                visual.getNegativePrompt());
    }

    /** 关联场景只需要主图外观，去掉白底和姿态等设定图布局。 */
    static String resolvePrimaryVisualPrompt(ProjectAsset asset, List<AssetVisual> visuals) {
        return visuals.stream()
                .filter(visual -> StringUtils.hasText(visual.getPrompt()))
                .min(Comparator.comparingInt((AssetVisual visual) -> anchorPriority(asset, visual))
                        .thenComparing(AssetVisual::getId))
                .map(visual -> truncateOptional(stripStudioSheetBoilerplate(visual.getPrompt()), 650))
                .orElse(null);
    }

    static String stripStudioSheetBoilerplate(String text) {
        if (!StringUtils.hasText(text)) return null;
        return text.lines().map(String::strip)
                .filter(line -> !line.matches("【(视图与构图|背景与打光|姿势与动作|空镜纯净约束)】.*"))
                .collect(Collectors.joining(" "));
    }

    /** 围绕首个命中的原文线索截取有界章节原文摘录，优先定位到当前资产对应的小说段落。 */
    static PromptChapterContext chapterContext(ProjectScriptChapter chapter, String... cues) {
        if (chapter == null) {
            return null;
        }
        String source = chapter.getRawContent();
        if (source != null && source.length() > PromptDraftConstants.CHAPTER_EXCERPT_CHARS) {
            int match = -1;
            if (cues != null) {
                for (String cue : cues) {
                    if (StringUtils.hasText(cue)) {
                        int found = source.indexOf(cue.strip());
                        if (found >= 0) {
                            match = found;
                            break;
                        }
                    }
                }
            }
            int start = Math.max(0, match - PromptDraftConstants.CHAPTER_EXCERPT_BEFORE_MATCH);
            source = source.substring(start, Math.min(start + PromptDraftConstants.CHAPTER_EXCERPT_CHARS, source.length()));
        }
        return new PromptChapterContext(chapter.getTitle(), chapter.getSynopsis(), source);
    }

    /** 返回首个非空白字符串。 */
    static String firstNonBlank(String primary, String fallback) {
        return StringUtils.hasText(primary) ? primary.trim() : (StringUtils.hasText(fallback) ? fallback.trim() : null);
    }

    /** 规范化可选文本并去除首尾空白。 */
    static String normalizeOptional(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }

    /** 截断可选摘要文本，保留紧凑上下文。 */
    static String truncateOptional(String value, int maxChars) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String stripped = value.strip();
        return stripped.length() <= maxChars ? stripped : stripped.substring(0, maxChars).strip() + "…";
    }

    /** 构造资源校验失败异常。 */
    static BusinessException invalidTarget() {
        return new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
    }
}
