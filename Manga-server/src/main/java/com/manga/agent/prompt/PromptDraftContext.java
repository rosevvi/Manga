package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.agent.prompt.PromptDraftRequest.ShotDraft;
import lombok.Builder;

import java.util.List;

/**
 * 提示词起草模式使用的可信聚合上下文，涵盖项目画风、章节摘录、资产设定、参考图锚点、相邻镜头与分镜表单。
 */
@Builder
public record PromptDraftContext(
        /** 目标生成字段。 */
        Field field,
        /** 项目世界观、画幅与解析后的画风设定。 */
        PromptProjectContext project,
        /** 可选章节标题、摘要与关键词摘录。 */
        PromptChapterContext chapter,
        /** 资产设定详情（资产图字段非空）。 */
        PromptAssetContext asset,
        /** 用户显式勾选的同资产参考图提示词上下文。 */
        List<PromptReferenceContext> references,
        /** 未手动选择参考图时自动回填的同资产一致性基准图提示词上下文。 */
        List<PromptReferenceContext> anchorVisuals,
        /** 当前图片项表单设置（类型、尺寸与已有草稿）。 */
        ImageDraft image,
        /** 当前分镜镜头表单设置。 */
        ShotDraft shot,
        /** 镜头匹配到的章节关联资产视觉摘要。 */
        List<PromptShotAssetContext> shotAssets,
        /** 上一个分镜镜头的轻量级连续性摘要（仅镜头字段有值）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PromptShotNeighborContext previousShot,
        /** 下一个分镜镜头的轻量级连续性摘要（仅镜头字段有值）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PromptShotNeighborContext nextShot,
        /** 根据对白与动作密度估算的推荐视频时长（秒，4–12）。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Integer recommendedSeconds,
        /** 用户或主助手附加的即时微调说明。 */
        String userInstruction
) {
}
