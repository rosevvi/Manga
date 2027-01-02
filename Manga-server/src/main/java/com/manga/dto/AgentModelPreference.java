package com.manga.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/** 清空配置后，该岗位跟随账号默认文本模型。 */
public record AgentModelPreference(@NotBlank String profileKey, @Positive Long configId) {
}
