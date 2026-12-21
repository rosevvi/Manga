package com.manga.agent.execution;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 保存 Agent Step 最终可审计的文本结果，双语提示词起草及自动落库场景同时记录配套中文译文与持久化结果。
 */
public record AgentStepResult(
        /** 模型流产生的完整可见文本（生图/生视频提示词为纯英文主源）。 */
        String content,
        /** 可选的配套中文译文（仅双语提示词起草时返回，历史记录为空）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String contentZh,
        /** 标记携带 autoApply=true 的单轮任务是否已明确完成业务表持久化（普通任务为空）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean persisted,
        /** 自动持久化被跳过或未生效时的可读说明（成功或非自动落库任务为空）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String persistError
) {

    /** 兼容仅包含单字段结果的旧构造调用。 */
    public AgentStepResult(String content) {
        this(content, null, null, null);
    }

    /** 兼容仅包含中英双语结果的旧构造调用。 */
    public AgentStepResult(String content, String contentZh) {
        this(content, contentZh, null, null);
    }
}
