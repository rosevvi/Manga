package com.manga.agent.application;

import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.common.enums.AssetVisualKind;
import lombok.Builder;

import java.util.List;

/**
 * 项目管理助手调用提示词设计师时的结构化草稿命令，统一通过 {@link #builder()} 按字段名构造，避免长位置参数错位。
 */
@Builder
public record DirectorPromptDraftCommand(
        /** 目标提示词字段。 */
        PromptDraftRequest.Field field,
        /** 可选章节主键。 */
        Long chapterId,
        /** 资产图字段必填的项目资产主键。 */
        Long assetId,
        /** 可选已保存资产图片项主键。 */
        Long visualId,
        /** 新建资产图片项时指定的图片视觉类型。 */
        AssetVisualKind visualKind,
        /** 可选同资产参考图主键列表。 */
        List<Long> referenceVisualIds,
        /** 可选输出宽度像素。 */
        Integer width,
        /** 可选输出高度像素。 */
        Integer height,
        /** 镜头字段必填的镜头主键。 */
        Long shotId,
        /** 可选用户对话补充微调要求。 */
        String userInstruction
) {
}
