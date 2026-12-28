package com.manga.dto;

import java.util.List;

public record BoardView(long version, boolean ready, boolean editable, boolean stale, String productionMode,
                        int editionNumber, ProductionScript source, StoryboardPlan plan, List<BoardImage> images,
                        List<DirectorScript> scripts, StoryStage planning, StoryStage directing,
                        String currentBeatId, int completed, int total) {}
