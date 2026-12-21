package com.manga.agent.prompt;

/**
 * 单轮草稿任务自动持久化结果，用于区分已落库与未落库及说明原因。
 *
 * @param persisted 本次自动落库是否实际写入业务表
 * @param message 未落库时的可读说明
 */
public record PromptAutoApplyOutcome(
        boolean persisted,
        String message
) {

    /** 返回自动落库成功结果。 */
    public static PromptAutoApplyOutcome applied() {
        return new PromptAutoApplyOutcome(true, null);
    }

    /** 返回未自动落库结果及原因。 */
    public static PromptAutoApplyOutcome notPersisted(String message) {
        return new PromptAutoApplyOutcome(false, message);
    }
}
