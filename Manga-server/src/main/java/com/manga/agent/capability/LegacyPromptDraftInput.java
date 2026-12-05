package com.manga.agent.capability;

import com.manga.agent.prompt.PromptDraftRequest.Field;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 首版草稿工具仅接受已保存的项目素材。 */
record LegacyPromptDraftInput(
        /** 首版支持的目标字段。 */
        @NotNull Field field,
        /** 用于收集上下文的可选章节主键。 */
        @Positive Long chapterId,
        /** 图片字段所属的资产主键。 */
        @Positive Long assetId,
        /** 已保存的资产视觉项主键。 */
        @Positive Long visualId,
        /** 已保存的分镜镜头主键。 */
        @Positive Long shotId
) {
}
