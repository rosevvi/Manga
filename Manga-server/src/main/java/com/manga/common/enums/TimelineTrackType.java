package com.manga.common.enums;

/**
 * 多轨精剪时间线轨道类型。
 */
public enum TimelineTrackType {
    /** 视频主轨（按镜头已采纳候选及各自独立裁切区间拼接）。 */
    VIDEO,
    /** 角色对白干声轨（支持 J-Cut / L-Cut 跨镜落点）。 */
    DIALOGUE,
    /** 环境音与动作音效轨。 */
    SFX,
    /** 背景音乐轨（支持对白触发自动闪避 sidechaincompress）。 */
    BGM,
    /** 字幕轨（自动生成 SRT 并可选 FFmpeg 烧录）。 */
    SUBTITLE
}
