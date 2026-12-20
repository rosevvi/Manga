package com.manga.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 返回项目可选画风预设及其双语专属提示词与防漂移排斥词。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ArtStylePresetResponse(
        /** 稳定唯一标识。 */
        String key,
        /** 画风预设名称。 */
        String name,
        /** 画风预设描述。 */
        String description,
        /** 影视场景/镜头/视频共用的英文统一画风专属词。 */
        String imagePrompt,
        /** 画风参考图路径。 */
        String referenceImagePath,
        /** 影视场景/镜头/视频共用的中文统一画风专属词。 */
        String imagePromptZh,
        /** 角色/道具纯白底设定图专用的英文画风词（保留同一笔触与渲染 DNA，仅剥离环境景深）。 */
        String sheetStylePrompt,
        /** 角色/道具纯白底设定图专用的中文画风词。 */
        String sheetStylePromptZh,
        /** 防止画风漂移/混搭的英文反向排斥词。 */
        String negativePrompt,
        /** 防止画风漂移/混搭的中文反向排斥词。 */
        String negativePromptZh
) {
    /** 兼容旧 5 参构造调用。 */
    public ArtStylePresetResponse(
            String key,
            String name,
            String description,
            String imagePrompt,
            String referenceImagePath) {
        this(key, name, description, imagePrompt, referenceImagePath, null, null, null, null, null);
    }
}
