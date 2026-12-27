package com.manga.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import static com.manga.common.constant.ValidationConstants.*;

public record ArtStylePresetRequest(
        @NotBlank @Size(max = PROJECT_ART_STYLE_MAX_LENGTH) String name,
        @Size(max = PROJECT_ART_STYLE_DESCRIPTION_MAX_LENGTH) String description,
        @Size(max = PROJECT_ART_STYLE_IMAGE_URL_MAX_LENGTH) String referenceImagePath,
        @NotBlank @Size(max = PROJECT_ART_STYLE_IMAGE_PROMPT_MAX_LENGTH) String imagePromptZh,
        @Size(max = PROJECT_ART_STYLE_IMAGE_PROMPT_MAX_LENGTH) String sheetStylePromptZh,
        @Size(max = PROJECT_ART_STYLE_IMAGE_PROMPT_MAX_LENGTH) String negativePromptZh,
        @NotNull @PositiveOrZero Integer sortOrder,
        @NotNull Boolean enabled
) {}
