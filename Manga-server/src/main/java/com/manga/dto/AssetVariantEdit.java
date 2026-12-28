package com.manga.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record AssetVariantEdit(long expectedRevision, @NotBlank @Size(max = 12000) String description,
                               @Size(max = 12) List<@NotBlank @Size(max = 500) String> anchors,
                               @Size(max = 2000) String relation, @Size(max = 2000) String actions) {}
