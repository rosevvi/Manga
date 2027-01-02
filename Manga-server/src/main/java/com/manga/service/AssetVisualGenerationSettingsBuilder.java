package com.manga.service;

import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.ImageGenerationConfigService;
import com.manga.agent.generation.ImageReference;
import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.entity.AssetVisual;
import com.manga.repository.ProjectAssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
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
        var references = new ArrayList<>(referenceResolver.resolveInputs(projectId, visual, savedRefs));
        if (visual.getProjectStyleReference() != null) {
            references.add(new ImageReference(null, null, AssetReferenceRole.STYLE_ANCHOR.name(), visual.getProjectStyleReference()));
        }
        return imageConfigs.canonicalize(new ImageGenerationChange(
                visual.getProvider(), visual.getModelConfigId(), visual.getModelName(),
                promptWithReferences(visual.getPrompt(), references), visual.getImageWidth(), visual.getImageHeight(), null, references), userId);
    }

    /** 用实际发送顺序生成唯一的用途行，直接调用生图接口也能拿到相同的图片编号。 */
    private String promptWithReferences(String prompt, List<ImageReference> references) {
        String body = prompt.replaceFirst("(?:^|\\r?\\n)【参考图用途】@图片1[^\\r\\n]*\\z", "");
        if (references.isEmpty()) return body;
        var roles = references.stream().map(ref -> AssetReferenceRole.valueOf(ref.role())).toList();
        var result = new StringBuilder(body).append("\n【参考图用途】");
        AssetReferenceRole.promptUses(roles).forEach((tag, use) -> result.append(tag).append(use));
        return result.toString();
    }
}
