package com.manga.agent.prompt;

import org.springframework.util.StringUtils;

import java.util.regex.Pattern;

/** 在建议稿阶段生成固定的画风段。提交生图时直接使用用户确认的全文。 */
public final class VisualPromptCompiler {
    private static final Pattern STYLE_SECTION = Pattern.compile(
            "\\h*【(?:统一画风|画风与渲染|画风与质感|画风|美术风格)】[^【\\r\\n]*\\R?");

    private VisualPromptCompiler() {}

    public static String styleLine(String core, String negative) {
        if (!StringUtils.hasText(core)) return null;
        String style = "【统一画风】" + core.strip();
        if (StringUtils.hasText(negative)) {
            style = style.replaceFirst("[。；]+$", "") + "。避免：" + negative.strip();
        }
        return style.replaceAll("\\R+", " ");
    }

    public static String compile(String content, String styleLine) {
        if (styleLine == null) return content;
        String body = STYLE_SECTION.matcher(content).replaceAll("").strip();
        return body.isEmpty() ? "" : styleLine + "\n" + body;
    }
}
