package com.manga.agent.execution;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 保存 Agent Step 最终可审计的文本结果，双语提示词起草场景同时记录配套中文译文。
 */
public record AgentStepResult(
        /** 模型流产生的完整可见文本（生图/生视频提示词为纯英文主源）。 */
        String content,
        /** 可选的配套中文译文（仅双语提示词起草时返回，历史记录为空）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String contentZh
) {

    /** 兼容仅包含单字段结果的旧构造调用。 */
    public AgentStepResult(String content) {
        this(content, null);
    }
}
