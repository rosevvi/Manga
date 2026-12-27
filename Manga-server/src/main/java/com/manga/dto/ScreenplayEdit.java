package com.manga.dto;

import jakarta.validation.constraints.Size;

public record ScreenplayEdit(long expectedVersion, @Size(max = 4000) String feedback, ProductionScript script) {}
