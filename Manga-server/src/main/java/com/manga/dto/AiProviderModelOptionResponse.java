package com.manga.dto;

/** 可在 AI 配置中选择的上游模型。 */
public record AiProviderModelOptionResponse(
        /** 可保存为 defaultModel 的模型编码。 */
        String id,
        /** 供应商提供的显示名称，缺省时使用模型编码。 */
        String name
) {
}
