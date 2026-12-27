package com.manga.dto;

import java.util.Set;

public record StoryOverviewView(StoryFacts overview, String coverage, int completedChapters, int totalChapters,
                                long revision, Set<String> editedFields, boolean processing, boolean editable) {}
