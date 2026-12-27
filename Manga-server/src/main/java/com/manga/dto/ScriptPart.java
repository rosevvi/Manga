package com.manga.dto;

import java.util.List;

public record ScriptPart(Long id, String title, String source, String action, String addition,
                         List<ScriptSpeech> dialogues, boolean rendered, String synopsis) {}
