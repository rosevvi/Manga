package com.manga.agent.prompt;

import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectAssetContracts;
import com.manga.entity.AssetVisual;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScriptChapter;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
    /** 文本线索提取的最小与最大有效片段长度。 */
    private static final int EXCERPT_CUE_MIN_CHARS = 4;
    private static final int EXCERPT_CUE_MAX_CHARS = 10;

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

    /** 解析资产用于镜头生图/视频一致性锚定的核心基准图精简摘要（剥离纯白棚拍/正交三视图等设定表样板）。 */
    static String resolvePrimaryVisualPrompt(ProjectAsset asset, List<AssetVisual> visuals) {
        return visuals.stream()
                .filter(visual -> StringUtils.hasText(visual.getPrompt()) || StringUtils.hasText(visual.getPromptZh()))
                .min(Comparator.comparingInt((AssetVisual visual) -> anchorPriority(asset, visual))
                        .thenComparing(AssetVisual::getId))
                .map(visual -> StringUtils.hasText(visual.getPrompt()) ? visual.getPrompt() : visual.getPromptZh())
                .map(PromptContextSupport::stripStudioSheetBoilerplate)
                .map(summary -> truncateOptional(summary, PromptDraftConstants.MAX_SHOT_ASSET_VISUAL_PROMPT_CHARS))
                .orElse(null);
    }

    /** 过滤资产设定表中与动态镜头无关的纯白底/正交布局/A字站姿模块，保留相貌、发型、服饰与材质核心锚点。 */
    static String stripStudioSheetBoilerplate(String rawPrompt) {
        if (!StringUtils.hasText(rawPrompt)) {
            return null;
        }
        String[] lines = rawPrompt.strip().split("\\r?\\n");
        if (lines.length <= 1) {
            return rawPrompt.strip();
        }
        List<String> kept = new ArrayList<>(lines.length);
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.startsWith("[Framing & View]")
                    || trimmed.startsWith("[Background & Lighting]")
                    || trimmed.startsWith("[Pose & Action]")
                    || trimmed.startsWith("[Scene Purity]")
                    || trimmed.startsWith("【视图与构图】")
                    || trimmed.startsWith("【背景与打光】")
                    || trimmed.startsWith("【姿势与动作】")
                    || trimmed.startsWith("【空镜纯净约束】")) {
                continue;
            }
            kept.add(trimmed);
        }
        return kept.isEmpty() ? rawPrompt.strip() : String.join(" ", kept);
    }

    /** 围绕首个命中的原文线索截取有界章节原文摘录，优先定位到当前资产或镜头对应的小说段落。 */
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

    /** 从对白或画面内容提取去标点后的短片段，用于精准定位章节原文对应段落。 */
    static String extractExcerptCue(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        String cleaned = text.replaceAll("[「」『』“”\"'‘’《》【】（）()\\s]+", "");
        String[] segments = cleaned.split("[，。！？、；：:,.!?;]+");
        for (String segment : segments) {
            if (segment.length() >= EXCERPT_CUE_MIN_CHARS) {
                return segment.substring(0, Math.min(segment.length(), EXCERPT_CUE_MAX_CHARS));
            }
        }
        return cleaned.length() >= EXCERPT_CUE_MIN_CHARS
                ? cleaned.substring(0, Math.min(cleaned.length(), EXCERPT_CUE_MAX_CHARS))
                : null;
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

    /** 空字符串安全兜底。 */
    static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** 构造资源校验失败异常。 */
    static BusinessException invalidTarget() {
        return new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
    }
}
