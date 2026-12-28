package com.manga.dto;

import java.util.List;

/** artifactIds 是本段的参考图顺序。script 可直接复制，endState 交给下一段。 */
public record DirectorScript(String beatId, int durationSeconds, List<Long> artifactIds, String script, String endState) {}
