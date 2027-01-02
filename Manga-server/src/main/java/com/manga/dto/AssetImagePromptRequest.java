package com.manga.dto;

import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.AssetVisualKind;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

import static com.manga.dto.ProjectAssetContracts.MAX_REFERENCES;

/** 只描述本次创作意图。参考用途按实际发送图片的顺序排列。 */
public record AssetImagePromptRequest(
        @NotNull AssetVisualKind visualKind,
        @Size(max = 120) String displayName,
        @Size(max = 1000) String instruction,
        @Size(max = MAX_REFERENCES) List<@NotNull AssetReferenceRole> referenceRoles) {}
