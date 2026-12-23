package com.manga.common.enums;

/**
 * 导演场次对白 TTS 干声合成状态。
 */
public enum TtsSynthesisStatus {
    /** 待合成（尚未生成对白干声或文本已修改需重新合成）。 */
    PENDING,
    /** 已合成且已测得精确音频时长。 */
    READY,
    /** 合成失败（供应商错误或未配置可用音色）。 */
    FAILED
}
