package com.manga.agent.execution;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 保存 Agent Step 最终可审计的文本结果，自动落库时同时记录持久化结果。
 */
public record AgentStepResult(
        String content,
        /** 标记携带 autoApply=true 的单轮任务是否已明确完成业务表持久化（普通任务为空）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean persisted,
        /** 自动持久化被跳过或未生效时的可读说明（成功或非自动落库任务为空）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String persistError
) {

    public AgentStepResult(String content) {
        this(content, null, null);
    }
}
