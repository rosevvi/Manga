package com.manga.agent.changeset;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.manga.common.enums.ProjectStatus;
import com.manga.common.enums.ProjectVisibilityScope;
import com.manga.common.enums.ProjectWorkflowStage;
import com.manga.common.enums.StoryboardShotStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static com.manga.common.constant.ValidationConstants.*;

/** 冻结助手提出的一项项目编辑。所有目标由已绑定项目限定。 */
public record ProjectEdit(
        /** 业务动作。 */ @NotNull Action action,
        /** 需要更新的项目基础信息。 */ @Valid Metadata metadata,
        /** 待切换到的项目工作阶段。 */ ProjectWorkflowStage workflowStage,
        /** 删除章节时的目标。 */ @Positive Long chapterId,
        /** 更新或删除镜头时的目标。 */ @Positive Long shotId,
        /** 待修改的镜头字段。 */ @Valid Shot shot,
        /** 项目镜头的完整目标顺序。 */ @Size(min = 1, max = MAX_ORDER_SIZE) List<@NotNull @Positive Long> shotIds,
        /** 待采用产物对应的生成作业。 */ @Size(max = 36) String jobId
) {
    /** 避免在模型调用中生成无界的排序列表。 */
    public static final int MAX_ORDER_SIZE = 2000;

    /** 每次审批只能应用一个清晰的业务动作。 */
    @AssertTrue
    @JsonIgnore
    public boolean isActionScopeValid() {
        if (action == null) {
            return true;
        }
        long payloads = Arrays.stream(new Object[]{metadata, workflowStage, chapterId, shotId, shot, shotIds, jobId})
                .filter(Objects::nonNull).count();
        return switch (action) {
            case UPDATE_PROJECT_METADATA -> payloads == 1 && metadata != null && metadata.hasChanges();
            case SET_WORKFLOW_STAGE -> payloads == 1 && workflowStage != null;
            case UPDATE_STORYBOARD_SHOT -> payloads == 2 && shotId != null && shot != null && shot.hasChanges();
            case DELETE_STORYBOARD_SHOT -> payloads == 1 && shotId != null;
            case REORDER_STORYBOARD_SHOTS -> payloads == 1 && shotIds != null;
            case DELETE_SCRIPT_CHAPTER -> payloads == 1 && chapterId != null;
            case ADOPT_GENERATED_IMAGE -> payloads == 1 && jobId != null && !jobId.isBlank();
        };
    }

    /** 删除、覆盖参考图和可见范围变化始终需要显式审批。 */
    public boolean requiresExplicitApproval() {
        return switch (action) {
            case DELETE_SCRIPT_CHAPTER, DELETE_STORYBOARD_SHOT, ADOPT_GENERATED_IMAGE -> true;
            case UPDATE_PROJECT_METADATA -> metadata.visibilityScope() != null;
            default -> false;
        };
    }

    /** 工具可提出、审批服务可应用的有限动作集合。 */
    @Getter
    @RequiredArgsConstructor
    public enum Action {
        UPDATE_PROJECT_METADATA("修改项目资料"),
        SET_WORKFLOW_STAGE("切换项目阶段"),
        UPDATE_STORYBOARD_SHOT("修改分镜镜头"),
        DELETE_STORYBOARD_SHOT("删除分镜镜头"),
        REORDER_STORYBOARD_SHOTS("调整分镜排序"),
        DELETE_SCRIPT_CHAPTER("删除剧本章节"),
        ADOPT_GENERATED_IMAGE("采用生成图片为镜头参考图");

        private final String label;
    }

    /** 仅传变更字段，未传字段和既有媒体引用保持原值。 */
    public record Metadata(
            @Size(max = PROJECT_NAME_MAX_LENGTH) String name,
            @Size(max = PROJECT_DESCRIPTION_MAX_LENGTH) String description,
            @Size(max = PROJECT_GENRE_MAX_LENGTH) String genre,
            @Size(max = PROJECT_ASPECT_RATIO_MAX_LENGTH) String aspectRatio,
            ProjectVisibilityScope visibilityScope,
            ProjectStatus status,
            @Size(max = PROJECT_ART_STYLE_MAX_LENGTH) String artStyle,
            @Size(max = PROJECT_ART_STYLE_DESCRIPTION_MAX_LENGTH) String artStyleDescription,
            @Size(max = PROJECT_ART_STYLE_IMAGE_PROMPT_MAX_LENGTH) String artStyleImagePrompt
    ) {
        @AssertTrue
        @JsonIgnore
        public boolean isNonBlankName() {
            return name == null || !name.isBlank();
        }

        private boolean hasChanges() {
            return Arrays.stream(new Object[]{name, description, genre, aspectRatio, visibilityScope, status, artStyle,
                    artStyleDescription, artStyleImagePrompt}).anyMatch(Objects::nonNull);
        }
    }

    /** 带部分更新语义的镜头编辑字段。 */
    public record Shot(
            @Positive Long chapterId,
            Boolean detachChapter,
            @Size(max = SHOT_TITLE_MAX_LENGTH) String title,
            @Size(max = SHOT_SCENE_NAME_MAX_LENGTH) String sceneName,
            @Size(max = SHOT_TYPE_MAX_LENGTH) String shotType,
            @Size(max = SHOT_CAMERA_MOVEMENT_MAX_LENGTH) String cameraMovement,
            @Min(0) @Max(SHOT_DURATION_MAX_SECONDS) Integer durationSeconds,
            @Size(max = SHOT_CONTENT_MAX_LENGTH) String content,
            @Size(max = SHOT_DIALOGUE_MAX_LENGTH) String dialogue,
            @Size(max = SHOT_SOUND_EFFECT_MAX_LENGTH) String soundEffect,
            @Size(max = SHOT_NOTES_MAX_LENGTH) String notes,
            StoryboardShotStatus status,
            /** 英文视频提示词，省略时保留原稿，空字符串清空。 */
            @Size(max = SHOT_VIDEO_PROMPT_MAX_LENGTH) String videoPrompt,
            /** 对应的中文译文。省略时随原稿变更清空，原稿不变则保留；空字符串表示显式清空。 */
            @Size(max = SHOT_VIDEO_PROMPT_MAX_LENGTH) String videoPromptZh
    ) {
        /** 兼容未携带中文视频提示词译文的旧构造调用。 */
        public Shot(
                Long chapterId, Boolean detachChapter, String title, String sceneName, String shotType,
                String cameraMovement, Integer durationSeconds, String content, String dialogue,
                String soundEffect, String notes, StoryboardShotStatus status, String videoPrompt) {
            this(chapterId, detachChapter, title, sceneName, shotType, cameraMovement, durationSeconds,
                    content, dialogue, soundEffect, notes, status, videoPrompt, null);
        }

        @AssertTrue
        @JsonIgnore
        public boolean isValidPatch() {
            return (title == null || !title.isBlank()) && !(Boolean.TRUE.equals(detachChapter) && chapterId != null);
        }

        private boolean hasChanges() {
            return Arrays.stream(new Object[]{chapterId, title, sceneName, shotType, cameraMovement, durationSeconds,
                    content, dialogue, soundEffect, notes, status, videoPrompt, videoPromptZh}).anyMatch(Objects::nonNull)
                    || Boolean.TRUE.equals(detachChapter);
        }
    }
}
