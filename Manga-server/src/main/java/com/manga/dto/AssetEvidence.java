package com.manga.dto;

import java.util.List;

/** 按章节保存本次识别的证据及本章涉及的形态。 */
public record AssetEvidence(List<String> sourceClues, List<AssetOccurrence> occurrences, List<Long> variantIds) {
    public static final AssetEvidence EMPTY = new AssetEvidence(List.of(), List.of(), List.of());
}
