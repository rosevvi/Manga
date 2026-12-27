package com.manga.service.art;

/** 固定到确认时的产物，预览地址每次读取时重新签发。 */
public record StyleSample(long visualId, long artifactId, String name) {}
