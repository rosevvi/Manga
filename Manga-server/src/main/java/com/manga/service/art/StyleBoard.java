package com.manga.service.art;

import java.util.List;
import java.util.Map;

public record StyleBoard(List<StyleEdition> editions, Map<Long, String> previews, boolean changed) {}
