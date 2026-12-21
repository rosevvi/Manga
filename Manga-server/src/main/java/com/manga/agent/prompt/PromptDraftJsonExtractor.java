package com.manga.agent.prompt;

import org.springframework.util.StringUtils;

/**
 * 纯函数式 JSON 清洗与提取器：负责剥离模型偶发附带的 Markdown 代码块围栏、
 * 从说明文本中提取唯一平衡的顶层 JSON 对象，以及修复字符串字面量内未转义的控制字符。
 */
public final class PromptDraftJsonExtractor {

    /** 构造转义输出缓冲区时预留的额外容量，减少扩容次数。 */
    private static final int ESCAPE_BUFFER_PADDING = 16;

    /** 禁止实例化工具类。 */
    private PromptDraftJsonExtractor() {
    }

    /**
     * 剥离模型输出首尾包裹的 Markdown 代码块围栏（{@code ```...```}）。
     *
     * @param candidate 已去除首尾空白的原始文本
     * @return 剥离围栏后的正文内容
     */
    public static String stripCodeFence(String candidate) {
        if (candidate == null) {
            return "";
        }
        int firstLine = candidate.indexOf('\n');
        int markerLength = PromptDraftConstants.CODE_FENCE_MARKER.length();
        if (candidate.startsWith(PromptDraftConstants.CODE_FENCE_MARKER)
                && candidate.endsWith(PromptDraftConstants.CODE_FENCE_MARKER)
                && firstLine > 0
                && firstLine < candidate.length() - markerLength) {
            return candidate.substring(firstLine + 1, candidate.length() - markerLength).strip();
        }
        return candidate;
    }

    /**
     * 从带有前后缀说明或内嵌代码块的模型回复中提取唯一平衡的顶层 JSON 对象；
     * 若未找到闭合对象或存在多个顶层对象，则返回 {@code null} 维持单对象严格契约。
     *
     * @param raw 模型原始输出文本
     * @return 提取出的单个 JSON 对象文本，无法唯一提取时返回 {@code null}
     */
    public static String extractEmbeddedJsonObject(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String target = raw;
        int fenceStart = raw.indexOf(PromptDraftConstants.CODE_FENCE_MARKER);
        if (fenceStart >= 0) {
            int fenceNewline = raw.indexOf('\n', fenceStart + PromptDraftConstants.CODE_FENCE_MARKER.length());
            int fenceEnd = fenceNewline > 0
                    ? raw.indexOf(PromptDraftConstants.CODE_FENCE_MARKER, fenceNewline + 1)
                    : -1;
            if (fenceNewline > 0 && fenceEnd > fenceNewline) {
                target = raw.substring(fenceNewline + 1, fenceEnd).strip();
            }
        }
        int start = target.indexOf('{');
        if (start < 0) {
            return null;
        }
        boolean inString = false;
        boolean escaping = false;
        int depth = 0;
        int end = -1;
        for (int i = start; i < target.length(); i++) {
            char ch = target.charAt(i);
            if (escaping) {
                escaping = false;
                continue;
            }
            if (inString) {
                if (ch == '\\') {
                    escaping = true;
                } else if (ch == '"') {
                    inString = false;
                }
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    end = i;
                    break;
                }
            }
        }
        if (end < 0) {
            return null;
        }
        // 闭合后若仍出现第二个顶层 JSON 对象起始符，则拒绝猜测，维持单对象严格契约。
        if (target.indexOf('{', end + 1) >= 0) {
            return null;
        }
        return target.substring(start, end + 1).strip();
    }

    /**
     * 将 JSON 字符串字面量内偶发未转义的原始换行、回车和制表符转义为合法 JSON 序列，不改写结构字符。
     *
     * @param json 待修复的 JSON 文本
     * @return 修复控制字符后的 JSON 文本
     */
    public static String escapeUnescapedControlCharsInStrings(String json) {
        if (json == null || json.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(json.length() + ESCAPE_BUFFER_PADDING);
        boolean inString = false;
        boolean escaping = false;
        for (int i = 0; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (escaping) {
                out.append(ch);
                escaping = false;
                continue;
            }
            if (inString) {
                if (ch == '\\') {
                    out.append(ch);
                    escaping = true;
                } else if (ch == '"') {
                    out.append(ch);
                    inString = false;
                } else if (ch == '\n') {
                    out.append("\\n");
                } else if (ch == '\r') {
                    out.append("\\r");
                } else if (ch == '\t') {
                    out.append("\\t");
                } else {
                    out.append(ch);
                }
            } else {
                if (ch == '"') {
                    inString = true;
                }
                out.append(ch);
            }
        }
        return out.toString();
    }
}
