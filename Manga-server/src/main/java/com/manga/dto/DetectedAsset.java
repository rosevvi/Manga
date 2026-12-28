package com.manga.dto;

import com.manga.common.enums.ProjectAssetKind;

import java.util.List;

/** 剧本识别结果。模型提供引用位置，持久化的来源和版本由服务端确定。 */
public record DetectedAsset(ProjectAssetKind assetKind, Long matchedExistingAssetId, String displayName,
                            List<String> aliases, String sceneRealityType, String roleImportance, String overview,
                            List<String> sourceClues, List<DetectedVariant> variantStates,
                            List<DetectedOccurrence> occurrences) {}
