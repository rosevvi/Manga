package com.manga.agent.prompt;

import lombok.Builder;

/**
 * 项目级世界观、画幅与解析后的画风锚点上下文。
 */
@Builder
public record PromptProjectContext(
        /** 项目名称。 */
        String name,
        /** 项目简介与世界观时代基调。 */
        String description,
        /** 作品题材类型。 */
        String genre,
        /** 项目目标画幅比例。 */
        String aspectRatio,
        /** 项目画风标识。 */
        String artStyle,
        /** 解析后的画风中文说明（内置预设自动回填）。 */
        String artStyleDescription,
        /** 解析后的画风英文生图风格词（内置预设自动回填）。 */
        String artStyleImagePrompt
) {
}
