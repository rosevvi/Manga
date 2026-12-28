package com.manga.agent.application;

/** 已创建的导入章节。在同一事务中登记解析和编剧任务。 */
public record ChapterImported(long projectId, long chapterId, long userId, Long turnId) {}
