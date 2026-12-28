package com.manga.dto;

import com.manga.agent.domain.CreativeRunStatus;
import com.manga.entity.ChapterAssetWork;

public record ChapterAssetAttempt(String runId, CreativeRunStatus status, String errorMessage,
                                  ChapterAssetWork progress) {}
