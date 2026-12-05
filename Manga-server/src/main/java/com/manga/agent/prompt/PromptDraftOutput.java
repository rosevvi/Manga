package com.manga.agent.prompt;

/**
 * 提示词设计师校验通过后的结构化输出，包含主文本与可选配套中文译文。
 */
public record PromptDraftOutput(
        /** 主文本结果（生图/生视频字段为纯英文，剧本字段为中文）。 */
        String value,
        /** 可选的配套中文译文，仅双语提示词起草时返回。 */
        String valueZh
) {
}
