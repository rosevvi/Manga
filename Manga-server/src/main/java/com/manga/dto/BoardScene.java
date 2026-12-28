package com.manga.dto;

import java.util.List;

public record BoardScene(String title, String realityMode, String timeAndWeather, String coreConflict,
                         String emotionalArc, List<String> exclusions, List<BoardBeat> beats) {}
