package com.manga.dto;

import com.manga.common.enums.ProjectAssetKind;

import java.util.List;

public record AssetIdentity(long id, ProjectAssetKind assetKind, String displayName, List<String> aliases,
                            String sceneRealityType, List<String> variantStates) {}
