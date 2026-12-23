package com.manga.common.enums;

/**
 * 多轨时间线 FFmpeg 成片导出状态。
 */
public enum TimelineExportStatus {
    /** 编排草稿态，尚未发起成片导出。 */
    DRAFT,
    /** 正在执行服务端 FFmpeg 合成渲染。 */
    EXPORTING,
    /** 服务端 FFmpeg 已合成真实 MP4 成片并入库。 */
    READY,
    /** 宿主环境未安装 FFmpeg，已生成完整可执行的 FFmpeg filter_complex 脚本与 SRT 字幕包。 */
    SCRIPT_ONLY,
    /** 导出过程中发生异常。 */
    FAILED
}
