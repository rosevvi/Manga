package com.manga.agent.prompt;

import java.time.Duration;

import static com.manga.common.constant.ValidationConstants.GENERATION_PROMPT_MAX_LENGTH;

/**
 * 集中维护提示词草稿生成、上下文提取、双语互译与主助手同步等待相关的常量与限制。
 */
public final class PromptDraftConstants {

    /** 幂等请求标识最大长度。 */
    public static final int REQUEST_ID_MAX_LENGTH = 64;

    /** 单次上下文附带的章节原文最大摘录字符数。 */
    public static final int CHAPTER_EXCERPT_CHARS = 1_800;

    /** 命中关键词时向前保留的章节上下文字符数。 */
    public static final int CHAPTER_EXCERPT_BEFORE_MATCH = 300;

    /** 镜头提示词上下文最多关联的章节资产数量。 */
    public static final int MAX_SHOT_ASSETS = 10;

    /** 镜头视频提示词最多携带的参考素材提示数量（含首尾帧、参考图与参考音频）。 */
    public static final int MAX_VIDEO_REFERENCES = 12;

    /** 相邻镜头摘要字段最大字符数，避免挤占主镜头上下文预算。 */
    public static final int MAX_NEIGHBOR_TEXT_CHARS = 240;

    /** 未手动指定参考图时，自动回填同资产一致性锚点图的最大数量。 */
    public static final int MAX_AUTO_ANCHOR_VISUALS = 2;

    /** 用户或主助手附加的即时微调指令最大长度。 */
    public static final int USER_INSTRUCTION_MAX_LENGTH = 1_000;

    /** 待翻译源文本最大字符数。 */
    public static final int TRANSLATION_TEXT_MAX_LENGTH = GENERATION_PROMPT_MAX_LENGTH;

    /** 镜头视频默认时长（秒）。 */
    public static final int DEFAULT_VIDEO_SECONDS = 5;

    /** 镜头视频默认画幅比例。 */
    public static final String DEFAULT_VIDEO_ASPECT_RATIO = "16:9";

    /** 主助手工具同步等待提示词草稿完成的最长等待时长。 */
    public static final Duration DIRECTOR_SYNC_WAIT_TIMEOUT = Duration.ofSeconds(45);

    /** 主助手同步等待草稿结果时的轮询间隔（毫秒）。 */
    public static final long DIRECTOR_SYNC_POLL_INTERVAL_MILLIS = 250L;

    /** 模型结构化 JSON 返回对象中的唯一/主文本字段名。 */
    public static final String JSON_VALUE_FIELD = "value";

    /** 双语提示词起草模式下模型同步返回的中文译文字段名。 */
    public static final String JSON_ZH_FIELD = "zh";

    /** 模型偶发输出的代码块围栏前缀与后缀标记。 */
    public static final String CODE_FENCE_MARKER = "```";

    /** 纯白无影底标准十六进制色值常量。 */
    public static final String PURE_WHITE_HEX = "#FFFFFF";

    /** 模型未返回合法字段草稿时的统一错误提示。 */
    public static final String INVALID_RESULT_MESSAGE = "AI 未返回符合字段要求的提示词草稿，可以重新生成";

    /** 提示词字段与传入目标资源不匹配时的校验提示。 */
    public static final String TARGET_MISMATCH_MESSAGE = "提示词字段与图片或镜头上下文不匹配";

    /** 源语言与目标语言相同时的校验提示。 */
    public static final String TRANSLATION_LANGUAGE_SAME_MESSAGE = "源语言与目标语言不能相同";

    /** 待翻译源文本超出目标字段长度上限时的校验提示。 */
    public static final String TRANSLATION_TEXT_TOO_LONG_MESSAGE = "待翻译文本超出对应字段的最大字符限制";

    /** 禁止实例化常量类。 */
    private PromptDraftConstants() {
    }
}
