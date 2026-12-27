package com.manga.dto;

import com.manga.common.constant.WorldVisualBibleConstants;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 用户给一类资产指定的起草方向与可选画风参考。 */
public record AssetArtGuide(
        @Size(max = WorldVisualBibleConstants.SECTION_MAX_LENGTH) String instruction,
        @Positive Long visualId
) {}
