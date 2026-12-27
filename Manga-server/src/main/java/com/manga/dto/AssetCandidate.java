package com.manga.dto;

import java.time.LocalDateTime;

public record AssetCandidate(long artifactId, String url, boolean current, LocalDateTime createdAt,
                             AssetImageSnapshot generation) {}
