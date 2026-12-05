package com.manga.dto;

import lombok.Builder;

/** 解析后的画风展示摘要，兼容内置预设与自定义画风。 */
@Builder
public record ProjectOverviewStyleResponse(
        /** 画风预设标识，自定义画风使用 custom。 */
        String key,
        /** 画风显示名称，自定义画风为空。 */
        String name,
        /** 是否使用项目自定义画风。 */
        boolean custom,
        /** 画风特征说明。 */
        String description,
        /** 用于图片生成的画风提示词。 */
        String imagePrompt,
        /** 画风参考图的预览地址。 */
        String referenceImageUrl
) {
}
