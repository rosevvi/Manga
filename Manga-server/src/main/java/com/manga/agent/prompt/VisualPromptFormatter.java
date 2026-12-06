package com.manga.agent.prompt;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 负责将面向人工编辑的分模块提示词（含行首规范 {@code [Section]} / {@code 【模块】} 标签）
 * 规范化为适合下游生图模型直接消费的连贯自然段文本；
 * 对于未识别为分模块结构的历史提示词（例如含 {@code [masterpiece]} 等权重/强调语法），原样保留不误删。
 */
public final class VisualPromptFormatter {

    /** 匹配行首的英文方括号或中文方头括号模块标签及正文。 */
    private static final Pattern SECTION_LINE_PATTERN = Pattern.compile(
            "^(?:\\[([A-Za-z][A-Za-z0-9 &/\\-]{1,40})\\]|【([^】\\r\\n]{1,24})】)\\s*[:：\\-]?\\s*(.*)$");

    /** 合并连续空白，用于归一化模块标签名。 */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** 全部 9 类视觉模板规范英文模块标签与兼容别名（小写归一化）。 */
    private static final Set<String> KNOWN_EN_TAGS = Set.of(
            "framing & view",
            "sheet mode & orthographic framing",
            "reference lock & orthographic framing",
            "art style",
            "art style adaptation",
            "art style lock",
            "body & proportions",
            "identity & proportions",
            "face & expression",
            "face & profile",
            "face & identity",
            "head, face & hairstyle details",
            "hair & headwear",
            "rear hair & headpiece",
            "costume & accessories",
            "layered costume",
            "collar & accessories",
            "palette & materials",
            "color palette",
            "pose & action",
            "neutral pose",
            "uniform pose",
            "expressions",
            "state & pose",
            "environment & props",
            "environmental storytelling",
            "atmosphere & lighting",
            "background & lighting",
            "background & lighting lock",
            "spatial layout",
            "three-layer spatial depth",
            "architecture & props",
            "materials & weathering",
            "surface materials",
            "weather & lighting",
            "time of day & lighting",
            "scene purity",
            "purity lock",
            "form & construction",
            "object form",
            "motifs & details",
            "details",
            "materials & aging",
            "materials");

    /** 全部 9 类视觉模板规范中文模块标签与兼容别名。 */
    private static final Set<String> KNOWN_ZH_TAGS = Set.of(
            "视图与构图", "三视图布局", "六宫格布局", "镜头构图", "构图与视角", "多角度布局",
            "画风与渲染", "画风", "美术风格",
            "身份与身材", "身份与体态", "身材", "身材与体态",
            "样貌与神态", "样貌", "五官与神态", "侧面轮廓与神态", "样貌与身份",
            "发型与发饰", "发型", "发型与头饰", "后脑发型与发饰",
            "服饰与配饰", "服饰", "服装与配饰", "后背服饰与配饰", "领口与配饰",
            "配色与材质", "配色", "色彩与材质",
            "姿势与动作", "姿态", "姿势", "三视图站姿", "实景动作与交互",
            "背景与打光", "背景与布光", "白底与布光",
            "六宫格微表情", "表情", "表情列表", "微表情",
            "状态变化与姿态", "状态变化", "状态与姿态",
            "环境与陈设", "场景环境", "环境",
            "氛围与影视布光", "光影氛围", "影视布光",
            "空间纵深", "空间布局",
            "建筑与陈设", "建筑", "建筑结构",
            "材质与年代感", "材质",
            "天气与光影色调", "光影", "光照与氛围",
            "空镜纯净约束", "纯净约束",
            "造型与结构", "造型", "器物结构",
            "纹饰与细节", "纹饰", "细节特征",
            "材质与做旧", "做旧质感");

    /** 禁止实例化工具类。 */
    private VisualPromptFormatter() {
    }

    /**
     * 先识别提示词是否具备明确的规范分模块结构；仅在确认分模块时剥离规范模块标签并拼接为连贯自然段，
     * 否则原样保留（避免误删历史提示词中形如 {@code [masterpiece]} 的方括号语法）。
     *
     * @param rawPrompt 表单或数据库中保存的正向提示词（可为分模块多行文本或传统单段文本）
     * @return 清洗后的生图提示词；无有效内容时返回空字符串
     */
    public static String toProviderPrompt(String rawPrompt) {
        if (!StringUtils.hasText(rawPrompt)) {
            return "";
        }
        String[] rawLines = rawPrompt.split("\\r?\\n");
        List<String> lines = new ArrayList<>(rawLines.length);
        int knownTagCount = 0;
        int leadingOrphanCount = 0;

        for (String rawLine : rawLines) {
            if (!StringUtils.hasText(rawLine)) {
                continue;
            }
            String line = rawLine.strip();
            lines.add(line);
            Matcher matcher = SECTION_LINE_PATTERN.matcher(line);
            if (matcher.matches() && isKnownSectionTag(matcher.group(1), matcher.group(2))) {
                knownTagCount++;
            } else if (knownTagCount == 0) {
                leadingOrphanCount++;
            }
        }

        boolean modular = knownTagCount >= 2 || (knownTagCount == 1 && leadingOrphanCount == 0);
        if (!modular) {
            return rawPrompt.strip();
        }

        List<String> segments = new ArrayList<>(lines.size());
        for (String line : lines) {
            Matcher matcher = SECTION_LINE_PATTERN.matcher(line);
            if (matcher.matches() && isKnownSectionTag(matcher.group(1), matcher.group(2))) {
                String body = matcher.group(3).strip();
                if (StringUtils.hasText(body)) {
                    segments.add(body);
                }
            } else {
                segments.add(line);
            }
        }
        return String.join(" ", segments);
    }

    /** 判断捕获到的行首括号内容是否属于已知规范模块标签（单词英文标签要求首字母大写以防误伤小写权重词）。 */
    private static boolean isKnownSectionTag(String enTag, String zhTag) {
        if (zhTag != null) {
            return KNOWN_ZH_TAGS.contains(normalizeTag(zhTag));
        }
        if (enTag == null) {
            return false;
        }
        String trimmed = enTag.strip();
        String normalized = normalizeTag(trimmed);
        if (!KNOWN_EN_TAGS.contains(normalized)) {
            return false;
        }
        boolean singleWord = normalized.indexOf(' ') < 0
                && normalized.indexOf('&') < 0
                && normalized.indexOf('/') < 0
                && normalized.indexOf('-') < 0;
        return !singleWord || Character.isUpperCase(trimmed.charAt(0));
    }

    private static String normalizeTag(String tag) {
        return WHITESPACE.matcher(tag.strip().toLowerCase(Locale.ROOT)).replaceAll(" ");
    }
}
