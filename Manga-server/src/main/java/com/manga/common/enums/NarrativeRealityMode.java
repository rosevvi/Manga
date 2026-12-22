package com.manga.common.enums;

/**
 * 导演场次或单镜头的叙事时空模式，用于严格区分实景物理空间与回忆/识海/幻觉空间。
 */
public enum NarrativeRealityMode {
    /** 实景当下物理空间。 */
    PHYSICAL,
    /** 回忆或闪回片段。 */
    FLASHBACK,
    /** 识海、镜内空间或精神世界。 */
    INNER_SPACE,
    /** 幻觉或梦境。 */
    HALLUCINATION,
    /** 画外音驱动的蒙太奇组合。 */
    VOICEOVER_MONTAGE
}
