package com.manga.common.enums;

/** BLOCKED 仅在前面章节的解析中断时向用户展示。 */
public enum StoryStatus {
    PENDING, RUNNING, COMPLETED, FAILED, STALE, SKIPPED, BLOCKED
}
