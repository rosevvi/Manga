package com.manga.service.art;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.manga.agent.prompt.ResolvedArtStyle;

import java.time.LocalDateTime;
import java.util.Map;

public record StyleEdition(int version, LocalDateTime createdAt, ResolvedArtStyle style,
                           boolean confirmed, Map<StyleSlot, StyleSample> samples) {
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public String header() {
        return style == null ? null : style.imageStyle();
    }
}
