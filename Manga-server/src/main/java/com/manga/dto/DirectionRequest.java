package com.manga.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.List;
import java.util.Map;

public record DirectionRequest(long expectedVersion, String beatId, String feedback,
                               @Positive Integer maxSeconds, @PositiveOrZero Integer referenceLimit,
                               Map<String, List<Long>> references) {}
