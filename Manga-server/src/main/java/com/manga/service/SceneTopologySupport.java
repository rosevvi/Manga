package com.manga.service;

import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.dto.SceneTopologyItemResponse;
import com.manga.dto.WorldBibleSceneTopologyPatch;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.ProjectAsset;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 纯领域场景空间拓扑计算器：集中处理场景母子无环检测、母场景归属校验、AI 拓扑补丁规划、
 * 场景视图装配以及统一的资产名称归一化规则，供 {@link WorldVisualBibleService} 与 {@link ProjectAssetService} 复用。
 */
public final class SceneTopologySupport {

    /** 禁止实例化工具类。 */
    private SceneTopologySupport() {
    }

    /**
     * 检查将 {@code childId} 挂载到 {@code proposedParentId} 下是否会造成父子循环或超出安全层级深度。
     *
     * @param scenesById 项目场景索引
     * @param childId 待更新子场景主键
     * @param proposedParentId 候选母场景主键
     * @return 会形成环路或超出安全深度时返回 {@code true}
     */
    public static boolean wouldCreateCycle(Map<Long, ProjectAsset> scenesById, long childId, long proposedParentId) {
        Long cursor = proposedParentId;
        int steps = 0;
        while (cursor != null && steps < WorldVisualBibleConstants.MAX_TOPOLOGY_DEPTH) {
            if (Objects.equals(cursor, childId)) {
                return true;
            }
            ProjectAsset parent = scenesById.get(cursor);
            cursor = parent == null ? null : parent.getParentAssetId();
            steps++;
        }
        return cursor != null;
    }

    /**
     * 校验场景的归属母场景必须属于当前项目的场景资产、不能自引用且不能构成循环归属。
     *
     * @param projectId 所属项目主键
     * @param currentAssetId 当前场景资产主键（新建时可为空）
     * @param candidateParentId 候选母场景主键（为空表示顶层场景）
     * @param projectScenes 项目内全部场景资产列表
     * @return 校验通过后的母场景主键
     */
    public static Long validateParentScene(
            Long projectId,
            Long currentAssetId,
            Long candidateParentId,
            List<ProjectAsset> projectScenes) {
        if (candidateParentId == null) {
            return null;
        }
        if (projectId == null || Objects.equals(currentAssetId, candidateParentId)) {
            throw new BusinessException(ProjectAssetError.INVALID_VISUAL,
                    WorldVisualBibleConstants.INVALID_PARENT_SCENE_MESSAGE, HttpStatus.BAD_REQUEST);
        }
        Map<Long, ProjectAsset> scenesById = projectScenes.stream()
                .collect(Collectors.toMap(ProjectAsset::getId, Function.identity()));
        if (!scenesById.containsKey(candidateParentId)) {
            throw new BusinessException(ProjectAssetError.INVALID_VISUAL,
                    WorldVisualBibleConstants.INVALID_PARENT_SCENE_MESSAGE, HttpStatus.BAD_REQUEST);
        }
        if (currentAssetId != null && wouldCreateCycle(scenesById, currentAssetId, candidateParentId)) {
            throw new BusinessException(ProjectAssetError.INVALID_VISUAL,
                    WorldVisualBibleConstants.INVALID_PARENT_SCENE_MESSAGE, HttpStatus.BAD_REQUEST);
        }
        return candidateParentId;
    }

    /**
     * 根据 AI 识别出的拓扑建议计算需要落库的场景更新列表：
     * 仅按精确归一化名称匹配、拒绝自引用与父子环路，且不覆盖用户已手工指定的母场景归属与空间描述。
     *
     * @param scenes 项目内现有场景资产列表
     * @param patches AI 产出的拓扑建议列表
     * @return 实际发生变更且无环的更新指令列表
     */
    public static List<SceneTopologyUpdate> planTopologyPatches(
            List<ProjectAsset> scenes,
            List<WorldBibleSceneTopologyPatch> patches) {
        if (scenes == null || scenes.isEmpty() || patches == null || patches.isEmpty()) {
            return List.of();
        }
        Map<String, ProjectAsset> byNormalizedName = new HashMap<>(scenes.size());
        Map<Long, ProjectAsset> byId = new HashMap<>(scenes.size());
        Map<Long, Long> effectiveParents = new HashMap<>(scenes.size());
        Map<Long, String> effectiveRelations = new HashMap<>(scenes.size());
        for (ProjectAsset scene : scenes) {
            byId.put(scene.getId(), scene);
            effectiveParents.put(scene.getId(), scene.getParentAssetId());
            effectiveRelations.put(scene.getId(), normalizeSpatialRelation(scene.getSpatialRelation()));
            if (StringUtils.hasText(scene.getDisplayName())) {
                byNormalizedName.putIfAbsent(normalizeName(scene.getDisplayName()), scene);
            }
        }
        List<SceneTopologyUpdate> updates = new ArrayList<>();
        for (WorldBibleSceneTopologyPatch patch : patches) {
            if (patch == null || !StringUtils.hasText(patch.sceneName())) {
                continue;
            }
            ProjectAsset target = byNormalizedName.get(normalizeName(patch.sceneName()));
            if (target == null) {
                continue;
            }
            long targetId = target.getId();
            Long currentParentId = effectiveParents.get(targetId);
            Long candidateParentId = currentParentId;
            if (candidateParentId == null && StringUtils.hasText(patch.parentSceneName())) {
                ProjectAsset parent = byNormalizedName.get(normalizeName(patch.parentSceneName()));
                if (parent != null
                        && !Objects.equals(parent.getId(), targetId)
                        && !wouldCreateCycleByParentMap(effectiveParents, targetId, parent.getId())) {
                    candidateParentId = parent.getId();
                }
            }
            String currentRelation = effectiveRelations.get(targetId);
            String candidateRelation = StringUtils.hasText(currentRelation)
                    ? currentRelation
                    : normalizeSpatialRelation(patch.spatialRelation());
            boolean parentChanged = !Objects.equals(currentParentId, candidateParentId);
            boolean relationChanged = !Objects.equals(currentRelation, candidateRelation);
            if (parentChanged || relationChanged) {
                effectiveParents.put(targetId, candidateParentId);
                effectiveRelations.put(targetId, candidateRelation);
                updates.add(new SceneTopologyUpdate(targetId, candidateParentId, candidateRelation));
            }
        }
        return List.copyOf(updates);
    }

