package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 起草项目级《世界美术圣经》时携带的章节摘要与原文摘录上下文。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PromptWorldBibleChapterContext(
        /** 章节序号。 */
        Integer chapterNumber,
        /** 章节标题。 */
        String title,
        /** 章节摘要。 */
        String synopsis,
        /** 章节原文裁剪摘录。 */
        String excerpt
) {
}
