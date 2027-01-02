package com.manga.dto;

import com.manga.common.constant.ValidationConstants;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

import static com.manga.common.constant.ValidationConstants.GENERATION_PROMPT_MAX_LENGTH;

/** 项目资产卡片、图片表单和章节资产列表的接口字段。 */
public final class ProjectAssetContracts {
    private ProjectAssetContracts() {}

    /** 单张资产图片项最多引用的同资产参考图数量。 */
    public static final int MAX_REFERENCES = 16;
    /** 资产图片正向提示词最大字符数。 */
    public static final int IMAGE_PROMPT_MAX_LENGTH = GENERATION_PROMPT_MAX_LENGTH;
    /** 资产图片负向约束提示词最大字符数。 */
    public static final int IMAGE_NEGATIVE_PROMPT_MAX_LENGTH = 1000;

    /** 资产档案表单与接口字段（场景资产额外支持归属母场景与空间方位描述）。 */
    public record Fields(
            @NotBlank @Size(max = 120) String displayName,
            @Size(max = 2000) String overview,
            @Size(max = 40) String roleLabel,
            @Size(max = 300) String identityDescription,
            @Size(max = 40) String ageGroup,
            @Size(max = 800) String appearanceDescription,
            @Size(max = 800) String costumeDescription,
            @Size(max = 300) String locationDescription,
            @Size(max = 800) String environmentDescription,
            @Size(max = 300) String lightingDescription,
            @Size(max = 300) String materialDescription,
            @Positive Long parentAssetId,
            @Size(max = WorldVisualBibleConstants.SPATIAL_RELATION_MAX_LENGTH) String spatialRelation) {

        /** 兼容未携带场景拓扑字段的旧构造调用。 */
        public Fields(
                String displayName, String overview, String roleLabel, String identityDescription,
                String ageGroup, String appearanceDescription, String costumeDescription,
                String locationDescription, String environmentDescription, String lightingDescription,
                String materialDescription) {
            this(displayName, overview, roleLabel, identityDescription, ageGroup, appearanceDescription,
                    costumeDescription, locationDescription, environmentDescription, lightingDescription,
                    materialDescription, null, null);
        }
    }

    public record CreateAsset(@NotNull ProjectAssetKind assetKind, @Positive Long chapterId, @Valid @NotNull Fields fields) {}

    /** 保存或更新资产图片项及其中文提示词、模型配置与参考图关系的请求契约。 */
    public record SaveVisual(
            /** 资产图片视觉类型（如 FRONT / SIDE / TURNAROUND / SCENE_DESIGN / PROP_DESIGN）。 */
            @NotNull AssetVisualKind visualKind,
            /** 图片展示名称；留空时服务端默认回填视觉类型的中文名称。 */
            @Size(max = 120) String displayName,
            /** 资产图片正向生成提示词（纯源，实际提交给生图模型）。 */
            @Size(max = IMAGE_PROMPT_MAX_LENGTH) String prompt,
            /** 资产图片负向约束提示词（仅记录，不追加到编辑器正文）。 */
            @Size(max = IMAGE_NEGATIVE_PROMPT_MAX_LENGTH) String negativePrompt,
            /** 目标输出宽度（像素）。 */
            @Positive Integer imageWidth,
            /** 目标输出高度（像素）。 */
            @Positive Integer imageHeight,
            /** 生图供应商标识。 */
            GenerationProviderKey provider,
            /** 关联的用户 AI 模型配置主键。 */
            @Positive Long modelConfigId,
            /** 目标生图模型编码。 */
            @Size(max = ValidationConstants.AI_MODEL_MAX_LENGTH) String modelName,
            /** 有序的参考图主键列表（支持同资产及跨资产引用，作为未传 references 时的兼容入口）。 */
            @Size(max = MAX_REFERENCES) List<@NotNull @Positive Long> referenceVisualIds,
            /** 有序的带角色参考图列表（支持同资产及跨资产引用，优先于 referenceVisualIds 生效）。 */
            @Size(max = MAX_REFERENCES) List<@NotNull @Valid AssetVisualReferenceItem> references,
            @Positive Long viewTemplateId,
            @Positive Long variantId,
            @Size(max = ValidationConstants.PROJECT_ART_STYLE_IMAGE_URL_MAX_LENGTH) String projectStyleReference) {}

    public record AssetSummary(long id, ProjectAssetKind assetKind, String displayName) {}

    public record Asset(long id, ProjectAssetKind assetKind, Fields fields, Long primaryVisualId, List<Visual> visuals,
                        List<String> aliases, String sceneRealityType, String roleImportance, List<String> sourceClues,
                        List<AssetVariantView> variants, List<AssetOccurrence> occurrences) {}

    /** 对外返回的资产图片项完整视图。 */
    public record Visual(
            /** 资产图片项主键。 */
            long id,
            /** 资产图片视觉类型。 */
            AssetVisualKind visualKind,
            /** 图片展示名称。 */
            String displayName,
            /** 资产图片正向生成提示词（仅记录）。 */
            String prompt,
            /** 资产图片负向约束提示词（仅记录）。 */
            String negativePrompt,
            /** 目标输出宽度（像素）。 */
            Integer imageWidth,
            /** 目标输出高度（像素）。 */
            Integer imageHeight,
            /** 生图供应商标识。 */
            GenerationProviderKey provider,
            /** 关联的用户 AI 模型配置主键。 */
            Long modelConfigId,
            /** 目标生图模型编码。 */
            String modelName,
            /** 有序的参考图主键列表（支持同资产及跨资产引用）。 */
            List<Long> referenceVisualIds,
            /** 有序的带角色参考图列表（与 referenceVisualIds 一一对应）。 */
            List<AssetVisualReferenceItem> references,
            /** 当前已发布图片产物主键。 */
            Long currentArtifactId,
            /** 当前产物的短期签名预览地址。 */
            String previewUrl,
            /** 当前产物的生成时间。 */
            LocalDateTime generatedAt,
            /** 当前图片项是否存在进行中的生成任务。 */
            boolean busy,
            Long viewTemplateId,
            Long variantId,
            String projectStyleReference) {}
}
