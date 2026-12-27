package com.manga.service.art;

import com.manga.common.enums.AssetVisualKind;

public enum StyleSlot {
    CHARACTER, SCENE, PROP, FUSION;

    public static StyleSlot of(AssetVisualKind kind) {
        return kind == AssetVisualKind.CONTEXT ? FUSION : valueOf(kind.getAssetKind().name());
    }
}
