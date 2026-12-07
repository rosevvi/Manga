package com.manga.agent.changeset;

/** 审批结果的决策来源，用于审计和任务展示。 */
public enum ApprovalSource {
    /** 用户在页面执行了审批。 */
    MANUAL,
    /** 按本轮授权自动批准。 */
    PREAUTHORIZED,
    /** 页面媒体任务直接提交生成。 */
    DIRECT_MEDIA,
    /** 页面分镜系统任务直接生成并保存。 */
    DIRECT_STORYBOARD
}
