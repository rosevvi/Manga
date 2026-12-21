package com.manga.service;

import com.manga.agent.generation.GenerationError;
import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.ImageGenerationConfigService;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.agent.prompt.PromptLanguage;
import com.manga.agent.prompt.VisualPromptFormatter;
import com.manga.agent.prompt.VisualPromptTemplate;
import com.manga.common.constant.ValidationConstants;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectAssetContracts;
import com.manga.entity.AssetVisual;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.MangaProject;
import com.manga.repository.ProjectAssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 资产图片生成参数构建器：
 * 负责按用户所选提交语言组装正向/负向提示词、注入项目统一画风防漂移约束与跨资产参考角色引导、
 * 执行长度分级兜底并经由 {@link ImageGenerationConfigService} 完成供应商配置冻结与参考能力校验。
 */
@Component
@RequiredArgsConstructor
public class AssetVisualGenerationSettingsBuilder {

    /** 中文负向约束拼接前缀。 */
    private static final String CHINESE_NEGATIVE_PROMPT_PREFIX = "\n\n严格避免：";

    /** 项目资产与图片项仓储。 */
    private final ProjectAssetRepository repository;
    /** 项目权限与基础信息服务。 */
    private final ProjectService projects;
    /** 生图供应商配置规范化与参考能力校验服务。 */
    private final ImageGenerationConfigService imageConfigs;
    /** 跨资产参考图角色引导解析器。 */
    private final AssetVisualReferenceResolver referenceResolver;

    /**
     * 按调用方选定的提示词语言（英文或中文）构造经冻结校验的资产图片生成参数。
     *
     * @param projectId 项目主键
     * @param visual 目标资产图片项实体
     * @param userId 发起用户主键
     * @param promptLanguage 本次提交使用的提示词语言
     * @return 规范化后的图片生成提案参数
     */
    public ImageGenerationChange build(
            long projectId,
            AssetVisual visual,
            long userId,
            PromptLanguage promptLanguage) {
        boolean useChinese = promptLanguage == PromptLanguage.ZH;
        String rawPositive = useChinese ? visual.getPromptZh() : visual.getPrompt();
        boolean useChineseNegative = useChinese && StringUtils.hasText(visual.getNegativePromptZh());
        String rawNegative = useChineseNegative ? visual.getNegativePromptZh() : visual.getNegativePrompt();
        String providerPrompt = VisualPromptFormatter.toProviderPrompt(rawPositive);
        if (visual.getProvider() == null || !StringUtils.hasText(visual.getModelName())
                || !StringUtils.hasText(providerPrompt) || visual.getImageWidth() == null || visual.getImageHeight() == null) {
            throw new BusinessException(ProjectAssetError.INVALID_VISUAL);
        }
        MangaProject project = projects.requireAccessibleProject(projectId, userId);
        ProjectArtStyleResolver.ResolvedArtStyle artStyle = ProjectArtStyleResolver.resolve(project);
        boolean pureWhiteSheet = visual.getVisualKind() != null
                && VisualPromptTemplate.forKind(visual.getVisualKind()).isPureWhiteBackground();
        ProjectArtStyleResolver.StyledImagePrompt styled = ProjectArtStyleResolver.applyToImagePrompt(
                providerPrompt, rawNegative, artStyle, pureWhiteSheet, useChinese);
        List<AssetVisualReference> savedRefs = repository.findReferences(List.of(visual.getId()));
        String promptWithRoleGuidance = referenceResolver.prependCrossReferenceRoleGuidance(
                projectId, savedRefs, styled.prompt(), useChinese);
        boolean chineseNegative = useChinese && (useChineseNegative
                || (artStyle != null && StringUtils.hasText(artStyle.negativePromptZh())));
        String finalPrompt = combinePositiveAndNegative(promptWithRoleGuidance, styled.negativePrompt(), chineseNegative);
        if (finalPrompt.length() > ValidationConstants.SHOT_IMAGE_PROMPT_MAX_LENGTH) {
            finalPrompt = combinePositiveAndNegative(styled.prompt(), styled.negativePrompt(), chineseNegative);
        }
        if (finalPrompt.length() > ValidationConstants.SHOT_IMAGE_PROMPT_MAX_LENGTH) {
            finalPrompt = combinePositiveAndNegative(providerPrompt, rawNegative, useChineseNegative);
        }
        ImageGenerationChange settings = imageConfigs.canonicalize(new ImageGenerationChange(
                null,
                visual.getProvider(),
                visual.getModelConfigId(),
                visual.getModelName(),
                finalPrompt,
                visual.getImageWidth(),
                visual.getImageHeight(),
                null), userId);
        if (!savedRefs.isEmpty()
                && !imageConfigs.supportsReferences(settings.provider(), settings.configSnapshot())) {
            throw new BusinessException(GenerationError.REFERENCES_UNSUPPORTED);
        }
        return settings;
    }

    /** 组合已清洗模块标签的正向提示词与精炼负向约束，提交给下游生图模型。 */
    private static String combinePositiveAndNegative(
            String providerPrompt,
            String negativePrompt,
            boolean chineseNegative) {
        if (!StringUtils.hasText(negativePrompt)) {
            return providerPrompt;
        }
        String prefix = chineseNegative ? CHINESE_NEGATIVE_PROMPT_PREFIX : ProjectAssetContracts.NEGATIVE_PROMPT_JOIN_PREFIX;
        return providerPrompt + prefix + negativePrompt.trim();
    }
}
