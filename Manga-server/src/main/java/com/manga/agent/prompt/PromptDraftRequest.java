package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.AssetVisualKind;
import com.manga.dto.AssetVisualReferenceItem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.List;

import static com.manga.agent.prompt.PromptDraftConstants.ASSET_PROFILE_MAX_LENGTH;
import static com.manga.agent.prompt.PromptDraftConstants.REQUEST_ID_MAX_LENGTH;
import static com.manga.agent.prompt.PromptDraftConstants.TARGET_MISMATCH_MESSAGE;
import static com.manga.agent.prompt.PromptDraftConstants.USER_INSTRUCTION_MAX_LENGTH;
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
        /** 当前图片表单未保存草稿（类型、尺寸、参考图与已有提示词）。 */
        @Valid ImageDraft image,
        /** 可选的用户或主助手补充微调指令（例如补充道具、动作、光线或姿态要求）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Size(max = USER_INSTRUCTION_MAX_LENGTH) String userInstruction,
        /** 仅 ASSET_PROFILE 可用：为 true 时任务完成后服务端自动安全写回资产表（不覆盖并发手工修改）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean autoApply
) {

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
            return assetId == null && visualId == null && image == null;
        }
        if (field == Field.ASSET_PROFILE) {
            return assetId != null && visualId == null && image == null;
        }
        return assetId != null && (image != null || visualId != null);
    }

    @Getter
    @RequiredArgsConstructor
    public enum Field {
        /** 资产图片正向中文提示词。 */
        IMAGE_PROMPT(true, IMAGE_PROMPT_MAX_LENGTH),
        /** 资产图片负向中文约束提示词。 */
        IMAGE_NEGATIVE_PROMPT(true, IMAGE_NEGATIVE_PROMPT_MAX_LENGTH),
        /** 资产美术概念设定档案（由美术概念设计师生成的结构化 JSON，覆盖角色/场景/道具视觉设定）。 */
        ASSET_PROFILE(false, ASSET_PROFILE_MAX_LENGTH),
        /** 项目级《世界美术圣经》及场景空间拓扑（由美术概念设计师生成的结构化 JSON）。 */
        WORLD_VISUAL_BIBLE(false, WorldVisualBibleConstants.WORLD_BIBLE_MAX_LENGTH);

        private final boolean image;

        /** 字段允许的最大字符数，与数据库及接口校验上限严格一致。 */
        private final int maxLength;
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
    ) {}
}
