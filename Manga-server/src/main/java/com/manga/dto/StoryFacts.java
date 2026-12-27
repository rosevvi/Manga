package com.manga.dto;

import jakarta.validation.constraints.Size;

public record StoryFacts(@Size(max = 2000) String story, @Size(max = 2000) String world, @Size(max = 2000) String plot,
                         @Size(max = 2000) String characters, @Size(max = 2000) String clues) {}
