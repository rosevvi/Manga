package com.manga.service.art;

import java.util.Map;

public record StyleSelection(int version, Map<StyleSlot, Long> artifacts) {}
