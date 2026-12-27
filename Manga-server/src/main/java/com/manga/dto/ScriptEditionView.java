package com.manga.dto;

import java.time.LocalDateTime;

public record ScriptEditionView(long id, int editionNumber, long sourceRevision, boolean edited,
                                LocalDateTime createdAt, String model, boolean current) {}
