package com.manga.agent.prompt;

import org.springframework.util.StringUtils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 基于对白字数/词数、分镜标注时长与画面动作密度估算推荐的视频生成秒数（4–12 秒）。
 */
public final class VideoDurationAdvisor {

    /** Agnes 支持的最短视频秒数。 */
    public static final int MIN_SECONDS = 4;

    /** Agnes 支持的最长视频秒数。 */
    public static final int MAX_SECONDS = 12;

    /** 缺少对白与时长线索时的默认秒数。 */
    public static final int DEFAULT_SECONDS = PromptDraftConstants.DEFAULT_VIDEO_SECONDS;

    /** 中文影视自然语速（字/秒）。 */
    private static final double CJK_CHARS_PER_SECOND = 4.0;

    /** 英文影视自然语速（词/秒）。 */
    private static final double ENGLISH_WORDS_PER_SECOND = 2.5;

    /** 对白前后起承留白（秒）。 */
    private static final double SPEECH_MARGIN_SECONDS = 1.0;

    /** 匹配常见说话人前缀（如“角色名：”或“旁白:”）。 */
    private static final Pattern SPEAKER_PREFIX = Pattern.compile("(?m)^\\s*[^\\s:：\"“”「」『』]{1,12}\\s*[:：]\\s*");

    /** 匹配中文汉字。 */
    private static final Pattern CJK_CHAR = Pattern.compile("[\\u4e00-\\u9fff]");

    /** 匹配英文/数字单词。 */
    private static final Pattern ENGLISH_WORD = Pattern.compile("[A-Za-z0-9]+(?:'[A-Za-z]+)?");

    private VideoDurationAdvisor() {
    }

    /**
     * 计算当前分镜镜头推荐的视频生成时长（限定在 4–12 秒范围内）。
     *
     * @param dialogue 分镜对白
     * @param durationSeconds 分镜表单标注时长
     * @param content 分镜画面内容描述
     * @return 推荐视频时长（秒）
     */
    public static int recommendSeconds(String dialogue, Integer durationSeconds, String content) {
        int base = (durationSeconds != null && durationSeconds > 0)
                ? clamp(durationSeconds)
                : DEFAULT_SECONDS;

        int contentHint = 0;
        if (StringUtils.hasText(content)) {
            int length = content.strip().length();
            if (length >= 140) {
                contentHint = 7;
            } else if (length >= 75) {
                contentHint = 6;
            }
        }

        int speechNeeded = estimateSpeechSeconds(dialogue);
        int combined = Math.max(base, Math.max(contentHint, speechNeeded));
        return clamp(combined);
    }

    /** 估算完整说完对白所需的最小整数秒数（含前后呼吸停顿），无对白返回 0。 */
    public static int estimateSpeechSeconds(String dialogue) {
        if (!StringUtils.hasText(dialogue)) {
            return 0;
        }
        String spoken = SPEAKER_PREFIX.matcher(dialogue.strip()).replaceAll("");
        int cjkCount = countMatches(CJK_CHAR, spoken);
        int englishWords = countMatches(ENGLISH_WORD, spoken);
        if (cjkCount == 0 && englishWords == 0) {
            return 0;
        }
        double rawSeconds = (cjkCount / CJK_CHARS_PER_SECOND)
                + (englishWords / ENGLISH_WORDS_PER_SECOND)
                + SPEECH_MARGIN_SECONDS;
        return (int) Math.ceil(rawSeconds);
    }

    private static int countMatches(Pattern pattern, String text) {
        int count = 0;
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static int clamp(int seconds) {
        return Math.max(MIN_SECONDS, Math.min(MAX_SECONDS, seconds));
    }
}
