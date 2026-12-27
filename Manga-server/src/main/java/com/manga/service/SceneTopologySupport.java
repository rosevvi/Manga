package com.manga.service;

import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.dto.SceneTopologyItemResponse;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.ProjectAsset;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

import java.text.Normalizer;
import java.util.ArrayList;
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
