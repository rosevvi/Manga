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
    /** 生图合并正向与负向提示词时使用的英文分隔前缀。 */
    public static final String NEGATIVE_PROMPT_JOIN_PREFIX = "\n\nStrictly avoid: ";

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

    /** Agent 识别的一项资产。已存在的对象只建立章节引用。 */
    public record RecognizedAsset(@NotNull ProjectAssetKind assetKind, @Positive Long existingAssetId,
                                  @Valid @NotNull Fields fields) {}

    public record CreateAsset(@NotNull ProjectAssetKind assetKind, @Positive Long chapterId, @Valid @NotNull Fields fields) {}

    /** 保存或更新资产图片项及其双语提示词、模型配置与参考图关系的请求契约。 */
    public record SaveVisual(
            /** 资产图片视觉类型（如 FRONT / SIDE / TURNAROUND / SCENE_DESIGN / PROP_DESIGN）。 */
            @NotNull AssetVisualKind visualKind,
            /** 图片展示名称；留空时服务端默认回填视觉类型的中文名称。 */
            @Size(max = 120) String displayName,
            /** 资产图片正向生成提示词（纯英文主源，实际提交给生图模型）。 */
            @Size(max = IMAGE_PROMPT_MAX_LENGTH) String prompt,
            /** 资产图片负向约束提示词（纯英文主源，与正向提示词拼接后提交给生图模型）。 */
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
            /**
             * 与 {@link #prompt()} 配对的简体中文译文，仅用于前端双语查看与编辑，不直接发给生图模型。
             * 更新语义：省略（{@code null}）时，若英文 {@link #prompt()} 未变则保留库中既有中文译文，若英文已变更则自动清空旧译文防止错配；
             * 显式传入空字符串（{@code ""} 或纯空白）表示主动清空已保存的中文译文；传入非空文本则覆写保存。
             */
            @Size(max = IMAGE_PROMPT_MAX_LENGTH) String promptZh,
            /**
             * 与 {@link #negativePrompt()} 配对的简体中文译文，仅用于前端双语查看与编辑，不直接发给生图模型。
             * 更新语义：省略（{@code null}）时，若英文 {@link #negativePrompt()} 未变则保留库中既有中文译文，若英文已变更则自动清空旧译文防止错配；
             * 显式传入空字符串（{@code ""} 或纯空白）表示主动清空已保存的中文译文；传入非空文本则覆写保存。
             */
            @Size(max = IMAGE_NEGATIVE_PROMPT_MAX_LENGTH) String negativePromptZh) {

        /** 兼容未携带中文译文与参考角色字段的旧构造调用。 */
        public SaveVisual(
                AssetVisualKind visualKind, String displayName, String prompt, String negativePrompt,
                Integer imageWidth, Integer imageHeight, GenerationProviderKey provider, Long modelConfigId,
                String modelName, List<Long> referenceVisualIds) {
            this(visualKind, displayName, prompt, negativePrompt, imageWidth, imageHeight,
                    provider, modelConfigId, modelName, referenceVisualIds, null, null, null);
        }

        /** 兼容已携带中文译文但未携带参考角色列表的旧构造调用。 */
        public SaveVisual(
                AssetVisualKind visualKind, String displayName, String prompt, String negativePrompt,
                Integer imageWidth, Integer imageHeight, GenerationProviderKey provider, Long modelConfigId,
                String modelName, List<Long> referenceVisualIds, String promptZh, String negativePromptZh) {
            this(visualKind, displayName, prompt, negativePrompt, imageWidth, imageHeight,
                    provider, modelConfigId, modelName, referenceVisualIds, null, promptZh, negativePromptZh);
        }
    }

    public record AssetSummary(long id, ProjectAssetKind assetKind, String displayName) {}

    /** 采用用户实际看到的当前图片，防止弹窗打开后替换成另一张。 */
    public record ShotAssetImage(@Positive long visualId, @Positive long artifactId, @Positive long expectedProjectRevision) {}

    public record Asset(long id, ProjectAssetKind assetKind, Fields fields, Long primaryVisualId, List<Visual> visuals) {}

    /** 对外返回的资产图片项完整视图，包含英文主提示词及其持久化中文译文。 */
    public record Visual(
            /** 资产图片项主键。 */
            long id,
            /** 资产图片视觉类型。 */
            AssetVisualKind visualKind,
            /** 图片展示名称。 */
            String displayName,
            /** 资产图片正向生成提示词（英文主源，实际生图使用）。 */
            String prompt,
            /** 资产图片负向约束提示词（英文主源，实际生图使用）。 */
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
            /** 与 {@link #prompt()} 配对持久化的简体中文译文，为 {@code null} 表示尚未生成或已随英文修改清空。 */
            String promptZh,
            /** 与 {@link #negativePrompt()} 配对持久化的简体中文译文，为 {@code null} 表示尚未生成或已随英文修改清空。 */
            String negativePromptZh) {

        /** 兼容未携带中文译文与参考角色的旧构造调用。 */
        public Visual(long id, AssetVisualKind visualKind, String displayName, String prompt, String negativePrompt,
                      Integer imageWidth, Integer imageHeight, GenerationProviderKey provider, Long modelConfigId,
                      String modelName, List<Long> referenceVisualIds, Long currentArtifactId,
                      String previewUrl, LocalDateTime generatedAt, boolean busy) {
            this(id, visualKind, displayName, prompt, negativePrompt, imageWidth, imageHeight, provider,
                    modelConfigId, modelName, referenceVisualIds, List.of(), currentArtifactId, previewUrl,
                    generatedAt, busy, null, null);
        }

        /** 兼容未携带参考角色列表的旧构造调用。 */
        public Visual(long id, AssetVisualKind visualKind, String displayName, String prompt, String negativePrompt,
                      Integer imageWidth, Integer imageHeight, GenerationProviderKey provider, Long modelConfigId,
                      String modelName, List<Long> referenceVisualIds, Long currentArtifactId,
                      String previewUrl, LocalDateTime generatedAt, boolean busy,
                      String promptZh, String negativePromptZh) {
            this(id, visualKind, displayName, prompt, negativePrompt, imageWidth, imageHeight, provider,
                    modelConfigId, modelName, referenceVisualIds, List.of(), currentArtifactId, previewUrl,
                    generatedAt, busy, promptZh, negativePromptZh);
        }
    }
}
