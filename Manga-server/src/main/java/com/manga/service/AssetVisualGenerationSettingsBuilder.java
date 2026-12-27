package com.manga.service;

import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.ImageGenerationConfigService;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.entity.AssetVisual;
import com.manga.repository.ProjectAssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;

/** 按编辑器保存的原文和有序参考图冻结生图请求。 */
@Component
@RequiredArgsConstructor
public class AssetVisualGenerationSettingsBuilder {

    private final ProjectAssetRepository repository;
    private final ImageGenerationConfigService imageConfigs;
    private final AssetVisualReferenceResolver referenceResolver;

    public ImageGenerationChange build(long projectId, AssetVisual visual, long userId) {
        if (visual.getProvider() == null || !StringUtils.hasText(visual.getModelName())
                || !StringUtils.hasText(visual.getPrompt()) || visual.getImageWidth() == null || visual.getImageHeight() == null) {
            throw new BusinessException(ProjectAssetError.INVALID_VISUAL);
        }
        var savedRefs = repository.findReferences(List.of(visual.getId()));
        var references = referenceResolver.resolveInputs(projectId, visual, savedRefs);
        return imageConfigs.canonicalize(new ImageGenerationChange(
                visual.getProvider(), visual.getModelConfigId(), visual.getModelName(),
                visual.getPrompt(), visual.getImageWidth(), visual.getImageHeight(), null, references), userId);
    }
}
