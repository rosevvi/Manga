package com.manga.common.enums;

/**
 * 候选视频按需口型同步（Lip-Sync）状态与自动跳过原因。
 * 遵循“只在真正露脸特写/中近景说话镜执行口型，蒙面、背影、画外音与远景自动跳过”的原则。
 */
public enum LipSyncStatus {
    /** 当前镜头无需口型（无关联对白或非说话镜）。 */
    NOT_REQUIRED,
    /** 说话角色处于蒙面/面纱/口罩遮挡状态，自动跳过口型同步以节省成本并防穿帮。 */
    SKIPPED_MASKED,
    /** 当前对白为画外音或反打听者镜（speakerVisible=false），自动跳过口型。 */
    SKIPPED_OFFSCREEN,
    /** 当前镜头为大远景/全景/背影/过肩背拍，嘴部像素不足，自动跳过口型。 */
    SKIPPED_WIDE_SHOT,
    /** 经门禁判定符合露脸正拍说话条件，待执行口型同步。 */
    PENDING,
    /** 口型同步完成并已生成覆盖视频产物。 */
    READY,
    /** 口型同步调用失败。 */
    FAILED
}
