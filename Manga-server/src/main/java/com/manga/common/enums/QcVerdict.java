package com.manga.common.enums;

/**
 * 质量门禁审核结论，高风险或存疑场景显式转入人工复核而非静默放行。
 */
public enum QcVerdict {
    /** 全部硬门禁与关键维度验收通过。 */
    PASS,
    /** 存在硬门禁失败或明确叙事/动作缺陷，驳回并给出回退阶段。 */
    REJECT,
    /** VLM 置信度不足、发生关键遮挡或存在歧义，转入人工复核。 */
    NEEDS_HUMAN_REVIEW
}
