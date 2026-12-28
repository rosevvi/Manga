package com.manga.dto;

/** 选择器使用的章内可用参考图，预览地址仅在读取工作台时生成。 */
public record BoardImage(long artifactId, long assetId, Long variantId, String name, String url) {}
