package com.manga.dto;

import java.util.List;

/** 剧情段只保存原稿内容编号，动作、发话人和对白始终从对应制作稿读取。 */
public record BoardBeat(String id, String title, int durationSeconds, String purpose, String summary,
                        String carryOver, boolean joinPrevious, List<String> blockIds, List<BoardAsset> assets) {}
