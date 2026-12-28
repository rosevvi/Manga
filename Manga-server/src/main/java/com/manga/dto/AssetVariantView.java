package com.manga.dto;

import java.util.List;

public record AssetVariantView(long id, String stateName, String clue, String relation, String actions,
                               String description, List<String> anchors, boolean edited, long revision) {}
