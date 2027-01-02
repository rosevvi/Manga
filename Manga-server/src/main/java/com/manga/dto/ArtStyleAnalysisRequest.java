package com.manga.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import static com.manga.common.constant.ValidationConstants.PROJECT_ART_STYLE_IMAGE_URL_MAX_LENGTH;

public record ArtStyleAnalysisRequest(
        @NotBlank @Size(max = PROJECT_ART_STYLE_IMAGE_URL_MAX_LENGTH) String imageUrl,
        @Positive long modelConfigId
) {
}
