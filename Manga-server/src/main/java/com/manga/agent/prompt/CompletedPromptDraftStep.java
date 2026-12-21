package com.manga.agent.prompt;

/**
 * 已完成提示词草稿根步骤的输入快照与输出结果载体，供各业务领域自动持久化服务复用。
 *
 * @param snapshotJson 冻结的提示词草稿上下文快照 JSON
 * @param outputContent 经校验的模型最终输出内容
 */
public record CompletedPromptDraftStep(
        String snapshotJson,
        String outputContent
) {
}
