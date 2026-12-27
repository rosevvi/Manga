package com.manga.service;

import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AssetVisualReferenceItem;
import com.manga.dto.ProjectAssetContracts.SaveVisual;
import com.manga.dto.ProjectReferenceVisualOption;
import com.manga.entity.AssetVisual;
import com.manga.agent.generation.ImageReference;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.ProjectAsset;
import com.manga.repository.ProjectAssetRepository;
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
 * 产物版本与地址解析。
 */
@Component
@RequiredArgsConstructor
public class AssetVisualReferenceResolver {

    /** 项目资产与图片项仓储。 */
    private final ProjectAssetRepository repository;
    /** 媒体签名预览地址服务。 */
    private final MediaStorageService storage;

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
                    artifact.getId(),
                    owner.getId(),
                    owner.getAssetKind(),
                    owner.getDisplayName(),
                    visual.getVisualKind(),
                    visual.getDisplayName(),
                    owner.getParentAssetId(),
                    Objects.equals(owner.getPrimaryVisualId(), visual.getId()),
                    Objects.equals(styleAnchorVisualId, visual.getId()),
                    storage.previewAsset(artifact)));
        }
        options.sort(Comparator
                .comparing(ProjectReferenceVisualOption::projectStyleAnchor).reversed()
                .thenComparing(Comparator.comparing(ProjectReferenceVisualOption::primaryVisual).reversed())
                .thenComparingInt(option -> option.assetKind().ordinal())
                .thenComparingLong(ProjectReferenceVisualOption::assetId)
                .thenComparingLong(ProjectReferenceVisualOption::visualId));
        return List.copyOf(options);
    }

    /** 将选择的图片项解析为不可变产物版本和稳定地址，顺序与提示词中的图片编号保持一致。 */
    public List<ImageReference> resolveInputs(long projectId, AssetVisual visual, List<AssetVisualReference> savedRefs) {
        if (savedRefs.isEmpty()) return List.of();
        var owner = repository.findAsset(projectId, visual.getProjectAssetId()).orElseThrow();
        var items = savedRefs.stream().map(ref ->
                new AssetVisualReferenceItem(ref.getReferenceVisualId(), ref.getReferenceRole())).toList();
        var validated = validateReferences(projectId, owner, visual, items, null);
        var artifacts = repository.findArtifacts(validated.visualsById().values().stream()
                        .map(AssetVisual::getCurrentArtifactId).distinct().toList()).stream()
                .collect(Collectors.toMap(CreativeArtifact::getId, Function.identity()));
        return validated.items().stream().map(item -> {
            var ref = validated.visualsById().get(item.referenceVisualId());
            var artifact = artifacts.get(ref.getCurrentArtifactId());
            if (artifact == null || artifact.getProjectId() != projectId) throw new BusinessException(ProjectAssetError.INVALID_REFERENCE);
            return new ImageReference(ref.getId(), artifact.getId(), item.role().name(), artifact.getUrl());
        }).toList();
    }
}
