package com.manga.dto;

import com.manga.common.enums.ProjectAssetKind;

import java.util.List;

public record AssetDesignInput(long assetId, long variantId, long revision, ProjectAssetKind assetKind,
                               String displayName, String sceneRealityType, ProjectAssetContracts.Fields fields,
                               List<String> aliases, List<String> sourceClues, List<AssetOccurrence> occurrences,
                               String stateName, String clue, String relation, String actions, String baseDescription) {}
