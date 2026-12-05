package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.manga.common.enums.AssetVisualKind;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import static com.manga.agent.prompt.PromptDraftConstants.REQUEST_ID_MAX_LENGTH;
import static com.manga.agent.prompt.PromptDraftConstants.TRANSLATION_LANGUAGE_SAME_MESSAGE;
import static com.manga.agent.prompt.PromptDraftConstants.TRANSLATION_TEXT_MAX_LENGTH;
import static com.manga.agent.prompt.PromptDraftConstants.TRANSLATION_TEXT_TOO_LONG_MESSAGE;

/**
 * 提示词中英互译请求，支持命中已有表内中文译文直接返回，并在首次英译中完成后自动写回对应业务表。
 */
public record PromptTranslateRequest(
        /** 幂等请求标识。 */
        @NotBlank @Size(max = REQUEST_ID_MAX_LENGTH) String requestId,
        /** 对应的业务提示词字段，用于限定译文最大长度与语境规范。 */
        @NotNull PromptDraftRequest.Field field,
        /** 待翻译的源文本。 */
        @NotBlank @Size(max = TRANSLATION_TEXT_MAX_LENGTH) String sourceText,
        /** 源文本语言。 */
        @NotNull PromptLanguage sourceLanguage,
        /** 目标语言。 */
        @NotNull PromptLanguage targetLanguage,
        /** 可选的资产图片类型，便于翻译时准确保留白底/正交/三视图/空镜等专业术语。 */
        AssetVisualKind visualKind,
        /** 可选的资产图片项主键；传入时优先复用或自动回填 {@code manga_asset_visual} 的中文译文列。 */
        @Positive Long visualId,
        /** 可选的分镜镜头主键；传入时优先复用或自动回填 {@code manga_storyboard_shot} 的中文译文列。 */
        @Positive Long shotId
) {

    /** 兼容未传资源主键的旧构造调用。 */
    public PromptTranslateRequest(
            String requestId,
            PromptDraftRequest.Field field,
            String sourceText,
            PromptLanguage sourceLanguage,
            PromptLanguage targetLanguage,
            AssetVisualKind visualKind) {
        this(requestId, field, sourceText, sourceLanguage, targetLanguage, visualKind, null, null);
    }

    /** 校验源语言与目标语言不相同。 */
    @JsonIgnore
    @AssertTrue(message = TRANSLATION_LANGUAGE_SAME_MESSAGE)
    public boolean isLanguageDirectionValid() {
        return sourceLanguage == null || targetLanguage == null || sourceLanguage != targetLanguage;
    }

    /** 校验源文本长度不超过所属业务字段的上限。 */
    @JsonIgnore
    @AssertTrue(message = TRANSLATION_TEXT_TOO_LONG_MESSAGE)
    public boolean isSourceWithinFieldLimit() {
        return field == null || sourceText == null || sourceText.length() <= field.getMaxLength();
    }
}
