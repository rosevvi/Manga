package com.manga.agent.generation;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/** 手动分镜视频输出选项，随提案冻结并在批准时重新校验。 */
public record VideoOutputSettings(
        @NotBlank String resolution,
        Boolean generateAudio,
        @Min(0) Integer seed,
        String promptExpansionMode
) { }
