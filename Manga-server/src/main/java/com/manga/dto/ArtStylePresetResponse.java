package com.manga.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 画面媒介的中文指导与示例图，短期预览地址不作为原图保存。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ArtStylePresetResponse(
        String key,
        String name,
        String description,
        String referenceImagePath,
        String previewUrl,
        String imagePromptZh,
        String sheetStylePromptZh,
        String negativePromptZh,
        int sortOrder,
        boolean enabled
) {}
