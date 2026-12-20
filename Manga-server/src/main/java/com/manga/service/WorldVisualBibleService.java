package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeActor;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.execution.AgentStepResult;
import com.manga.agent.prompt.PromptDraftContext;
import com.manga.agent.prompt.PromptDraftMode;
import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftSnapshot;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectStyleAnchorRequest;
import com.manga.dto.SceneTopologyItemResponse;
import com.manga.dto.WorldBibleDraftPayload;
import com.manga.dto.WorldBibleSceneTopologyPatch;
import com.manga.dto.WorldVisualBible;
import com.manga.dto.WorldVisualBibleResponse;
import com.manga.dto.WorldVisualBibleUpdateRequest;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.CreativeStep;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 管理项目级《世界美术圣经》、项目画风锚点图及场景空间拓扑关系的读写与 AI 自动落库。
 * 全部数据库读取均采用单表按索引批量查询并在内存中装配，避免多表复杂连表查询。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class WorldVisualBibleService {

    /** 空世界美术圣经默认视图，供前端表单直接绑定。 */
    private static final WorldVisualBible EMPTY_BIBLE = new WorldVisualBible(null, null, null, null, null);

    /** 项目权限与基础信息服务。 */
    private final ProjectService projects;
    /** 项目行锁与版本服务。 */
    private final ProjectRevisionService revisions;
    /** 项目数据仓储。 */
    private final ProjectRepository projectRepository;
    /** 项目资产与图片项仓储。 */
    private final ProjectAssetRepository assetRepository;
    /** 创作步骤仓储（用于同步等待线程按 runId 幂等兜底落库）。 */
    private final CreativeStepRepository stepRepository;
    /** 媒体签名预览地址生成服务。 */
    private final MediaStorageService mediaStorage;
    /** 世界美术圣经 JSON 编解码组件。 */
    private final WorldVisualBibleCodec bibleCodec;
    /** 通用规范化 JSON 编解码器。 */
    private final ChangeSetCodec codec;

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
        if (visualId != null) {
            AssetVisual visual = assetRepository.findVisual(visualId)
                    .orElseThrow(() -> new BusinessException(ProjectAssetError.NOT_FOUND, HttpStatus.NOT_FOUND));
            assetRepository.findAsset(projectId, visual.getProjectAssetId())
                    .orElseThrow(() -> new BusinessException(ProjectAssetError.NOT_FOUND, HttpStatus.NOT_FOUND));
            if (visual.getCurrentArtifactId() == null) {
                throw new BusinessException(ProjectAssetError.NO_ARTIFACT, HttpStatus.BAD_REQUEST);
            }
        }
        String actor = CreativeActor.user(userId);
        projectRepository.updateStyleAnchorVisual(projectId, userId, visualId, actor);
        log.info("Project style anchor updated projectId={} userId={} styleAnchorVisualId={}",
                projectId, userId, visualId);
        return assembleResponse(projectId);
    }

    /**
     * 判断项目当前是否已经持久化了非空《世界美术圣经》。
     *
     * @param projectId 项目主键
     * @return 已存在非空圣经返回 {@code true}
     */
    @Transactional(readOnly = true)
    public boolean hasWorldVisualBible(long projectId) {
        return projectRepository.findWorldVisualConfigById(projectId)
                .map(MangaProject::getWorldVisualBibleJson)
                .map(bibleCodec::parseOrNull)
                .isPresent();
    }

    /**
     * 当资产图片项被删除时，条件清空指向该图片项的项目画风锚点指针，避免产生悬空引用。
     *
     * @param projectId 项目主键
     * @param deletedVisualId 被删除的图片项主键
     * @param actor 操作者标识
     */
    public void clearStyleAnchorIfDeleted(long projectId, long deletedVisualId, String actor) {
        projectRepository.clearStyleAnchorVisualIfMatches(projectId, deletedVisualId, actor);
    }

    /**
     * 按已完成草稿任务标识幂等落库《世界美术圣经》与场景空间拓扑（供同步等待方在返回前确保已落库）。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param runId 已完成的提示词草稿运行标识
     * @return 是否实际落库写入
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean applyRunIfApplicable(long projectId, long userId, String runId) {
        if (!StringUtils.hasText(runId)) {
            return false;
        }
        CreativeStep root = stepRepository.findByRunId(runId).stream()
                .filter(step -> step.getParentStepId() == null)
                .findFirst()
                .orElse(null);
        if (root == null || !StringUtils.hasText(root.getInputJson()) || !StringUtils.hasText(root.getOutputJson())) {
            return false;
        }
        try {
            CreativeStepInput input = codec.read(root.getInputJson(), CreativeStepInput.class);
            AgentStepResult output = codec.read(root.getOutputJson(), AgentStepResult.class);
            return applyDraftIfApplicable(projectId, userId, input.instruction(), output.content());
        } catch (RuntimeException exception) {
            log.warn("Auto-apply world visual bible by runId skipped projectId={} runId={} reason={}",
                    projectId, runId, exception.getMessage());
            return false;
        }
    }

    /**
     * 当单轮 {@code WORLD_VISUAL_BIBLE} 任务携带 {@code autoApply=true} 完成时，自动将圣经与新发现的场景拓扑写回项目。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param snapshotJson 持久化快照 JSON
     * @param outputJson 经校验的 {@link WorldBibleDraftPayload} JSON
     * @return 是否实际执行了写入
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean applyDraftIfApplicable(Long projectId, Long userId, String snapshotJson, String outputJson) {
        if (projectId == null || userId == null || !StringUtils.hasText(snapshotJson) || !StringUtils.hasText(outputJson)) {
            return false;
        }
        try {
            PromptDraftSnapshot snapshot = codec.read(snapshotJson, PromptDraftSnapshot.class);
            if (PromptDraftMode.resolve(snapshot.mode()) != PromptDraftMode.GENERATE) {
                return false;
            }
            PromptDraftContext context = snapshot.context();
            if (context == null
                    || context.field() != PromptDraftRequest.Field.WORLD_VISUAL_BIBLE
                    || !Boolean.TRUE.equals(context.autoApply())) {
                return false;
            }
            WorldBibleDraftPayload payload = codec.read(outputJson, WorldBibleDraftPayload.class);
            return applyDraftPayload(projectId, userId, payload);
        } catch (RuntimeException exception) {
            log.warn("Auto-apply world visual bible skipped projectId={} reason={}",
                    projectId, exception.getMessage());
            return false;
        }
    }

    /**
     * 在项目行锁内安全落库 AI 生成的圣经与场景拓扑（仅在未形成环路且保留已有手工母场景的前提下自动补全）。
     *
     * @param projectId 项目主键
     * @param userId 操作用户主键
     * @param payload AI 产出的世界美术圣经与场景拓扑载荷
     * @return 是否执行了有效持久化写入
     */
    private boolean applyDraftPayload(long projectId, long userId, WorldBibleDraftPayload payload) {
        if (payload == null) {
            return false;
        }
        WorldVisualBible nextBible = payload.toBible();
        if (nextBible.isEmpty()) {
            return false;
        }
        revisions.lock(projectId, userId);
        String actor = CreativeActor.user(userId);
        String serialized = bibleCodec.writeOrNull(nextBible);
        projectRepository.updateWorldVisualBible(projectId, userId, serialized, actor);
        int linkedScenes = applySceneTopologyPatches(projectId, payload.sceneTopology(), actor);
        log.info("Auto-applied world visual bible projectId={} userId={} topologyUpdated={}",
                projectId, userId, linkedScenes);
        return true;
    }

    /**
     * 将 AI 识别到的场景母子归属与空间方位安全回填至项目场景资产表：
     * 仅按精确归一化名称匹配，严格拒绝自引用与父子环路，且不覆盖用户已手工指定的母场景归属。
     *
     * @param projectId 项目主键
     * @param patches 拓扑建议列表
     * @param actor 操作者标识
     * @return 实际更新拓扑的场景数量
     */
    private int applySceneTopologyPatches(long projectId, List<WorldBibleSceneTopologyPatch> patches, String actor) {
        if (patches == null || patches.isEmpty()) {
            return 0;
        }
        List<ProjectAsset> scenes = assetRepository.findProjectByKind(projectId, ProjectAssetKind.SCENE);
        if (scenes.isEmpty()) {
            return 0;
        }
        Map<String, ProjectAsset> byNormalizedName = new HashMap<>(scenes.size());
        Map<Long, ProjectAsset> byId = new HashMap<>(scenes.size());
        for (ProjectAsset scene : scenes) {
            byId.put(scene.getId(), scene);
            if (StringUtils.hasText(scene.getDisplayName())) {
                byNormalizedName.putIfAbsent(normalizeAssetName(scene.getDisplayName()), scene);
            }
        }
        int updated = 0;
        for (WorldBibleSceneTopologyPatch patch : patches) {
            if (patch == null || !StringUtils.hasText(patch.sceneName())) {
                continue;
            }
            ProjectAsset target = byNormalizedName.get(normalizeAssetName(patch.sceneName()));
            if (target == null) {
                continue;
            }
            Long candidateParentId = target.getParentAssetId();
            if (candidateParentId == null && StringUtils.hasText(patch.parentSceneName())) {
                ProjectAsset parent = byNormalizedName.get(normalizeAssetName(patch.parentSceneName()));
                if (parent != null
                        && !Objects.equals(parent.getId(), target.getId())
                        && !wouldCreateCycle(byId, target.getId(), parent.getId())) {
                    candidateParentId = parent.getId();
                }
            }
            String candidateRelation = StringUtils.hasText(target.getSpatialRelation())
                    ? target.getSpatialRelation().strip()
                    : normalizeSpatialRelation(patch.spatialRelation());
            boolean parentChanged = !Objects.equals(target.getParentAssetId(), candidateParentId);
            boolean relationChanged = !Objects.equals(
                    normalizeSpatialRelation(target.getSpatialRelation()),
                    normalizeSpatialRelation(candidateRelation));
            if (parentChanged || relationChanged) {
                assetRepository.updateSceneTopology(projectId, target.getId(), candidateParentId, candidateRelation, actor);
                target.setParentAssetId(candidateParentId);
                target.setSpatialRelation(candidateRelation);
                updated++;
            }
        }
        return updated;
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
                anchorPreviewUrl = mediaStorage.previewGeneratedMedia(anchorArtifact.getUrl());
            } else {
                anchorVisualId = null;
            }
        }

        Map<Long, String> sceneNamesById = scenes.stream()
                .collect(Collectors.toMap(ProjectAsset::getId, ProjectAsset::getDisplayName));
        Map<Long, List<AssetVisual>> visualsByScene = sceneVisuals.stream()
                .collect(Collectors.groupingBy(AssetVisual::getProjectAssetId));

        List<SceneTopologyItemResponse> topology = new ArrayList<>(scenes.size());
        for (ProjectAsset scene : scenes) {
            List<AssetVisual> visuals = visualsByScene.getOrDefault(scene.getId(), List.of());
            CreativeArtifact previewArtifact = resolvePreferredArtifact(scene, visuals, artifactsById);
            String previewUrl = previewArtifact == null ? null : mediaStorage.previewGeneratedMedia(previewArtifact.getUrl());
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

        return new WorldVisualBibleResponse(
                safeBible,
                anchorVisualId,
                anchorAssetId,
                anchorAssetName,
                anchorVisualName,
                anchorPreviewUrl,
                List.copyOf(topology));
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

    /**
     * 检查将 {@code childId} 挂载到 {@code proposedParentId} 下是否会造成父子循环。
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

    /** 归一化资产名用于精准不区分全半角与大小写匹配。 */
    private static String normalizeAssetName(String name) {
        return Normalizer.normalize(name.strip(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    /** 裁剪并规范化空间方位描述文本。 */
    private static String normalizeSpatialRelation(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.length() <= WorldVisualBibleConstants.SPATIAL_RELATION_MAX_LENGTH
                ? trimmed
                : trimmed.substring(0, WorldVisualBibleConstants.SPATIAL_RELATION_MAX_LENGTH).strip();
    }
}
