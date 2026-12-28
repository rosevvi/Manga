package com.manga.dto;

import jakarta.validation.constraints.NotNull;

public record DirectorScriptEdit(long expectedVersion, @NotNull DirectorScript script) {}
