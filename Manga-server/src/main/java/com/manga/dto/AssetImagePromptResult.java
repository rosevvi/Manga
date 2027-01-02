package com.manga.dto;

/** 仅回填本图。若用户要求的形态尚未建档，则不绑定已有形态。 */
public record AssetImagePromptResult(String prompt, Long variantId) {}
