package com.manga.agent.changeset;

import com.manga.common.enums.MotionDifficulty;
import com.manga.common.enums.NarrativeRealityMode;
import com.manga.common.enums.ShotDriveMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

import static com.manga.common.constant.ValidationConstants.SHOT_CAMERA_MOVEMENT_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_CONTENT_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_DIALOGUE_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_DURATION_MAX_SECONDS;
import static com.manga.common.constant.ValidationConstants.SHOT_NOTES_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_SOUND_EFFECT_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.SHOT_TYPE_MAX_LENGTH;

/**
 * 分镜提案契约（兼容 v1 扁平草稿与 Manga 2.0 导演场次、跨镜对白、起止三态及必检事件结构化落库）。
 */
public record StoryboardChangeSet(
        /** 必须属于当前项目的章节主键。 */ @NotNull @Positive Long chapterId,
        /** 本次原子追加的草稿镜头。 */ @NotEmpty @Size(max = 100) List<@NotNull @Valid Shot> shots,
        /** 可选（V2）：本次同时创建的导演场次卡与场次独立对白列表。 */ @Valid List<@NotNull @Valid SceneCard> scenes
) {
    /** 兼容 v1 两参构造调用。 */
    public StoryboardChangeSet(Long chapterId, List<Shot> shots) {
        this(chapterId, shots, null);
    }

    /** V2 场次导演卡提案项。 */
    public record SceneCard(
            @Size(max = 32) String sceneCode,
            @NotBlank @Size(max = 120) String title,
            NarrativeRealityMode realityMode,
            @Size(max = 500) String coreConflict,
            @Size(max = 200) String perspective,
            @Size(max = 300) String emotionalArc,
            @Size(max = 200) String lightingDirection,
            @Size(max = 400) String spatialAxis,
            @Size(max = 400) String allowedAdaptation,
            List<String> audienceFocusPoints,
            List<String> explicitExclusions,
            @Valid List<DialogueLine> dialogues
    ) {
    }

    /** V2 场次独立对白提案项（支持一句台词跨越多个镜头）。 */
    public record DialogueLine(
            @Size(max = 120) String speakerName,
            @Size(max = 24) String dialogueType,
            @NotBlank @Size(max = 2000) String spokenText,
            @Size(max = 120) String deliveryTone,
            @Min(0) Integer startOffsetMs,
            @Min(0) Integer endOffsetMs
    ) {
    }

    /** V2 镜头必检关键事件提案项。 */
    public record RequiredEventSpec(
            @NotBlank @Size(max = 300) String event,
            @Min(0) Integer startMs,
            @Min(0) Integer endMs,
            Boolean hardGate
    ) {
    }

    /** 允许模型提出的镜头字段（兼容 v1 与 V2 导演字段），不接受状态、图片地址或项目归属。 */
    public record Shot(
            /** 镜头标题。 */ @NotBlank @Size(max = 120) String title,
            /** 场景名称。 */ @Size(max = 120) String sceneName,
            /** 景别。 */ @Size(max = SHOT_TYPE_MAX_LENGTH) String shotType,
            /** 运镜说明。 */ @Size(max = SHOT_CAMERA_MOVEMENT_MAX_LENGTH) String cameraMovement,
            /** 建议时长，单位秒。 */ @Min(0) @Max(SHOT_DURATION_MAX_SECONDS) Integer durationSeconds,
            /** 画面描述。 */ @Size(max = SHOT_CONTENT_MAX_LENGTH) String content,
            /** 对白。 */ @Size(max = SHOT_DIALOGUE_MAX_LENGTH) String dialogue,
            /** 音效。 */ @Size(max = SHOT_SOUND_EFFECT_MAX_LENGTH) String soundEffect,
            /** 制作备注与导演演出方案。 */ @Size(max = SHOT_NOTES_MAX_LENGTH) String notes,
            /** 可选（V2）：所属场次编号（关联 SceneCard.sceneCode）。 */ @Size(max = 32) String sceneCode,
            /** 可选（V2）：单镜叙事目的（静音观看时应读懂什么）。 */ @Size(max = 300) String purpose,
            /** 可选（V2）：单镜叙事时空。 */ NarrativeRealityMode realityMode,
            /** 可选（V2）：驱动模式（默认 I2V）。 */ ShotDriveMode driveMode,
            /** 可选（V2）：动作难度分级（L1–L5）。 */ MotionDifficulty motionDifficulty,
            /** 可选（V2）：剪辑目标时长（毫秒）。 */ @Min(500) @Max(60000) Integer editDurationMs,
            /** 可选（V2）：生成时长（毫秒）。 */ @Min(1000) @Max(60000) Integer generationDurationMs,
            /** 可选（V2）：起势静态状态。 */ @Size(max = 600) String startState,
            /** 可选（V2）：核心动作变化。 */ @Size(max = 600) String coreChange,
            /** 可选（V2）：结尾停驻状态。 */ @Size(max = 600) String endState,
            /** 可选（V2）：构图必露元素。 */ List<String> mustShow,
            /** 可选（V2）：明确禁令（如听者闭口）。 */ List<String> constraints,
            /** 可选（V2）：承接上一镜锚点。 */ @Size(max = 400) String carryOverFromPrev,
            /** 可选（V2）：必检关键事件列表。 */ @Valid List<RequiredEventSpec> requiredEvents
    ) {
        /** 兼容 v1 九参构造调用。 */
        public Shot(
                String title,
                String sceneName,
                String shotType,
                String cameraMovement,
                Integer durationSeconds,
                String content,
                String dialogue,
                String soundEffect,
                String notes) {
            this(title, sceneName, shotType, cameraMovement, durationSeconds, content, dialogue, soundEffect, notes,
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        }
    }
}
