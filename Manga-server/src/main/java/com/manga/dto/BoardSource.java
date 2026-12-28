package com.manga.dto;

/** 分镜和导演共用同一版制作稿。明确使用原文时，内容编号记录原文起止偏移。 */
public record BoardSource(long projectId, long chapterId, long userId, String projectName, String chapterTitle,
                          StoryFacts overview, ProductionScript script, boolean original) {}
