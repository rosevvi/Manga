package com.manga.dto;

import com.manga.common.enums.AssetVisualKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record ImageViewTemplateRequest(
        @NotNull AssetVisualKind visualKind,
        @NotBlank @Size(max = 60) String name,
        @NotBlank @Size(max = 2000) String prompt,
        @NotNull @PositiveOrZero Integer sortOrder,
        @NotNull Boolean enabled
) {}
