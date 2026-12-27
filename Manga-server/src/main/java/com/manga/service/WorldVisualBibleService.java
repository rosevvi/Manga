package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetCorruptedException;
import com.manga.agent.domain.CreativeActor;
import com.manga.agent.prompt.CompletedPromptDraftStep;
import com.manga.agent.prompt.PromptAutoApplyOutcome;
import com.manga.agent.prompt.PromptDraftContext;
import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftSnapshot;
import com.manga.agent.prompt.PromptDraftStepReader;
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
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 管理项目级《世界美术圣经》、画风锚点图及场景空间拓扑关系的读写与自动落库。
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
    private final PromptDraftStepReader stepReader;
    private final MediaStorageService mediaStorage;
    private final WorldVisualBibleCodec bibleCodec;
    private final ChangeSetCodec codec;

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
     * 按已完成草稿任务标识幂等落库《世界美术圣经》与场景空间拓扑（供同步等待方在返回前确保已落库）。
     * 步骤 JSON 解析损坏由 {@link PromptDraftStepReader} 识别并安全跳过，数据库或业务异常直接抛出以确保事务完整回滚。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param runId 已完成的提示词草稿运行标识
     * @return 是否实际落库写入
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public boolean applyRunIfApplicable(long projectId, long userId, String runId) {
        Optional<CompletedPromptDraftStep> completed = stepReader.readCompletedRoot(runId);
        if (completed.isEmpty()) {
            return false;
        }
        CompletedPromptDraftStep step = completed.orElseThrow();
        return applyDraftWithOutcome(projectId, userId, step.snapshotJson(), step.outputContent()).persisted();
    }

    /**
     * 当单轮 {@code WORLD_VISUAL_BIBLE} 任务携带 {@code autoApply=true} 完成时，自动将圣经与新发现的场景拓扑写回项目，
     * 并返回明确持久化结果。数据解析与资格校验全部在加锁写库之前完成；数据库异常及写库期业务异常直接上抛触发事务回滚。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param snapshotJson 持久化快照 JSON
     * @param outputJson 经校验的 {@link WorldBibleDraftPayload} JSON
     * @return 明确标注是否落库及未落库原因的结果对象
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public PromptAutoApplyOutcome applyDraftWithOutcome(Long projectId, Long userId, String snapshotJson, String outputJson) {
        if (projectId == null || userId == null || !StringUtils.hasText(snapshotJson) || !StringUtils.hasText(outputJson)) {
            return PromptAutoApplyOutcome.notPersisted("世界美术圣经任务缺少有效上下文或输出，未自动保存。");
        }
        PromptDraftSnapshot snapshot;
        try {
            snapshot = codec.read(snapshotJson, PromptDraftSnapshot.class);
        } catch (ChangeSetCorruptedException exception) {
            log.warn("Auto-apply world visual bible skipped due to invalid snapshot JSON projectId={} reason={}",
                    projectId, exception.getMessage());
            return PromptAutoApplyOutcome.notPersisted("世界美术圣经任务上下文格式异常，未自动保存。");
        }
        PromptDraftContext context = snapshot.context();
        if (context == null
                || context.field() != PromptDraftRequest.Field.WORLD_VISUAL_BIBLE
                || !Boolean.TRUE.equals(context.autoApply())) {
            return PromptAutoApplyOutcome.notPersisted("当前任务未开启自动保存，未写入世界美术圣经。");
        }
        WorldBibleDraftPayload payload;
        try {
            payload = codec.read(outputJson, WorldBibleDraftPayload.class);
        } catch (ChangeSetCorruptedException exception) {
            log.warn("Auto-apply world visual bible skipped due to invalid payload JSON projectId={} reason={}",
                    projectId, exception.getMessage());
            return PromptAutoApplyOutcome.notPersisted("AI 返回的世界美术圣经格式无效，未自动保存，请重试。");
        }
        if (payload == null) {
            return PromptAutoApplyOutcome.notPersisted("AI 返回的世界美术圣经内容为空，未自动保存，请重试。");
        }
        WorldVisualBible nextBible = payload.toBible();
        if (nextBible.isEmpty()) {
            return PromptAutoApplyOutcome.notPersisted("AI 返回的世界美术圣经内容为空，未自动保存，请重试。");
        }
        persistDraftPayload(projectId, userId, payload, nextBible);
        return PromptAutoApplyOutcome.applied();
    }

    /**
     * 当单轮 {@code WORLD_VISUAL_BIBLE} 任务携带 {@code autoApply=true} 完成时，自动将圣经与新发现的场景拓扑写回项目；
     * 数据解析失败在写库前安全返回 {@code false}，数据库异常或持久化业务异常直接抛出以保证事务回滚。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param snapshotJson 持久化快照 JSON
     * @param outputJson 经校验的 {@link WorldBibleDraftPayload} JSON
     * @return 是否实际执行了写入
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public boolean applyDraftIfApplicable(Long projectId, Long userId, String snapshotJson, String outputJson) {
        return applyDraftWithOutcome(projectId, userId, snapshotJson, outputJson).persisted();
    }

    /**
     * 在项目行锁内安全落库 AI 生成的圣经与场景拓扑（仅在未形成环路且保留已有手工母场景的前提下自动补全）。
     *
     * @param projectId 项目主键
     * @param userId 操作用户主键
     * @param payload AI 产出的世界美术圣经与场景拓扑载荷
     * @param nextBible 经校验非空的世界美术圣经主体
     */
    private void persistDraftPayload(
            long projectId,
            long userId,
            WorldBibleDraftPayload payload,
            WorldVisualBible nextBible) {
        var project = revisions.lock(projectId, userId);
        var current = bibleCodec.parseOrNull(project.getWorldVisualBibleJson());
        // 分类画法和参考图由用户选择，AI 更新公共规范时保留最新选择。
        if (current != null && current.guides() != null) {
            nextBible = new WorldVisualBible(nextBible.renderingMedium(), nextBible.colorScript(),
                    nextBible.architectureMaterials(), nextBible.natureLandscape(), nextBible.avoidRules(), current.guides());
        }
        String actor = CreativeActor.user(userId);
        String serialized = bibleCodec.writeOrNull(nextBible);
        projectRepository.updateWorldVisualBible(projectId, userId, serialized, actor);
        int linkedScenes = applySceneTopologyPatches(projectId, payload.sceneTopology(), actor);
        log.info("Auto-applied world visual bible projectId={} userId={} topologyUpdated={}",
                projectId, userId, linkedScenes);
    }

    /**
     * 将 AI 识别到的场景母子归属与空间方位安全回填至项目场景资产表；
     * 拓扑匹配、无环校验与变更规划统一委托给 {@link SceneTopologySupport}。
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
        List<SceneTopologyUpdate> updates = SceneTopologySupport.planTopologyPatches(scenes, patches);
        for (SceneTopologyUpdate update : updates) {
            assetRepository.updateSceneTopology(
                    projectId, update.assetId(), update.parentAssetId(), update.spatialRelation(), actor);
        }
        return updates.size();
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
