package com.manga.dto;

/** 优化剧本引用场次和段落，原文引用 UTF-16 起止偏移，end 不含末位。 */
public record AssetOccurrence(long variantId, String sceneId, String blockId, String quote, String origin,
                              long sourceRevision, Long editionId, Integer start, Integer end) {}
