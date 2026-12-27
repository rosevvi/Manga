package com.manga.dto;

import java.util.List;

public record ScriptScene(String id, String title, String location, String time, String realityMode,
                          String source, String addition, List<ScriptBlock> content) {}
