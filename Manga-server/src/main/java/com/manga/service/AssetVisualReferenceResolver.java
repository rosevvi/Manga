package com.manga.service;

import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AssetVisualReferenceItem;
import com.manga.dto.ProjectAssetContracts.SaveVisual;
import com.manga.dto.ProjectReferenceVisualOption;
import com.manga.entity.AssetVisual;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationMediaObject;
import com.manga.entity.ProjectAsset;
import com.manga.repository.GenerationMediaObjectRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.service.storage.GeneratedMediaFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 资产图片参考图解析与校验协作者：
 * 负责同资产及跨资产参考图校验、角色语义推导、持久化行构建、项目参考图候选查询、
 * 产物物理文件解析以及提交多图模型前的跨资产角色引导词拼装。
 */
@Component
@RequiredArgsConstructor
public class AssetVisualReferenceResolver {

    /** 项目资产与图片项仓储。 */
    private final ProjectAssetRepository repository;
    /** 媒体签名预览地址服务。 */
    private final MediaStorageService storage;
    /** 物理生成对象仓储。 */
    private final GenerationMediaObjectRepository mediaObjects;

    /**
     * 校验参考图列表（允许引用同项目任意已生图资产），并推导每条引用的有效参考角色。
     *
     * @param projectId 所属项目主键
     * @param ownerAsset 当前目标资产
     * @param ownerVisual 当前目标图片项（新建时 id 可为空）
     * @param requested 有序参考项请求列表
     * @param styleAnchorVisualId 当前项目画风锚点图片项主键（可为空）
     * @return 已校验并附带角色解析结果的参考图集合
     */
    public ValidatedAssetReferences validateReferences(
            long projectId,
            ProjectAsset ownerAsset,
            AssetVisual ownerVisual,
            List<AssetVisualReferenceItem> requested,
            Long styleAnchorVisualId) {
        if (requested == null || requested.isEmpty()) {
            return new ValidatedAssetReferences(List.of(), Map.of(), Map.of());
        }
        List<Long> ids = requested.stream().map(AssetVisualReferenceItem::referenceVisualId).toList();
        if (ids.stream().distinct().count() != ids.size()) {
            throw new BusinessException(ProjectAssetError.INVALID_REFERENCE);
        }
        List<AssetVisual> foundVisuals = repository.findVisualIds(ids);
        Set<Long> referencedAssetIds = foundVisuals.stream()
                .map(AssetVisual::getProjectAssetId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ProjectAsset> refAssetsById = repository.findProjectAssetsByIds(projectId, referencedAssetIds).stream()
                .collect(Collectors.toMap(ProjectAsset::getId, Function.identity()));
        Map<Long, AssetVisual> validVisualsById = foundVisuals.stream()
                .filter(ref -> refAssetsById.containsKey(ref.getProjectAssetId())
                        && !Objects.equals(ref.getId(), ownerVisual.getId())
                        && ref.getCurrentArtifactId() != null)
                .collect(Collectors.toMap(AssetVisual::getId, Function.identity()));
        if (validVisualsById.size() != ids.size()) {
            throw new BusinessException(ProjectAssetError.INVALID_REFERENCE);
        }
        List<AssetVisualReferenceItem> resolvedItems = new ArrayList<>(requested.size());
        for (AssetVisualReferenceItem item : requested) {
            AssetVisual refVisual = validVisualsById.get(item.referenceVisualId());
            ProjectAsset refAsset = refAssetsById.get(refVisual.getProjectAssetId());
            boolean sameAsset = Objects.equals(refAsset.getId(), ownerAsset.getId());
            boolean isStyleAnchor = Objects.equals(refVisual.getId(), styleAnchorVisualId);
            AssetReferenceRole role = AssetReferenceRole.resolveDefault(
                    item.role(), sameAsset, ownerAsset.getAssetKind(), refAsset.getAssetKind(), isStyleAnchor);
            resolvedItems.add(new AssetVisualReferenceItem(item.referenceVisualId(), role));
        }
        return new ValidatedAssetReferences(List.copyOf(resolvedItems), validVisualsById, refAssetsById);
    }

    /**
     * 优先提取带角色的参考列表，未传入时回退读取 {@code referenceVisualIds}。
     *
     * @param request 保存资产图片项请求
     * @return 归一化后的有序参考项列表
     */
    public List<AssetVisualReferenceItem> extractRequestedReferences(SaveVisual request) {
        if (request.references() != null) {
            return request.references();
        }
        if (request.referenceVisualIds() == null || request.referenceVisualIds().isEmpty()) {
            return List.of();
        }
        return request.referenceVisualIds().stream()
                .map(id -> new AssetVisualReferenceItem(id, null))
                .toList();
    }

    /**
     * 构造带作用角色与展示顺序的持久化参考关系行列表。
     *
     * @param visualId 当前图片项主键
     * @param items 已校验的有序参考项列表
     * @param actor 操作者标识
     * @return 待写入数据库的关联实体列表
     */
    public List<AssetVisualReference> buildReferenceRows(
            long visualId,
            List<AssetVisualReferenceItem> items,
            String actor) {
        List<AssetVisualReference> rows = new ArrayList<>(items.size());
        for (int index = 0; index < items.size(); index++) {
            AssetVisualReferenceItem item = items.get(index);
            var row = new AssetVisualReference();
            row.setVisualId(visualId);
            row.setReferenceVisualId(item.referenceVisualId());
            row.setReferenceRole(item.role() == null ? AssetReferenceRole.SUBJECT : item.role());
            row.setDisplayOrder(index);
            row.setCreatedBy(actor);
            row.setUpdatedBy(actor);
            rows.add(row);
        }
        return rows;
    }

    /**
     * 查询项目内全部已生成产物的资产图片项，按画风锚点、基准图与资产类别排序，供跨资产参考选择器使用。
     *
     * @param projectId 项目主键
     * @param styleAnchorVisualId 当前项目画风锚点图片项主键（可为空）
     * @return 排序后的参考图候选清单
     */
    public List<ProjectReferenceVisualOption> buildReferenceVisualOptions(long projectId, Long styleAnchorVisualId) {
        List<ProjectAsset> projectAssets = repository.findProject(projectId);
        if (projectAssets.isEmpty()) {
            return List.of();
        }
        Map<Long, ProjectAsset> assetsById = projectAssets.stream()
                .collect(Collectors.toMap(ProjectAsset::getId, Function.identity()));
        List<AssetVisual> readyVisuals = repository.findVisuals(assetsById.keySet()).stream()
                .filter(visual -> visual.getCurrentArtifactId() != null)
                .toList();
        if (readyVisuals.isEmpty()) {
            return List.of();
        }
        List<Long> artifactIds = readyVisuals.stream()
                .map(AssetVisual::getCurrentArtifactId)
                .distinct()
                .toList();
        Map<Long, CreativeArtifact> artifactsById = repository.findArtifacts(artifactIds).stream()
                .collect(Collectors.toMap(CreativeArtifact::getId, Function.identity()));
        List<ProjectReferenceVisualOption> options = new ArrayList<>(readyVisuals.size());
        for (AssetVisual visual : readyVisuals) {
            ProjectAsset owner = assetsById.get(visual.getProjectAssetId());
            CreativeArtifact artifact = artifactsById.get(visual.getCurrentArtifactId());
            if (owner == null || artifact == null || !StringUtils.hasText(artifact.getUrl())) {
                continue;
            }
            options.add(new ProjectReferenceVisualOption(
                    visual.getId(),
                    owner.getId(),
                    owner.getAssetKind(),
                    owner.getDisplayName(),
                    visual.getVisualKind(),
                    visual.getDisplayName(),
                    owner.getParentAssetId(),
                    Objects.equals(owner.getPrimaryVisualId(), visual.getId()),
                    Objects.equals(styleAnchorVisualId, visual.getId()),
                    storage.previewGeneratedMedia(artifact.getUrl())));
        }
        options.sort(Comparator
                .comparing(ProjectReferenceVisualOption::projectStyleAnchor).reversed()
                .thenComparing(Comparator.comparing(ProjectReferenceVisualOption::primaryVisual).reversed())
                .thenComparingInt(option -> option.assetKind().ordinal())
                .thenComparingLong(ProjectReferenceVisualOption::assetId)
                .thenComparingLong(ProjectReferenceVisualOption::visualId));
        return List.copyOf(options);
    }

    /**
     * 提交生图模型前解析当前图片项所引用参考图的最新物理 PNG 媒体对象，保留用户选择顺序。
     *
     * @param projectId 项目主键
     * @param ownerAsset 所属资产实体
     * @param visual 目标图片项实体
     * @return 按参考顺序排列的物理媒体对象列表
     */
    public List<GenerationMediaObject> resolveReferenceMedia(
            long projectId,
            ProjectAsset ownerAsset,
            AssetVisual visual) {
        List<AssetVisualReference> savedRefs = repository.findReferences(List.of(visual.getId()));
        if (savedRefs.isEmpty()) {
            return List.of();
        }
        List<AssetVisualReferenceItem> items = savedRefs.stream()
                .map(ref -> new AssetVisualReferenceItem(ref.getReferenceVisualId(), ref.getReferenceRole()))
                .toList();
        ValidatedAssetReferences validated = validateReferences(projectId, ownerAsset, visual, items, null);
        Map<Long, CreativeArtifact> artifacts = repository.findArtifacts(validated.visualsById().values().stream()
                        .map(AssetVisual::getCurrentArtifactId).distinct().toList()).stream()
                .collect(Collectors.toMap(CreativeArtifact::getId, Function.identity()));
        List<Long> mediaIds = artifacts.values().stream()
                .map(CreativeArtifact::getMediaObjectId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, GenerationMediaObject> objects = mediaObjects.findAll(mediaIds).stream()
                .collect(Collectors.toMap(GenerationMediaObject::getId, Function.identity()));
        return validated.items().stream().map(item -> {
            AssetVisual refVisual = validated.visualsById().get(item.referenceVisualId());
            CreativeArtifact artifact = refVisual == null ? null : artifacts.get(refVisual.getCurrentArtifactId());
            if (artifact == null || artifact.getProjectId() != projectId
                    || !GeneratedMediaFormat.PNG.mimeType().equals(artifact.getMediaType())
                    || artifact.getMediaObjectId() == null || !objects.containsKey(artifact.getMediaObjectId())) {
                throw new BusinessException(ProjectAssetError.INVALID_REFERENCE);
            }
            return objects.get(artifact.getMediaObjectId());
        }).toList();
    }

    /**
     * 当待提交的生图请求包含跨资产画风锚点或场景联动参考图时，按发送顺序在提示词前部注入清晰的角色指令。
     *
     * @param projectId 项目主键
     * @param savedRefs 已保存的有序参考图关联
     * @param styledPrompt 已完成画风锁定的正向提示词
     * @param chinese 是否使用中文提交
     * @return 注入参考角色引导后的正向提示词
     */
    public String prependCrossReferenceRoleGuidance(
            long projectId,
            List<AssetVisualReference> savedRefs,
            String styledPrompt,
            boolean chinese) {
        if (savedRefs == null || savedRefs.isEmpty() || !StringUtils.hasText(styledPrompt)) {
            return styledPrompt;
        }
        boolean hasCrossRole = savedRefs.stream().anyMatch(ref -> {
            AssetReferenceRole role = ref.getReferenceRole();
            return role == AssetReferenceRole.STYLE_ANCHOR || role == AssetReferenceRole.WORLD_ENV;
        });
        if (!hasCrossRole) {
            return styledPrompt;
        }
        List<Long> refVisualIds = savedRefs.stream().map(AssetVisualReference::getReferenceVisualId).toList();
        Map<Long, AssetVisual> refVisuals = repository.findVisualIds(refVisualIds).stream()
                .collect(Collectors.toMap(AssetVisual::getId, Function.identity()));
        Set<Long> refAssetIds = refVisuals.values().stream()
                .map(AssetVisual::getProjectAssetId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ProjectAsset> refAssets = repository.findProjectAssetsByIds(projectId, refAssetIds).stream()
                .collect(Collectors.toMap(ProjectAsset::getId, Function.identity()));
        StringBuilder guide = new StringBuilder(chinese ? "参考图使用规范：" : "Reference image guidance: ");
        int index = 1;
        for (AssetVisualReference ref : savedRefs) {
            AssetVisual refVisual = refVisuals.get(ref.getReferenceVisualId());
            ProjectAsset refAsset = refVisual == null ? null : refAssets.get(refVisual.getProjectAssetId());
            AssetReferenceRole role = ref.getReferenceRole() == null ? AssetReferenceRole.SUBJECT : ref.getReferenceRole();
            String sourceLabel = refAsset == null
                    ? (refVisual == null ? "" : refVisual.getDisplayName())
                    : refAsset.getDisplayName();
            if (chinese) {
                guide.append("参考图").append(index)
                        .append("（").append(role.getDisplayName());
                if (StringUtils.hasText(sourceLabel)) {
                    guide.append("·").append(sourceLabel);
                }
                guide.append("）：").append(role.getPromptInstructionZh());
            } else {
                guide.append("Reference Image ").append(index)
                        .append(" (").append(role.name());
                if (StringUtils.hasText(sourceLabel)) {
                    guide.append(" - ").append(sourceLabel);
                }
                guide.append("): ").append(role.getPromptInstructionEn()).append(" ");
            }
            index++;
        }
        return guide.toString().strip() + "\n" + styledPrompt;
    }
}
