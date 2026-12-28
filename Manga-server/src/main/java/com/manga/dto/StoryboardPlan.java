package com.manga.dto;

import java.util.List;

public record StoryboardPlan(String chapterSummary, List<BoardScene> scenes) {}
