package com.manga.agent.prompt;

/**
 * 提示词上下文携带的章节标题、摘要与关键词邻域原文摘录。
 */
public record PromptChapterContext(
        /** 章节标题。 */
        String title,
        /** 章节摘要。 */
        String synopsis,
        /** 围绕当前资产或镜头场景截取的原文片段。 */
        String excerpt
) {
}
