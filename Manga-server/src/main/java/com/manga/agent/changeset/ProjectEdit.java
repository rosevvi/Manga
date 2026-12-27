package com.manga.agent.changeset;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.manga.common.enums.ProjectStatus;
import com.manga.common.enums.ProjectVisibilityScope;
import com.manga.common.enums.ProjectWorkflowStage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.Objects;

import static com.manga.common.constant.ValidationConstants.*;

/** 冻结助手提出的一项项目编辑。所有目标由已绑定项目限定。 */
public record ProjectEdit(
        /** 业务动作。 */ @NotNull Action action,
        /** 需要更新的项目基础信息。 */ @Valid Metadata metadata,
        /** 待切换到的项目工作阶段。 */ ProjectWorkflowStage workflowStage,
        /** 删除章节时的目标。 */ @Positive Long chapterId
) {
    /** 每次审批只能应用一个清晰的业务动作。 */
    @AssertTrue
    @JsonIgnore
    public boolean isActionScopeValid() {
        if (action == null) {
            return true;
        }
        long payloads = Arrays.stream(new Object[]{metadata, workflowStage, chapterId})
                .filter(Objects::nonNull).count();
        return switch (action) {
            case UPDATE_PROJECT_METADATA -> payloads == 1 && metadata != null && metadata.hasChanges();
            case SET_WORKFLOW_STAGE -> payloads == 1 && workflowStage != null;
            case DELETE_SCRIPT_CHAPTER -> payloads == 1 && chapterId != null;
        };
    }

    /** 删除和可见范围变化始终需要显式审批。 */
    public boolean requiresExplicitApproval() {
        return switch (action) {
            case DELETE_SCRIPT_CHAPTER -> true;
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
        DELETE_SCRIPT_CHAPTER("删除剧本章节");

        private final String label;
    }

    /** 仅传变更字段，未传字段和既有媒体引用保持原值。 */
    public record Metadata(
            @Size(max = PROJECT_NAME_MAX_LENGTH) String name,
            @Size(max = PROJECT_DESCRIPTION_MAX_LENGTH) String description,
            @Size(max = PROJECT_GENRE_MAX_LENGTH) String genre,
            @Size(max = PROJECT_GENRE_MAX_LENGTH) String visualTheme,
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
            return Arrays.stream(new Object[]{name, description, genre, visualTheme, aspectRatio, visibilityScope, status, artStyle,
                    artStyleDescription, artStyleImagePrompt}).anyMatch(Objects::nonNull);
        }
    }

}
