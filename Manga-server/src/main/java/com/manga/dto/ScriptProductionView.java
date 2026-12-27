package com.manga.dto;

public record ScriptProductionView(long version, int editionNumber, long sourceRevision, String mode, StoryStage analysis, StoryStage writing,
                                   String summary, ProductionScript script, boolean edited, boolean ready,
                                   boolean canEdit, boolean scriptCurrent) {}
