package com.manga.dto;

import java.util.List;

/** 一条视频脚本只保存一次，beatIds 记录它完整覆盖的剧情段。 */
public record DirectorScript(List<String> beatIds, int durationSeconds, List<Long> artifactIds, String script, String endState) {}