    /**
     * 装配项目场景空间拓扑展示列表，优先展示场景基准图产物并补充归属母场景名称。
     *
     * @param scenes 项目场景资产列表
     * @param sceneVisuals 场景对应的全部图片项
     * @param artifactsById 产物主键到产物实体的映射
     * @param previewUrlResolver 签名预览链接生成器
     * @return 场景拓扑展示列表
     */
    public static List<SceneTopologyItemResponse> buildTopologyViews(
            List<ProjectAsset> scenes,
            List<AssetVisual> sceneVisuals,
            Map<Long, CreativeArtifact> artifactsById,
            Function<String, String> previewUrlResolver) {
        if (scenes == null || scenes.isEmpty()) {
            return List.of();
        }
        Map<Long, String> sceneNamesById = scenes.stream()
                .collect(Collectors.toMap(ProjectAsset::getId, ProjectAsset::getDisplayName));
        Map<Long, List<AssetVisual>> visualsByScene = sceneVisuals.stream()
                .collect(Collectors.groupingBy(AssetVisual::getProjectAssetId));

        List<SceneTopologyItemResponse> topology = new ArrayList<>(scenes.size());
        for (ProjectAsset scene : scenes) {
            List<AssetVisual> visuals = visualsByScene.getOrDefault(scene.getId(), List.of());
            CreativeArtifact previewArtifact = resolvePreferredArtifact(scene, visuals, artifactsById);
            String previewUrl = previewArtifact == null ? null : previewUrlResolver.apply(previewArtifact.getUrl());
            Long parentId = scene.getParentAssetId();
            String parentName = parentId == null ? null : sceneNamesById.get(parentId);
            topology.add(new SceneTopologyItemResponse(
                    scene.getId(),
                    scene.getDisplayName(),
                    parentName == null ? null : parentId,
                    parentName,
                    normalizeSpatialRelation(scene.getSpatialRelation()),
                    previewArtifact != null,
                    previewUrl));
        }
        return List.copyOf(topology);
    }

    /**
     * 归一化资产名称（NFKC 全半角统一 + 去首尾空白 + 小写），用于跨章节识别与拓扑匹配。
     *
     * @param name 原始资产名称
     * @return 归一化后的匹配键
     */
    public static String normalizeName(String name) {
        return Normalizer.normalize(name.strip(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    /**
     * 裁剪并规范化场景空间方位描述文本。
     *
     * @param value 原始空间方位文本
     * @return 规范化后的方位文本，空白时返回 {@code null}
     */
    public static String normalizeSpatialRelation(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.length() <= WorldVisualBibleConstants.SPATIAL_RELATION_MAX_LENGTH
                ? trimmed
                : trimmed.substring(0, WorldVisualBibleConstants.SPATIAL_RELATION_MAX_LENGTH).strip();
    }

    /** 基于内存中的实时父节点映射表检测新增父子边是否构成环路或超出安全深度。 */
    private static boolean wouldCreateCycleByParentMap(
            Map<Long, Long> parentById,
            long childId,
            long proposedParentId) {
        Long cursor = proposedParentId;
        int steps = 0;
        while (cursor != null && steps < WorldVisualBibleConstants.MAX_TOPOLOGY_DEPTH) {
            if (Objects.equals(cursor, childId)) {
                return true;
            }
            cursor = parentById.get(cursor);
            steps++;
        }
        return cursor != null;
    }

    /** 优先解析场景资产基准图产物，未设置基准图时回退到首个已生成产物。 */
    private static CreativeArtifact resolvePreferredArtifact(
            ProjectAsset asset,
            List<AssetVisual> visuals,
            Map<Long, CreativeArtifact> artifactsById) {
        CreativeArtifact fallback = null;
        for (AssetVisual visual : visuals) {
            if (visual.getCurrentArtifactId() == null) {
                continue;
            }
            CreativeArtifact artifact = artifactsById.get(visual.getCurrentArtifactId());
            if (artifact == null || !StringUtils.hasText(artifact.getUrl())) {
                continue;
            }
            if (Objects.equals(visual.getId(), asset.getPrimaryVisualId())) {
                return artifact;
            }
            if (fallback == null) {
                fallback = artifact;
            }
        }
        return fallback;
    }
}
