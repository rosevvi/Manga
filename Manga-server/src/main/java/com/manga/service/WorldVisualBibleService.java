package com.manga.service;

import com.manga.agent.domain.CreativeActor;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectStyleAnchorRequest;
import com.manga.dto.SceneTopologyItemResponse;
import com.manga.dto.WorldVisualBible;
import com.manga.dto.WorldVisualBibleResponse;
import com.manga.dto.WorldVisualBibleUpdateRequest;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 管理项目级《世界美术圣经》、画风锚点图及场景空间拓扑关系的读写。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class WorldVisualBibleService {

    private static final WorldVisualBible EMPTY_BIBLE = new WorldVisualBible(null, null, null, null, null, null);

    private final ProjectService projects;
    private final ProjectRevisionService revisions;
    private final ProjectRepository projectRepository;
    private final ProjectAssetRepository assetRepository;
    private final MediaStorageService mediaStorage;
    private final WorldVisualBibleCodec bibleCodec;

    private void requireReference(long projectId, long visualId) {
        var visual = assetRepository.findVisual(visualId)
                .filter(v -> assetRepository.findAsset(projectId, v.getProjectAssetId()).isPresent())
                .orElseThrow(() -> new BusinessException(ProjectAssetError.NOT_FOUND, HttpStatus.NOT_FOUND));
        if (visual.getCurrentArtifactId() == null) {
            throw new BusinessException(ProjectAssetError.NO_ARTIFACT, HttpStatus.BAD_REQUEST);
        }
    }

    /**
     * 读取项目的《世界美术圣经》、当前项目画风锚点图及全部场景的母子拓扑视图。
     *
     * @param projectId 项目主键
     * @param userId 当前登录用户主键
     * @return 世界美术圣经完整响应视图
     */
    @Transactional(readOnly = true)
    public WorldVisualBibleResponse getWorldVisualBible(long projectId, long userId) {
        projects.requireAccessibleProject(projectId, userId);
        return assembleResponse(projectId);
    }

    /**
     * 手动保存或更新项目级《世界美术圣经》的 5 维规范。
     *
     * @param projectId 项目主键
     * @param userId 当前操作用户主键
     * @param request 圣经更新请求
     * @return 保存后的完整世界美术圣经视图
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WorldVisualBibleResponse saveWorldVisualBible(
            long projectId,
            long userId,
            WorldVisualBibleUpdateRequest request) {
        revisions.lock(projectId, userId);
        String actor = CreativeActor.user(userId);
        if (request.bible().guides() != null) {
            for (var guide : request.bible().guides().values()) {
                if (guide.visualId() != null) requireReference(projectId, guide.visualId());
            }
        }
        String serialized = bibleCodec.writeOrNull(request.bible());
        projectRepository.updateWorldVisualBible(projectId, userId, serialized, actor);
        log.info("World visual bible updated manually projectId={} userId={} empty={}",
                projectId, userId, serialized == null);
        return assembleResponse(projectId);
    }

    /**
     * 设置或清空项目级画风锚点图片项；非空时严格校验目标图片项属于当前项目且已产出成图。
     *
     * @param projectId 项目主键
     * @param userId 当前操作用户主键
     * @param request 画风锚点设置请求（visualId 为空表示清空）
     * @return 更新后的完整世界美术圣经视图
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WorldVisualBibleResponse setStyleAnchorVisual(
            long projectId,
            long userId,
            ProjectStyleAnchorRequest request) {
        revisions.lock(projectId, userId);
        Long visualId = request == null ? null : request.visualId();
        if (visualId != null) requireReference(projectId, visualId);
        String actor = CreativeActor.user(userId);
        projectRepository.updateStyleAnchorVisual(projectId, userId, visualId, actor);
        log.info("Project style anchor updated projectId={} userId={} styleAnchorVisualId={}",
                projectId, userId, visualId);
        return assembleResponse(projectId);
    }

    /**
     * 单表批量拉取并装配世界美术圣经、画风锚点图预览及场景拓扑视图。
     *
     * @param projectId 项目主键
     * @return 完整视图响应
     */
    private WorldVisualBibleResponse assembleResponse(long projectId) {
        MangaProject config = projectRepository.findWorldVisualConfigById(projectId).orElse(null);
        WorldVisualBible bible = config == null ? null : bibleCodec.parseOrNull(config.getWorldVisualBibleJson());
        WorldVisualBible safeBible = bible == null ? EMPTY_BIBLE : bible;

        Long anchorVisualId = config == null ? null : config.getStyleAnchorVisualId();
        Long anchorAssetId = null;
        String anchorAssetName = null;
        String anchorVisualName = null;
        String anchorPreviewUrl = null;

        List<ProjectAsset> scenes = assetRepository.findProjectByKind(projectId, ProjectAssetKind.SCENE);
        List<Long> sceneIds = scenes.stream().map(ProjectAsset::getId).toList();
        List<AssetVisual> sceneVisuals = assetRepository.findVisuals(sceneIds);

        AssetVisual anchorVisual = anchorVisualId == null ? null : assetRepository.findVisual(anchorVisualId).orElse(null);
        ProjectAsset anchorAsset = null;
        if (anchorVisual != null) {
            anchorAsset = assetRepository.findAsset(projectId, anchorVisual.getProjectAssetId()).orElse(null);
            if (anchorAsset == null || anchorVisual.getCurrentArtifactId() == null) {
                anchorVisual = null;
                anchorVisualId = null;
            }
        } else {
            anchorVisualId = null;
        }

        Set<Long> artifactIds = new HashSet<>();
        for (AssetVisual visual : sceneVisuals) {
            if (visual.getCurrentArtifactId() != null) {
                artifactIds.add(visual.getCurrentArtifactId());
            }
        }
        if (anchorVisual != null && anchorVisual.getCurrentArtifactId() != null) {
            artifactIds.add(anchorVisual.getCurrentArtifactId());
        }
        Map<Long, CreativeArtifact> artifactsById = assetRepository.findArtifacts(artifactIds).stream()
                .collect(Collectors.toMap(CreativeArtifact::getId, Function.identity()));

        if (anchorVisual != null && anchorAsset != null) {
            CreativeArtifact anchorArtifact = artifactsById.get(anchorVisual.getCurrentArtifactId());
            if (anchorArtifact != null && StringUtils.hasText(anchorArtifact.getUrl())) {
                anchorAssetId = anchorAsset.getId();
                anchorAssetName = anchorAsset.getDisplayName();
                anchorVisualName = anchorVisual.getDisplayName();
                anchorPreviewUrl = anchorArtifact.getJobId() == null && anchorArtifact.getUserId() != null
                        ? mediaStorage.previewAsset(anchorArtifact) : mediaStorage.previewGeneratedMedia(anchorArtifact.getUrl());
            } else {
                anchorVisualId = null;
            }
        }

        List<SceneTopologyItemResponse> topology = SceneTopologySupport.buildTopologyViews(
                scenes, sceneVisuals, artifactsById, mediaStorage::previewGeneratedMedia);

        return new WorldVisualBibleResponse(
                safeBible,
                anchorVisualId,
                anchorAssetId,
                anchorAssetName,
                anchorVisualName,
                anchorPreviewUrl,
                topology);
    }

    /**
     * 检查将 {@code childId} 挂载到 {@code proposedParentId} 下是否会造成父子循环；
     * 实际计算统一委托给 {@link SceneTopologySupport#wouldCreateCycle(Map, long, long)}。
     *
     * @param scenesById 项目场景索引
     * @param childId 待更新子场景主键
     * @param proposedParentId 候选母场景主键
     * @return 会形成环路或超出安全深度时返回 {@code true}
     */
    public static boolean wouldCreateCycle(Map<Long, ProjectAsset> scenesById, long childId, long proposedParentId) {
        return SceneTopologySupport.wouldCreateCycle(scenesById, childId, proposedParentId);
    }
}
