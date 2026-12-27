package com.manga.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record StoryOverviewEdit(@Valid @NotNull StoryFacts overview, long expectedRevision) {}
