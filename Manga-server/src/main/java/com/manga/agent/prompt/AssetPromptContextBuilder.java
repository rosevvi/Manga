package com.manga.agent.prompt;

import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.AssetVisualReferenceItem;
import com.manga.entity.AssetVisual;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScriptChapter;
import com.manga.repository.ProjectAssetRepository;
import com.manga.service.ProjectRevisionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 资产相关提示词与概念深化上下文构建器：
 * 负责装配资产概念深化（ASSET_PROFILE）及资产图片提示词（IMAGE_PROMPT / IMAGE_NEGATIVE_PROMPT）
 * 所需的跨资产参考图、自动一致性锚点与关联场景空间拓扑上下文。
 */
@Component
@RequiredArgsConstructor
public class AssetPromptContextBuilder {

    /** 关联场景各字段裁剪上限常量。 */
    private static final int RELATED_LOCATION_MAX_CHARS = 180;
    private static final int RELATED_ENVIRONMENT_MAX_CHARS = 260;
    private static final int RELATED_LIGHTING_MAX_CHARS = 140;

    /** 项目版本与章节查询服务。 */
    private final ProjectRevisionService revisions;
    /** 项目资产与图片项仓储。 */
    private final ProjectAssetRepository assets;

    /**
     * 构建资产美术概念深化上下文：注入目标资产档案、章节原文摘录与同项目其他资产清单（用于防撞脸或同世界协同）。
     *
     * @param projectId 项目主键
     * @param request 草稿请求
     * @param projectContext 已构建的项目级上下文
     * @param autoApply 是否开启完成后自动落库
     * @return 完整的资产概念深化上下文
     */
    public PromptDraftContext buildAssetConceptContext(
            long projectId,
            PromptDraftRequest request,
            PromptProjectContext projectContext,
            boolean autoApply) {
        ProjectAsset asset = assets.findAsset(projectId, request.assetId())
                .orElseThrow(PromptContextSupport::invalidTarget);
        ProjectScriptChapter chapter = request.chapterId() == null ? null : revisions.chapter(projectId, request.chapterId());
        List<ProjectAsset> projectAssets = assets.findProject(projectId);
        List<PromptAssetContext> siblingAssets = projectAssets == null
                ? List.of()
                : projectAssets.stream()
                        .filter(candidate -> !Objects.equals(candidate.getId(), asset.getId()))
                        .sorted(Comparator
                                .comparingInt((ProjectAsset candidate) -> candidate.getAssetKind() == asset.getAssetKind() ? 0 : 1)
                                .thenComparing(ProjectAsset::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                        .limit(PromptDraftConstants.MAX_SIBLING_ASSETS)
                        .map(PromptContextSupport::toCompactSiblingAssetContext)
                        .toList();
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .chapter(PromptContextSupport.chapterContext(chapter, asset.getDisplayName()))
                .asset(PromptContextSupport.toAssetContext(asset))
                .targetAssetId(autoApply ? asset.getId() : null)
                .autoApply(autoApply ? Boolean.TRUE : null)
                .siblingAssets(siblingAssets)
                .references(List.of())
                .anchorVisuals(List.of())
                .shotAssets(List.of())
                .userInstruction(PromptContextSupport.normalizeOptional(request.userInstruction()))
                .build();
    }

    /**
     * 构建资产图片类字段上下文：包含跨资产参考图与角色说明、关联场景拓扑上下文以及同资产一致性锚点图。
     *
     * @param projectId 项目主键
     * @param project 项目实体（用于解析项目级画风锚点图）
     * @param request 草稿请求
     * @param projectContext 已构建的项目级上下文
     * @return 完整的资产图片提示词上下文
     */
    public PromptDraftContext buildImageContext(
            long projectId,
            MangaProject project,
            PromptDraftRequest request,
            PromptProjectContext projectContext) {
        ProjectAsset asset = assets.findAsset(projectId, request.assetId())
                .orElseThrow(PromptContextSupport::invalidTarget);
        AssetVisual stored = request.visualId() == null ? null : assets.findVisual(request.visualId())
                .filter(visual -> Objects.equals(visual.getProjectAssetId(), asset.getId()))
                .orElseThrow(PromptContextSupport::invalidTarget);
        ImageDraft image = request.image() == null ? savedImage(Objects.requireNonNull(stored)) : request.image();
        if (image.visualKind().getAssetKind() != asset.getAssetKind()) {
            throw PromptContextSupport.invalidTarget();
        }
        PromptAssetContext assetContext = PromptContextSupport.toAssetContext(asset);
        ProjectScriptChapter chapter = request.chapterId() == null ? null : revisions.chapter(projectId, request.chapterId());
        List<PromptReferenceContext> selectedReferences = resolveSelectedReferences(
                projectId, project, asset, request.visualId(), image);
        List<PromptReferenceContext> anchorVisuals = selectedReferences.isEmpty()
                ? autoAnchorVisuals(asset, request.visualId())
                : List.of();
        List<PromptRelatedSceneContext> relatedScenes = resolveRelatedScenes(projectId, asset, image.visualKind());
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .chapter(PromptContextSupport.chapterContext(chapter, asset.getDisplayName()))
                .asset(assetContext)
                .relatedScenes(relatedScenes)
                .references(selectedReferences)
                .anchorVisuals(anchorVisuals)
                .image(image)
                .shotAssets(List.of())
                .userInstruction(PromptContextSupport.normalizeOptional(request.userInstruction()))
                .build();
    }

    /** 从已保存图片项还原包含参考角色的图片草稿参数。 */
    private ImageDraft savedImage(AssetVisual visual) {
        List<AssetVisualReference> savedRefs = assets.findReferences(List.of(visual.getId()));
        List<Long> referenceIds = savedRefs.stream()
                .map(AssetVisualReference::getReferenceVisualId)
                .toList();
        List<AssetVisualReferenceItem> referenceItems = savedRefs.stream()
                .map(ref -> new AssetVisualReferenceItem(ref.getReferenceVisualId(), ref.getReferenceRole()))
                .toList();
        return new ImageDraft(
                visual.getVisualKind(),
                visual.getPrompt(),
                visual.getNegativePrompt(),
                referenceIds,
                referenceItems,
                visual.getImageWidth(),
                visual.getImageHeight());
    }

    /** 校验并收集用户显式选择的同项目参考图提示词上下文（支持跨资产引用并保留参考角色语义）。 */
    private List<PromptReferenceContext> resolveSelectedReferences(
            long projectId,
            MangaProject project,
            ProjectAsset targetAsset,
            Long currentVisualId,
            ImageDraft image) {
        List<AssetVisualReferenceItem> requested = resolveRequestedReferenceItems(image);
        if (requested.isEmpty()) {
            return List.of();
        }
        List<Long> ids = requested.stream().map(AssetVisualReferenceItem::referenceVisualId).toList();
        if (ids.stream().distinct().count() != ids.size() || ids.stream().anyMatch(id -> id.equals(currentVisualId))) {
            throw PromptContextSupport.invalidTarget();
        }
        List<AssetVisual> foundVisuals = assets.findVisualIds(ids);
        Set<Long> refAssetIds = foundVisuals.stream()
                .map(AssetVisual::getProjectAssetId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ProjectAsset> refAssetsById = assets.findProjectAssetsByIds(projectId, refAssetIds).stream()
                .collect(Collectors.toMap(ProjectAsset::getId, Function.identity()));
        Map<Long, AssetVisual> byId = foundVisuals.stream()
                .filter(visual -> refAssetsById.containsKey(visual.getProjectAssetId()))
                .collect(Collectors.toMap(AssetVisual::getId, Function.identity()));
        if (byId.size() != ids.size()) {
            throw PromptContextSupport.invalidTarget();
        }
        Long styleAnchorVisualId = project == null ? null : project.getStyleAnchorVisualId();
        List<PromptReferenceContext> result = new ArrayList<>(requested.size());
        for (AssetVisualReferenceItem item : requested) {
            AssetVisual refVisual = byId.get(item.referenceVisualId());
            ProjectAsset refAsset = refAssetsById.get(refVisual.getProjectAssetId());
            boolean sameAsset = Objects.equals(refAsset.getId(), targetAsset.getId());
            boolean isStyleAnchor = Objects.equals(refVisual.getId(), styleAnchorVisualId);
            AssetReferenceRole role = AssetReferenceRole.resolveDefault(
                    item.role(), sameAsset, targetAsset.getAssetKind(), refAsset.getAssetKind(), isStyleAnchor);
            String promptSummary = sameAsset
                    ? refVisual.getPrompt()
                    : PromptContextSupport.truncateOptional(
                            PromptContextSupport.stripStudioSheetBoilerplate(refVisual.getPrompt()),
                            WorldVisualBibleConstants.MAX_REFERENCE_PROMPT_SUMMARY_CHARS);
            result.add(new PromptReferenceContext(
                    refVisual.getVisualKind(),
                    refVisual.getDisplayName(),
                    promptSummary,
                    sameAsset ? refVisual.getNegativePrompt() : null,
                    refAsset.getAssetKind(),
                    refAsset.getDisplayName(),
                    role));
        }
        return List.copyOf(result);
    }

    /** 从图片草稿中提取带角色的参考列表，未传 references 时自动兼容 referenceVisualIds。 */
    private static List<AssetVisualReferenceItem> resolveRequestedReferenceItems(ImageDraft image) {
        if (image.references() != null && !image.references().isEmpty()) {
            return image.references();
        }
        if (image.referenceVisualIds() == null || image.referenceVisualIds().isEmpty()) {
            return List.of();
        }
        return image.referenceVisualIds().stream()
                .distinct()
                .map(id -> new AssetVisualReferenceItem(id, null))
                .toList();
    }

    /** 为场景资产或角色实景定妆图收集关联场景上下文（母场景 → 兄弟场景 → 子场景 → 其他场景）。 */
    private List<PromptRelatedSceneContext> resolveRelatedScenes(
            long projectId,
            ProjectAsset targetAsset,
            AssetVisualKind visualKind) {
        boolean needsSceneContext = targetAsset.getAssetKind() == ProjectAssetKind.SCENE
                || visualKind == AssetVisualKind.CONTEXT;
        if (!needsSceneContext) {
            return List.of();
        }
        List<ProjectAsset> allScenes = assets.findProjectByKind(projectId, ProjectAssetKind.SCENE);
        if (allScenes == null || allScenes.isEmpty()) {
            return List.of();
        }
        Map<Long, ProjectAsset> scenesById = allScenes.stream()
                .collect(Collectors.toMap(ProjectAsset::getId, Function.identity()));
        List<ProjectAsset> prioritized = new ArrayList<>();
        List<String> relationTypes = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        if (targetAsset.getId() != null) {
            seen.add(targetAsset.getId());
        }
        Long parentId = targetAsset.getParentAssetId();
        if (parentId != null && scenesById.containsKey(parentId) && seen.add(parentId)) {
            prioritized.add(scenesById.get(parentId));
            relationTypes.add(WorldVisualBibleConstants.RELATION_PARENT_MASTER);
        }
        if (parentId != null) {
            for (ProjectAsset candidate : allScenes) {
                if (prioritized.size() >= WorldVisualBibleConstants.MAX_RELATED_SCENES) {
                    break;
                }
                if (Objects.equals(candidate.getParentAssetId(), parentId) && seen.add(candidate.getId())) {
                    prioritized.add(candidate);
                    relationTypes.add(WorldVisualBibleConstants.RELATION_SIBLING_SAME_AREA);
                }
            }
        }
        for (ProjectAsset candidate : allScenes) {
            if (prioritized.size() >= WorldVisualBibleConstants.MAX_RELATED_SCENES) {
                break;
            }
            if (targetAsset.getId() != null
                    && Objects.equals(candidate.getParentAssetId(), targetAsset.getId())
                    && seen.add(candidate.getId())) {
                prioritized.add(candidate);
                relationTypes.add(WorldVisualBibleConstants.RELATION_CHILD_LOCATION);
            }
        }
        for (ProjectAsset candidate : allScenes) {
            if (prioritized.size() >= WorldVisualBibleConstants.MAX_RELATED_SCENES) {
                break;
            }
            if (seen.add(candidate.getId())) {
                prioritized.add(candidate);
                relationTypes.add(WorldVisualBibleConstants.RELATION_PROJECT_SCENE);
            }
        }
        if (prioritized.isEmpty()) {
            return List.of();
        }
        Map<Long, List<AssetVisual>> visualsByScene = assets.findVisuals(
                        prioritized.stream().map(ProjectAsset::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(AssetVisual::getProjectAssetId));
        List<PromptRelatedSceneContext> related = new ArrayList<>(prioritized.size());
        for (int i = 0; i < prioritized.size(); i++) {
            ProjectAsset scene = prioritized.get(i);
            List<AssetVisual> sceneVisuals = visualsByScene.getOrDefault(scene.getId(), List.of());
            boolean hasGeneratedVisual = sceneVisuals.stream().anyMatch(v -> v.getCurrentArtifactId() != null);
            String visualAnchor = PromptContextSupport.truncateOptional(
                    PromptContextSupport.resolvePrimaryVisualPrompt(scene, sceneVisuals),
                    WorldVisualBibleConstants.MAX_RELATED_SCENE_VISUAL_CHARS);
            related.add(new PromptRelatedSceneContext(
                    relationTypes.get(i),
                    scene.getDisplayName(),
                    PromptContextSupport.normalizeOptional(scene.getSpatialRelation()),
                    PromptContextSupport.truncateOptional(scene.getLocationDescription(), RELATED_LOCATION_MAX_CHARS),
                    PromptContextSupport.truncateOptional(scene.getEnvironmentDescription(), RELATED_ENVIRONMENT_MAX_CHARS),
                    PromptContextSupport.truncateOptional(scene.getLightingDescription(), RELATED_LIGHTING_MAX_CHARS),
                    visualAnchor,
                    hasGeneratedVisual));
        }
        return List.copyOf(related);
    }

    /** 当用户未手动勾选参考图时，自动收集同一资产的基准图（主形象 / 正面图 / 三视图）作为一致性锚点。 */
    private List<PromptReferenceContext> autoAnchorVisuals(ProjectAsset asset, Long currentVisualId) {
        return assets.findVisuals(List.of(asset.getId())).stream()
                .filter(visual -> !Objects.equals(visual.getId(), currentVisualId))
                .filter(visual -> StringUtils.hasText(visual.getPrompt()))
                .sorted(Comparator
                        .comparingInt((AssetVisual visual) -> PromptContextSupport.anchorPriority(asset, visual))
                        .thenComparing(AssetVisual::getId))
                .limit(PromptDraftConstants.MAX_AUTO_ANCHOR_VISUALS)
                .map(PromptContextSupport::toReferenceContext)
                .toList();
    }
}
