package com.manga.dto;

import java.util.List;

public record AgentModelSetting(String profileKey, String displayName, String description,
                                Long configId, List<Long> availableConfigIds) {
}
