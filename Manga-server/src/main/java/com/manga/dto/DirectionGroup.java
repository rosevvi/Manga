package com.manga.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** 按顺序连续的剧情段共同生成一条脚本，参考图按点选顺序编号。 */
public record DirectionGroup(@NotEmpty List<@NotNull String> beatIds, @NotNull List<@NotNull Long> artifactIds) {}
