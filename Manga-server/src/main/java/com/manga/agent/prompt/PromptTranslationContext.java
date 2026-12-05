package com.manga.agent.prompt;

import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.common.enums.AssetVisualKind;
import lombok.Builder;

/**
 * 提示词双语互译模式使用的受控输入上下文，同时携带可选的资产/镜头主键用于完成后自动回填中文列。
 */
@Builder
public record PromptTranslationContext(
        /** 对应的业务提示词字段。 */
        Field field,
        /** 待翻译源文本。 */
        String sourceText,
        /** 源语言。 */
        PromptLanguage sourceLanguage,
        /** 目标语言。 */
        PromptLanguage targetLanguage,
        /** 可选资产图片类型上下文。 */
        AssetVisualKind visualKind,
        /** 可选资产图片项主键（用于翻译完成后回填表内中文译文列）。 */
        Long visualId,
        /** 可选分镜镜头主键（用于翻译完成后回填表内中文译文列）。 */
        Long shotId
) {
}
