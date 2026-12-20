package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.agent.generation.VideoGenerationMode;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.AssetVisualKind;
import com.manga.dto.AssetVisualReferenceItem;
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

import static com.manga.agent.prompt.PromptDraftConstants.ASSET_PROFILE_MAX_LENGTH;
import static com.manga.agent.prompt.PromptDraftConstants.MAX_VIDEO_REFERENCES;
import static com.manga.agent.prompt.PromptDraftConstants.REQUEST_ID_MAX_LENGTH;
import static com.manga.agent.prompt.PromptDraftConstants.TARGET_MISMATCH_MESSAGE;
import static com.manga.agent.prompt.PromptDraftConstants.USER_INSTRUCTION_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_CAMERA_MOVEMENT_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_CONTENT_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_DIALOGUE_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_DURATION_MAX_SECONDS;
import static com.manga.common.constant.ValidationConstants.SHOT_IMAGE_PROMPT_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_NOTES_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_SCENE_NAME_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_SOUND_EFFECT_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_TITLE_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_TYPE_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_VIDEO_PROMPT_MAX_LENGTH;
import static com.manga.dto.ProjectAssetContracts.IMAGE_NEGATIVE_PROMPT_MAX_LENGTH;
import static com.manga.dto.ProjectAssetContracts.IMAGE_PROMPT_MAX_LENGTH;
import static com.manga.dto.ProjectAssetContracts.MAX_REFERENCES;

/**
 * 用户当前表单或项目管理助手提交的单字段草稿请求，携带用于收集可信上下文的项目内资源标识与可选即时微调要求。
 */
