package com.manga.agent.prompt;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 提示词内容使用的目标语言枚举，用于统一控制生成语言与中英互译方向。
 */
@Getter
@RequiredArgsConstructor
public enum PromptLanguage {

    /** 英文提示词（用于生图/生视频模型的高精度默认输入）。 */
    EN("en", "English"),

    /** 中文文本（用于剧本镜头内容、对白、音效以及英文提示词的中文阅读译文）。 */
    ZH("zh", "中文");

    /** ISO 简写编码。 */
    private final String code;

    /** 语言展示名称。 */
    private final String displayName;

    /**
     * 判断当前语言是否为英文。
     *
     * @return 为英文时返回 {@code true}
     */
    public boolean isEnglish() {
        return this == EN;
    }

    /**
     * 判断当前语言是否为中文。
     *
     * @return 为中文时返回 {@code true}
     */
    public boolean isChinese() {
        return this == ZH;
    }
}
