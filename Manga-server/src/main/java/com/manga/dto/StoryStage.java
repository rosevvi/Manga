package com.manga.dto;

import com.manga.common.enums.StoryStatus;

import java.time.LocalDateTime;

public record StoryStage(StoryStatus status, String model, LocalDateTime startedAt,
                         LocalDateTime finishedAt, String error) {}
