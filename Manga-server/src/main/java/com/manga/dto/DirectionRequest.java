package com.manga.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.List;

public record DirectionRequest(long expectedVersion, String feedback,
                               @Positive Integer maxSeconds, @PositiveOrZero Integer referenceLimit,
                               @NotEmpty List<@Valid @NotNull DirectionGroup> groups) {}
