package com.manga.agent.application;

/**
 * 单批异步提示词草稿子任务在有界同步等待窗口结束后的汇总结果。
 *
 * @param submittedCount 本批成功提交的子任务总数
 * @param succeededCount 在同步窗口内确认落库成功的子任务数
 * @param stillRunningCount 达到同步等待上限后仍在后台继续执行的子任务数
 */
public record PromptDraftSyncBatchResult(
        int submittedCount,
        int succeededCount,
        int stillRunningCount
) {

    /**
     * 返回空批次汇总结果。
     *
     * @return 提交数、成功数与后台运行数均为 0 的汇总对象
     */
    public static PromptDraftSyncBatchResult empty() {
        return new PromptDraftSyncBatchResult(0, 0, 0);
    }

    /**
     * 判断本批是否至少有一个子任务在同步等待窗口内确认落库成功。
     *
     * @return 成功落库数大于 0 时返回 {@code true}
     */
    public boolean anySucceeded() {
        return succeededCount > 0;
    }
}
