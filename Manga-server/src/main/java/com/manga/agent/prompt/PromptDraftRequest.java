package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.manga.common.enums.AssetVisualKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.List;

import static com.manga.common.constant.ValidationConstants.*;
import static com.manga.dto.ProjectAssetContracts.IMAGE_NEGATIVE_PROMPT_MAX_LENGTH;
import static com.manga.dto.ProjectAssetContracts.IMAGE_PROMPT_MAX_LENGTH;
import static com.manga.dto.ProjectAssetContracts.MAX_REFERENCES;

/** 用户当前表单中的单字段草稿，以及用于查找可信上下文的项目内标识。 */
public record PromptDraftRequest(
        @NotBlank @Size(max = 64) String requestId,
        @NotNull Field field,
        @Positive Long chapterId,
        @Positive Long assetId,
        @Positive Long visualId,
        @Positive Long shotId,
        @Valid ImageDraft image,
        @Valid ShotDraft shot
) {
    static final int DEFAULT_VIDEO_SECONDS = 5;
    static final String DEFAULT_VIDEO_ASPECT_RATIO = "16:9";

    /** 只接受与字段匹配的表单或已保存的资源。 */
    @JsonIgnore
    @AssertTrue(message = "提示词字段与图片或镜头上下文不匹配")
    public boolean isTargetValid() {
        if (field == null) return true;
        if (field.isImage()) {
            return assetId != null && shotId == null && shot == null && (image != null || visualId != null);
        }
        return assetId == null && visualId == null && image == null && (shot != null || shotId != null);
    }

    /** 最大字符数与对应的项目字段一致。 */
    @Getter
    @RequiredArgsConstructor
    public enum Field {
        IMAGE_PROMPT(true, IMAGE_PROMPT_MAX_LENGTH, false),
        IMAGE_NEGATIVE_PROMPT(true, IMAGE_NEGATIVE_PROMPT_MAX_LENGTH, false),
        SHOT_CONTENT(false, SHOT_CONTENT_MAX_LENGTH, false),
        SHOT_DIALOGUE(false, SHOT_DIALOGUE_MAX_LENGTH, true),
        SHOT_SOUND_EFFECT(false, SHOT_SOUND_EFFECT_MAX_LENGTH, true),
        VIDEO_PROMPT(false, SHOT_VIDEO_PROMPT_MAX_LENGTH, false);

        private final boolean image;
        private final int maxLength;
        private final boolean allowsEmpty;
    }

    /** 当前图片类型、尺寸和已选择的同资产参考图。 */
    public record ImageDraft(
            @NotNull AssetVisualKind visualKind,
            @Size(max = IMAGE_PROMPT_MAX_LENGTH) String prompt,
            @Size(max = IMAGE_NEGATIVE_PROMPT_MAX_LENGTH) String negativePrompt,
            @Size(max = MAX_REFERENCES) List<@NotNull @Positive Long> referenceVisualIds,
            @Positive Integer width,
            @Positive Integer height
    ) {}

    /** 镜头表单与视频面板使用的两个时长分别传入。 */
    public record ShotDraft(
            @Size(max = SHOT_TITLE_MAX_LENGTH) String title,
            @Size(max = SHOT_SCENE_NAME_MAX_LENGTH) String sceneName,
            @Size(max = SHOT_TYPE_MAX_LENGTH) String shotType,
            @Size(max = SHOT_CAMERA_MOVEMENT_MAX_LENGTH) String cameraMovement,
            @Min(0) @Max(SHOT_DURATION_MAX_SECONDS) Integer durationSeconds,
            @Size(max = SHOT_CONTENT_MAX_LENGTH) String content,
            @Size(max = SHOT_DIALOGUE_MAX_LENGTH) String dialogue,
            @Size(max = SHOT_SOUND_EFFECT_MAX_LENGTH) String soundEffect,
            @Size(max = SHOT_VIDEO_PROMPT_MAX_LENGTH) String videoPrompt,
            @Min(4) @Max(12) Integer seconds,
            @Pattern(regexp = "16:9|9:16|1:1|4:3|3:4|21:9") String aspectRatio
    ) {}
}