public record PromptDraftRequest(
        /** 幂等请求标识。 */
        @NotBlank @Size(max = REQUEST_ID_MAX_LENGTH) String requestId,
        /** 待起草的目标业务字段。 */
        @NotNull Field field,
        /** 可选章节主键，用于提取相关原文摘录与章节资产。 */
        @Positive Long chapterId,
        /** 资产图片字段必填的所属项目资产主键。 */
        @Positive Long assetId,
        /** 可选已保存资产图片项主键；新建图片项时可为空并通过 {@code image} 传入草稿参数。 */
        @Positive Long visualId,
        /** 镜头字段可选的已保存镜头主键。 */
        @Positive Long shotId,
        /** 当前图片表单未保存草稿（类型、尺寸、参考图与已有提示词）。 */
        @Valid ImageDraft image,
        /** 当前分镜表单未保存草稿。 */
        @Valid ShotDraft shot,
        /** 可选的用户或主助手补充微调指令（例如补充道具、动作、光线或姿态要求）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Size(max = USER_INSTRUCTION_MAX_LENGTH) String userInstruction,
        /** 仅 ASSET_PROFILE 可用：为 true 时任务完成后服务端自动安全写回资产表（不覆盖并发手工修改）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean autoApply
) {

    /** 兼容未传 {@code userInstruction} 与 {@code autoApply} 的旧调用方构造。 */
    public PromptDraftRequest(
            String requestId,
            Field field,
            Long chapterId,
            Long assetId,
            Long visualId,
            Long shotId,
            ImageDraft image,
            ShotDraft shot) {
        this(requestId, field, chapterId, assetId, visualId, shotId, image, shot, null, null);
    }

    /** 兼容未传 {@code autoApply} 的旧调用方构造。 */
    public PromptDraftRequest(
            String requestId,
            Field field,
            Long chapterId,
            Long assetId,
            Long visualId,
            Long shotId,
            ImageDraft image,
            ShotDraft shot,
            String userInstruction) {
        this(requestId, field, chapterId, assetId, visualId, shotId, image, shot, userInstruction, null);
    }

    /** 只接受与字段类型匹配的表单草稿或已保存资源标识。 */
    @JsonIgnore
    @AssertTrue(message = TARGET_MISMATCH_MESSAGE)
    public boolean isTargetValid() {
        if (field == null) {
            return true;
        }
        if (Boolean.TRUE.equals(autoApply) && field != Field.ASSET_PROFILE && field != Field.WORLD_VISUAL_BIBLE) {
            return false;
        }
        if (field == Field.WORLD_VISUAL_BIBLE) {
            return assetId == null && visualId == null && image == null && shotId == null && shot == null;
        }
        if (field == Field.ASSET_PROFILE) {
            return assetId != null && shotId == null && shot == null && visualId == null && image == null;
        }
        if (field.isImage()) {
            return assetId != null && shotId == null && shot == null && (image != null || visualId != null);
        }
        return assetId == null && visualId == null && image == null && (shot != null || shotId != null);
    }

    /**
     * 平台支持 AI 起草的字段枚举，统一声明资源域、字符上限、空值策略与默认输出语言。
     */
    @Getter
    @RequiredArgsConstructor
    public enum Field {
        /** 资产图片正向英文提示词。 */
        IMAGE_PROMPT(true, IMAGE_PROMPT_MAX_LENGTH, false, PromptLanguage.EN),
        /** 资产图片负向英文约束提示词。 */
        IMAGE_NEGATIVE_PROMPT(true, IMAGE_NEGATIVE_PROMPT_MAX_LENGTH, false, PromptLanguage.EN),
        /** 资产美术概念设定档案（由美术概念设计师生成的结构化 JSON，覆盖角色/场景/道具视觉设定）。 */
        ASSET_PROFILE(false, ASSET_PROFILE_MAX_LENGTH, false, PromptLanguage.ZH),
        /** 项目级《世界美术圣经》及场景空间拓扑（由美术概念设计师生成的结构化 JSON）。 */
        WORLD_VISUAL_BIBLE(false, WorldVisualBibleConstants.WORLD_BIBLE_MAX_LENGTH, false, PromptLanguage.ZH),
        /** 分镜静态生图英文提示词。 */
        SHOT_IMAGE_PROMPT(false, SHOT_IMAGE_PROMPT_MAX_LENGTH, false, PromptLanguage.EN),
        /** 分镜画面内容描述（中文剧本字段）。 */
        SHOT_CONTENT(false, SHOT_CONTENT_MAX_LENGTH, false, PromptLanguage.ZH),
        /** 分镜对白文本（中文剧本字段）。 */
        SHOT_DIALOGUE(false, SHOT_DIALOGUE_MAX_LENGTH, true, PromptLanguage.ZH),
        /** 分镜声音与音效描述（中文剧本字段）。 */
        SHOT_SOUND_EFFECT(false, SHOT_SOUND_EFFECT_MAX_LENGTH, true, PromptLanguage.ZH),
        /** 镜头视觉演出方案（由视觉演出导演生成的中文导演演出单，存入镜头 notes）。 */
        SHOT_STAGING(false, SHOT_NOTES_MAX_LENGTH, false, PromptLanguage.ZH),
        /** 分镜视频英文提示词。 */
        VIDEO_PROMPT(false, SHOT_VIDEO_PROMPT_MAX_LENGTH, false, PromptLanguage.EN);

        /** 是否属于项目资产图片项字段；false 表示属于分镜镜头字段。 */
        private final boolean image;

        /** 字段允许的最大字符数，与数据库及接口校验上限严格一致。 */
        private final int maxLength;

        /** 是否允许返回空字符串（如无对白、无音效场景）。 */
        private final boolean allowsEmpty;

        /** 默认生成语言（生图与生视频提示词默认纯英文，剧本内容默认中文）。 */
        private final PromptLanguage defaultLanguage;
    }

    /** 当前图片类型、尺寸和已选择的参考图草稿（支持同资产及跨资产带角色引用）。 */
    public record ImageDraft(
            /** 资产图片视觉类型。 */
            @NotNull AssetVisualKind visualKind,
            /** 已有或编辑中的正向提示词。 */
            @Size(max = IMAGE_PROMPT_MAX_LENGTH) String prompt,
            /** 已有或编辑中的负向约束提示词。 */
            @Size(max = IMAGE_NEGATIVE_PROMPT_MAX_LENGTH) String negativePrompt,
            /** 已勾选的参考图主键列表（未传 references 时的兼容入口）。 */
            @Size(max = MAX_REFERENCES) List<@NotNull @Positive Long> referenceVisualIds,
            /** 已勾选的带角色参考图列表（优先于 referenceVisualIds 生效）。 */
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            @Size(max = MAX_REFERENCES) List<@NotNull @Valid AssetVisualReferenceItem> references,
            /** 目标输出宽度像素。 */
            @Positive Integer width,
            /** 目标输出高度像素。 */
            @Positive Integer height
    ) {
        /** 兼容未传带角色参考图列表的旧构造调用。 */
        public ImageDraft(
                AssetVisualKind visualKind,
                String prompt,
                String negativePrompt,
                List<Long> referenceVisualIds,
                Integer width,
                Integer height) {
            this(visualKind, prompt, negativePrompt, referenceVisualIds, null, width, height);
        }
    }

    /** 镜头表单与视频/图片面板共享的镜头上下文草稿。 */
    public record ShotDraft(
            /** 镜头标题。 */
            @Size(max = SHOT_TITLE_MAX_LENGTH) String title,
            /** 镜头场景名称。 */
            @Size(max = SHOT_SCENE_NAME_MAX_LENGTH) String sceneName,
            /** 镜头景别。 */
            @Size(max = SHOT_TYPE_MAX_LENGTH) String shotType,
            /** 镜头运镜方式。 */
            @Size(max = SHOT_CAMERA_MOVEMENT_MAX_LENGTH) String cameraMovement,
            /** 分镜标注时长（秒）。 */
            @Min(0) @Max(SHOT_DURATION_MAX_SECONDS) Integer durationSeconds,
            /** 分镜画面内容描述。 */
            @Size(max = SHOT_CONTENT_MAX_LENGTH) String content,
            /** 分镜对白。 */
            @Size(max = SHOT_DIALOGUE_MAX_LENGTH) String dialogue,
            /** 分镜声音与音效。 */
            @Size(max = SHOT_SOUND_EFFECT_MAX_LENGTH) String soundEffect,
            /** 镜头视频提示词。 */
            @Size(max = SHOT_VIDEO_PROMPT_MAX_LENGTH) String videoPrompt,
            /** 视频生成目标秒数（4–15 秒）。 */
            @Min(4) @Max(15) Integer seconds,
            /** 视频或镜头目标画幅比例。 */
            @Pattern(regexp = "16:9|9:16|1:1|4:3|3:4|21:9") String aspectRatio,
            /** 分镜导演备注（可选）。 */
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Size(max = SHOT_NOTES_MAX_LENGTH) String notes,
            /** 当前视频生成模式（TEXT / KEYFRAME / REFERENCE），用于精准绑定首尾帧或参考素材写法。 */
            @JsonInclude(JsonInclude.Include.NON_NULL)
            VideoGenerationMode videoMode,
            /** 当前已绑定的视频参考素材列表（含 @PictureN / @AudioN / @FirstFrame / @LastFrame 标记与说明）。 */
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            @Size(max = MAX_VIDEO_REFERENCES) List<@NotNull @Valid VideoReferenceHint> videoReferences
    ) {
        /** 兼容未传导演备注与视频参考信息的旧构造调用。 */
        public ShotDraft(
                String title,
                String sceneName,
                String shotType,
                String cameraMovement,
                Integer durationSeconds,
                String content,
                String dialogue,
                String soundEffect,
                String videoPrompt,
                Integer seconds,
                String aspectRatio) {
            this(title, sceneName, shotType, cameraMovement, durationSeconds, content, dialogue,
                    soundEffect, videoPrompt, seconds, aspectRatio, null, null, null);
        }
    }

    /** 视频面板已选定的参考素材元信息，供 AI 在提示词中准确引用对应 @ 标记。 */
    public record VideoReferenceHint(
            /** 提示词引用标记（如 @Picture1、@Audio1、@FirstFrame、@LastFrame）。 */
            @NotBlank @Size(max = 32) String token,
            /** 参考类型（IMAGE / AUDIO / FIRST_FRAME / LAST_FRAME）。 */
            @NotBlank @Size(max = 24) String kind,
            /** 素材可读名称（如角色资产名、设定图名或音频文件名）。 */
            @Size(max = 120) String label
    ) {
    }
}
