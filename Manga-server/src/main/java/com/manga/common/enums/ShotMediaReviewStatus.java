package com.manga.common.enums;

/**
 * 关键帧与候选视频的审核结论（独立于生成状态与依赖过期标志）。
 */
public enum ShotMediaReviewStatus {
    /** 待审核。 */
    PENDING,
    /** 审核通过。 */
    APPROVED,
    /** 审核驳回，保留样本用于复盘对比。 */
    REJECTED
}
