package com.manga.common.enums;

/**
 * 质量控制审核记录的评估来源（用于将人工盲审标准与 VLM 辅助预测配对校准）。
 */
public enum QcReviewerType {
    /** 创作者或审片员人工门禁验收（作为校准真值基线）。 */
    HUMAN,
    /** 多模态 VLM 模型辅助初筛与预警。 */
    VLM
}
