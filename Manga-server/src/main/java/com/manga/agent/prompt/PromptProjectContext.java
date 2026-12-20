package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.dto.WorldVisualBible;
import lombok.Builder;

/**
 * 项目级世界观、画幅、统一画风专属词与《世界美术圣经》上下文。
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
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
        /** 项目画风中文名称。 */
        String artStyleName,
        /** 解析后的画风中文说明（内置预设自动回填）。 */
        String artStyleDescription,
        /** 解析后的影视/场景/视频统一英文画风专属词。 */
        String artStyleImagePrompt,
        /** 解析后的影视/场景/视频统一中文画风专属词。 */
        String artStyleImagePromptZh,
        /** 解析后的白底设定图专用英文画风词。 */
        String artStyleSheetPrompt,
        /** 解析后的白底设定图专用中文画风词。 */
        String artStyleSheetPromptZh,
        /** 解析后的防画风漂移英文排斥词。 */
        String artStyleNegativePrompt,
        /** 解析后的防画风漂移中文排斥词。 */
        String artStyleNegativePromptZh,
        /** 项目级《世界美术圣经》结构化规范（已建立时注入）。 */
        WorldVisualBible worldVisualBible
) {
}
