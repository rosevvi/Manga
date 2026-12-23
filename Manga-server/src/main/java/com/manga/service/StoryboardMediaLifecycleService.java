package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.LipSyncStatus;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.ShotFrameRole;
import com.manga.common.enums.ShotMediaReviewStatus;
import com.manga.common.exception.BusinessException;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameCreateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameReviewRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeCreateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeUpdateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeView;
import com.manga.dto.directing.StoryboardDirectingModels.CharacterShotState;
import com.manga.dto.directing.StoryboardDirectingModels.MotionRefMeta;
import com.manga.dto.directing.StoryboardDirectingModels.ReferenceAnchorItem;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotDependencyRefs;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTakeEvaluation;
import com.manga.dto.directing.StoryboardDirectingModels.SpatialSlot;
import com.manga.dto.directing.StoryboardDirectingModels.VoiceProfile;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AssetDirectingMetaUpdateRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.DirectingAssetOption;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.DirectingVisualOption;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.FrameCarryOverRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.FrameCarryOverResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.ShotReferencePlanResponse;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationJob;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotFrame;
import com.manga.entity.StoryboardShotTake;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardDirectingRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 分镜首尾关键帧与候选视频多版本生命周期服务：
 * 统一负责版本创建、不可变输入快照与依赖引用冻结、审核状态更新、独立剪辑裁切点保存、
 * 采纳指针切换（含非破坏性标脏）以及无 JOIN 媒体预览组装。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardMediaLifecycleService {

    private final StoryboardDirectingRepository repository;
    private final ProjectAssetRepository assetRepository;
    private final ProjectService projectService;
    private final ProjectRevisionService revisionService;
    private final MediaStorageService mediaStorageService;
    private final StoryboardLineageService lineageService;
    private final ChangeSetCodec codec;
    private final ObjectMapper objectMapper;
    /** 可选重试次数与预算熔断护栏，Spring 容器启动时自动注入。 */
    private StoryboardRetryBudgetGuard budgetGuard;

    @Autowired(required = false)
    public void setBudgetGuard(StoryboardRetryBudgetGuard budgetGuard) {
        this.budgetGuard = budgetGuard;
    }

    /**
     * 为指定分镜创建新的首帧或尾帧版本，自动关联 BIGINT 作业主键、复用产物并冻结不可变输入与依赖快照。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param userId 当前用户主键
     * @param actor 操作者标识
     * @param request 关键帧创建请求
     * @return 新创建的关键帧完整视图
     */
    @Transactional
    public ShotFrameView createFrame(
            long projectId, long shotId, long userId, String actor, ShotFrameCreateRequest request) {
        var project = revisionService.lock(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        StoryboardScene scene = shot.getSceneId() == null ? null
                : repository.findScene(projectId, shot.getSceneId()).orElse(null);

        GenerationJob linkedJob = resolveJob(projectId, shotId, request.jobId());
        Long artifactId = request.artifactId();
        String mediaUrl = normalizeOptional(request.mediaUrl());
        if (artifactId != null) {
            CreativeArtifact artifact = requireArtifact(projectId, artifactId);
            if (!StringUtils.hasText(mediaUrl)) {
                mediaUrl = artifact.getUrl();
            }
        }
        if (linkedJob == null && artifactId == null && !StringUtils.hasText(mediaUrl)) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
        }

        ShotDependencyRefs refs = request.dependencyRefs() != null
                ? request.dependencyRefs()
                : captureDependencies(projectId, scene, shot, request.frameRole() == ShotFrameRole.LAST, false, linkedJob);
        String snapshotJson = buildSnapshotJson(request.inputSnapshot(), scene, shot, refs, linkedJob,
                request.promptDraft(), request.submittedPrompt());

        int versionNo = repository.nextFrameVersion(shotId, request.frameRole());
        StoryboardShotFrame frame = StoryboardShotFrame.builder()
                .projectId(projectId)
                .shotId(shotId)
                .frameRole(request.frameRole())
                .versionNo(versionNo)
                .generationJobId(linkedJob == null ? null : linkedJob.getId())
                .artifactId(artifactId)
                .mediaUrl(mediaUrl)
                .promptDraft(normalizeOptional(request.promptDraft()))
                .submittedPrompt(normalizeOptional(request.submittedPrompt()))
                .inputSnapshotJson(snapshotJson)
                .dependencyRefsJson(codec.write(refs))
                .reviewStatus(ShotMediaReviewStatus.PENDING)
                .stale(false)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        repository.insertFrame(frame);

        if (Boolean.TRUE.equals(request.adopt())) {
            applyFrameAdoption(projectId, shot, frame, actor);
        }
        log.info("Storyboard frame version created projectId={} shotId={} role={} frameId={} versionNo={}",
                projectId, shotId, request.frameRole(), frame.getId(), versionNo);
        StoryboardShot refreshed = requireShot(projectId, shotId);
        return toFrameView(frame, refreshed, linkedJob, artifactId == null ? null : repository.findArtifactsByIds(List.of(artifactId)).get(artifactId), project.getOwnerUserId());
    }

    /**
     * 更新单个关键帧的人工审核结论（与生成状态和过期状态解耦），可选清除过期标记或设为当前采纳帧。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param frameId 关键帧主键
     * @param userId 当前用户主键
     * @param actor 操作者标识
     * @param request 审核请求
     * @return 更新后的关键帧视图
     */
    @Transactional
    public ShotFrameView reviewFrame(
            long projectId, long shotId, long frameId, long userId, String actor, ShotFrameReviewRequest request) {
        var project = revisionService.lock(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        StoryboardShotFrame frame = requireShotFrame(projectId, shotId, frameId);

        boolean clearStale = Boolean.TRUE.equals(request.clearStale());
        repository.updateFrameReview(projectId, frameId, request.reviewStatus(),
                normalizeOptional(request.reviewNote()), clearStale, actor);
        StoryboardShotFrame updated = requireShotFrame(projectId, shotId, frameId);

        if (Boolean.TRUE.equals(request.adopt())) {
            if (request.reviewStatus() == ShotMediaReviewStatus.REJECTED) {
                throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
            }
            applyFrameAdoption(projectId, shot, updated, actor);
        }
        StoryboardShot refreshed = requireShot(projectId, shotId);
        GenerationJob job = updated.getGenerationJobId() == null ? null
                : repository.findJobSummariesByIds(List.of(updated.getGenerationJobId())).get(updated.getGenerationJobId());
        CreativeArtifact artifact = updated.getArtifactId() == null ? null
                : repository.findArtifactsByIds(List.of(updated.getArtifactId())).get(updated.getArtifactId());
        return toFrameView(updated, refreshed, job, artifact, project.getOwnerUserId());
    }

    /**
     * 为指定分镜创建新的候选视频版本，保存页面草稿、最终编译提示词、脱敏输入快照、实验组与独立剪辑区间。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param userId 当前用户主键
     * @param actor 操作者标识
     * @param request 候选视频创建请求
     * @return 新创建的候选视频完整视图
     */
    @Transactional
    public ShotTakeView createTake(
            long projectId, long shotId, long userId, String actor, ShotTakeCreateRequest request) {
        var project = revisionService.lock(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        StoryboardScene scene = shot.getSceneId() == null ? null
                : repository.findScene(projectId, shot.getSceneId()).orElse(null);
        if (budgetGuard != null && !Boolean.TRUE.equals(request.bypassBudgetGuard())) {
            budgetGuard.requireAllowed(projectId, shot, scene);
        }

        GenerationJob linkedJob = resolveJob(projectId, shotId, request.jobId());
        Long artifactId = request.artifactId();
        String mediaUrl = normalizeOptional(request.mediaUrl());
        if (artifactId != null) {
            CreativeArtifact artifact = requireArtifact(projectId, artifactId);
            if (!StringUtils.hasText(mediaUrl)) {
                mediaUrl = artifact.getUrl();
            }
        }
        int trimStartMs = Objects.requireNonNullElse(request.trimStartMs(), 0);
        Integer trimEndMs = request.trimEndMs();
        validateTrimWindow(trimStartMs, trimEndMs);

        ShotDriveMode driveMode = request.driveMode() != null
                ? request.driveMode()
                : Objects.requireNonNullElse(shot.getDriveMode(), ShotDriveMode.I2V);
        ShotDependencyRefs refs = request.dependencyRefs() != null
                ? request.dependencyRefs()
                : captureDependencies(projectId, scene, shot, true, true, linkedJob);
        String snapshotJson = buildSnapshotJson(request.inputSnapshot(), scene, shot, refs, linkedJob,
                request.promptDraft(), request.submittedPrompt());

        int takeNo = repository.nextTakeNo(shotId);
        StoryboardShotTake take = StoryboardShotTake.builder()
                .projectId(projectId)
                .shotId(shotId)
                .takeNo(takeNo)
                .experimentGroup(normalizeOptional(request.experimentGroup()))
                .driveMode(driveMode)
                .generationJobId(linkedJob == null ? null : linkedJob.getId())
                .artifactId(artifactId)
                .mediaUrl(mediaUrl)
                .providerKey(normalizeOptional(request.providerKey() != null
                        ? request.providerKey() : (linkedJob == null || linkedJob.getProvider() == null ? null : linkedJob.getProvider().name())))
                .modelName(normalizeOptional(request.modelName()))
                .generationSeconds(request.generationSeconds())
                .trimStartMs(trimStartMs)
                .trimEndMs(trimEndMs)
                .promptDraft(normalizeOptional(request.promptDraft()))
                .submittedPrompt(normalizeOptional(request.submittedPrompt()))
                .inputSnapshotJson(snapshotJson)
                .dependencyRefsJson(codec.write(refs))
                .reviewStatus(ShotMediaReviewStatus.PENDING)
                .stale(false)
                .lipsyncStatus(LipSyncStatus.NOT_REQUIRED)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        repository.insertTake(take);

        if (Boolean.TRUE.equals(request.adopt())) {
            repository.adoptTake(projectId, shotId, take.getId(), actor);
        }
        log.info("Storyboard video take created projectId={} shotId={} takeId={} takeNo={} group={}",
                projectId, shotId, take.getId(), takeNo, take.getExperimentGroup());
        StoryboardShot refreshed = requireShot(projectId, shotId);
        return toTakeView(take, refreshed, linkedJob,
                artifactId == null ? null : repository.findArtifactsByIds(List.of(artifactId)).get(artifactId),
                project.getOwnerUserId());
    }

    /**
     * 更新单个候选视频的裁切区间、审核结论、P0 复盘评估及是否设为当前镜头采纳视频。
     * 切换采纳候选时，各候选保留各自独立的 {@code trimStartMs}/{@code trimEndMs}。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param takeId 候选视频主键
     * @param userId 当前用户主键
     * @param actor 操作者标识
     * @param request 候选更新请求
     * @return 更新后的候选视频视图
     */
    @Transactional
    public ShotTakeView updateTake(
            long projectId, long shotId, long takeId, long userId, String actor, ShotTakeUpdateRequest request) {
        var project = revisionService.lock(projectId, userId);
        requireShot(projectId, shotId);
        StoryboardShotTake current = requireShotTake(projectId, shotId, takeId);

        int trimStartMs = request.trimStartMs() != null ? request.trimStartMs() : Objects.requireNonNullElse(current.getTrimStartMs(), 0);
        Integer trimEndMs = request.trimEndMs() != null ? request.trimEndMs() : current.getTrimEndMs();
        validateTrimWindow(trimStartMs, trimEndMs);

        ShotMediaReviewStatus nextReview = request.reviewStatus() != null ? request.reviewStatus() : current.getReviewStatus();
        String nextGroup = request.experimentGroup() != null ? normalizeOptional(request.experimentGroup()) : current.getExperimentGroup();
        String nextEvaluationJson = request.evaluation() != null ? codec.write(request.evaluation()) : current.getEvaluationJson();
        boolean clearStale = Boolean.TRUE.equals(request.clearStale());

        repository.updateTakeReviewAndTrim(projectId, takeId, trimStartMs, trimEndMs,
                nextGroup, nextReview, nextEvaluationJson, clearStale, actor);

        if (Boolean.TRUE.equals(request.adopt())) {
            if (nextReview == ShotMediaReviewStatus.REJECTED) {
                throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
            }
            repository.adoptTake(projectId, shotId, takeId, actor);
        }

        StoryboardShotTake updated = requireShotTake(projectId, shotId, takeId);
        StoryboardShot refreshed = requireShot(projectId, shotId);
        GenerationJob job = updated.getGenerationJobId() == null ? null
                : repository.findJobSummariesByIds(List.of(updated.getGenerationJobId())).get(updated.getGenerationJobId());
        CreativeArtifact artifact = updated.getArtifactId() == null ? null
                : repository.findArtifactsByIds(List.of(updated.getArtifactId())).get(updated.getArtifactId());
        return toTakeView(updated, refreshed, job, artifact, project.getOwnerUserId());
    }

    /**
     * 一键复刻同一场次内上一镜的已采纳尾帧（可选回退首帧）作为本镜新首帧版本，
     * 自动冻结跨镜血缘 {@code inheritedFromShotId}/{@code inheritedFromFrameId}，并检测正反打切机位风险。
     *
     * @param projectId 项目主键
     * @param shotId 当前镜头主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 接续选项
     * @return 新建的首帧版本与跨镜连续性提示
     */
    @Transactional
    public FrameCarryOverResponse carryOverPreviousFrame(
            long projectId, long shotId, long userId, String actor, FrameCarryOverRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardShot currentShot = requireShot(projectId, shotId);
        if (currentShot.getSceneId() == null) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_FRAME_CARRYOVER_UNAVAILABLE, HttpStatus.BAD_REQUEST);
        }
        StoryboardScene scene = repository.findScene(projectId, currentShot.getSceneId()).orElse(null);
        List<StoryboardShot> sceneShots = repository.findShotsByScenes(projectId, List.of(currentShot.getSceneId()));
        StoryboardShot previousShot = null;
        for (int i = 0; i < sceneShots.size(); i++) {
            if (Objects.equals(sceneShots.get(i).getId(), shotId) && i > 0) {
                previousShot = sceneShots.get(i - 1);
                break;
            }
        }
        if (previousShot == null) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_FRAME_CARRYOVER_UNAVAILABLE, HttpStatus.BAD_REQUEST);
        }

        boolean allowFirstFallback = request != null && Boolean.TRUE.equals(request.allowFirstFrameFallback());
        Long sourceFrameId = previousShot.getAdoptedLastFrameId();
        if (sourceFrameId == null && allowFirstFallback) {
            sourceFrameId = previousShot.getAdoptedFirstFrameId();
        }
        if (sourceFrameId == null) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_FRAME_CARRYOVER_UNAVAILABLE, HttpStatus.BAD_REQUEST);
        }
        StoryboardShotFrame sourceFrame = requireShotFrame(projectId, previousShot.getId(), sourceFrameId);
        CreativeArtifact sourceArtifact = sourceFrame.getArtifactId() == null ? null
                : repository.findArtifactsByIds(List.of(sourceFrame.getArtifactId())).get(sourceFrame.getArtifactId());
        String mediaUrl = sourceArtifact != null && StringUtils.hasText(sourceArtifact.getUrl())
                ? sourceArtifact.getUrl() : sourceFrame.getMediaUrl();
        if (!StringUtils.hasText(mediaUrl) && sourceFrame.getArtifactId() == null) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_FRAME_CARRYOVER_UNAVAILABLE, HttpStatus.BAD_REQUEST);
        }

        List<String> warnings = new ArrayList<>();
        if (sourceFrame.getFrameRole() == ShotFrameRole.FIRST) {
            warnings.add("上一镜尚未采纳尾帧，本次回退复刻了上一镜首帧，请确认中间动作是否已被跳过");
        }
        String currentType = currentShot.getShotType() == null ? "" : currentShot.getShotType().toLowerCase(Locale.ROOT);
        String prevType = previousShot.getShotType() == null ? "" : previousShot.getShotType().toLowerCase(Locale.ROOT);
        if (currentType.contains("反打") || currentType.contains("reverse") || currentType.contains("切机位")
                || (!prevType.isEmpty() && !currentType.isEmpty() && !Objects.equals(prevType, currentType)
                && (currentType.contains("特写") != prevType.contains("特写") || currentType.contains("全景") != prevType.contains("全景")))) {
            warnings.add("本镜与上一镜景别/机位跨度较大（" + previousShot.getShotType() + " → " + currentShot.getShotType()
                    + "），正反打或大幅换机位镜头建议重新构图而非直接沿用上一镜末帧");
        }

        ShotDependencyRefs baseRefs = captureDependencies(projectId, scene, currentShot, false, false, null);
        ShotDependencyRefs refs = new ShotDependencyRefs(
                baseRefs.sceneId(),
                baseRefs.sceneContentVersion(),
                baseRefs.shotContentVersion(),
                null,
                null,
                baseRefs.assetVisualArtifacts(),
                baseRefs.assetIds(),
                baseRefs.dialogueVersions(),
                null,
                null,
                previousShot.getId(),
                sourceFrame.getId());
        Map<String, Object> extraSnapshot = new LinkedHashMap<>();
        extraSnapshot.put("carryOverFromShotId", previousShot.getId());
        extraSnapshot.put("carryOverFromShotNumber", previousShot.getShotNumber());
        extraSnapshot.put("carryOverFromFrameId", sourceFrame.getId());
        extraSnapshot.put("carryOverFromFrameRole", sourceFrame.getFrameRole().name());
        extraSnapshot.put("continuityWarnings", warnings);
        String snapshotJson = buildSnapshotJson(extraSnapshot, scene, currentShot, refs, null,
                "复刻上一镜（" + previousShot.getShotNumber() + "）" + sourceFrame.getFrameRole().name() + " v" + sourceFrame.getVersionNo(),
                null);

        int versionNo = repository.nextFrameVersion(shotId, ShotFrameRole.FIRST);
        StoryboardShotFrame newFrame = StoryboardShotFrame.builder()
                .projectId(projectId)
                .shotId(shotId)
                .frameRole(ShotFrameRole.FIRST)
                .versionNo(versionNo)
                .artifactId(sourceFrame.getArtifactId())
                .mediaUrl(mediaUrl)
                .promptDraft("复刻上一镜（" + previousShot.getShotNumber() + "）" + sourceFrame.getFrameRole().name() + " v" + sourceFrame.getVersionNo())
                .inputSnapshotJson(snapshotJson)
                .dependencyRefsJson(codec.write(refs))
                .reviewStatus(ShotMediaReviewStatus.PENDING)
                .stale(false)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        repository.insertFrame(newFrame);

        boolean adopt = request == null || !Boolean.FALSE.equals(request.adopt());
        if (adopt) {
            applyFrameAdoption(projectId, currentShot, newFrame, actor);
        }
        StoryboardShot refreshed = requireShot(projectId, shotId);
        ShotFrameView view = toFrameView(newFrame, refreshed, null, sourceArtifact, project.getOwnerUserId());
        log.info("Storyboard frame carried over projectId={} sourceShotId={} sourceFrameId={} targetShotId={} newFrameId={}",
                projectId, previousShot.getId(), sourceFrame.getId(), shotId, newFrame.getId());
        return new FrameCarryOverResponse(view, previousShot.getId(), previousShot.getShotNumber(),
                sourceFrame.getId(), sourceFrame.getFrameRole().name(), warnings);
    }

    /**
     * 按确定性优先级编排单镜参考图计划（本镜首帧 > 场景与可见核心角色变体 > 关键道具 > 画风锚点），
     * 缺少硬依赖时显式返回阻断错误，绝不静默降级为纯文生图或丢弃角色设定图。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param target 编译/调度目标（FIRST_FRAME / LAST_FRAME / VIDEO）
     * @param userId 当前登录用户主键
     * @return 有序参考图计划、阻断项与风险提示
     */
    @Transactional(readOnly = true)
    public ShotReferencePlanResponse buildReferencePlan(long projectId, long shotId, String target, long userId) {
        MangaProject project = projectService.requireAccessibleProject(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        StoryboardScene scene = shot.getSceneId() == null ? null
                : repository.findScene(projectId, shot.getSceneId()).orElse(null);
        ShotContinuityState state = parseJson(shot.getContinuityStateJson(), ShotContinuityState.class);
        if (state == null) {
            state = ShotContinuityState.empty();
        }
        String normalizedTarget = StringUtils.hasText(target) ? target.trim().toUpperCase(Locale.ROOT) : "FIRST_FRAME";

        List<ReferenceAnchorItem> references = new ArrayList<>();
        List<String> blockingErrors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int priority = 1;

        boolean needsFirstFrame = "LAST_FRAME".equals(normalizedTarget)
                || ("VIDEO".equals(normalizedTarget)
                && (shot.getDriveMode() == null || shot.getDriveMode() == ShotDriveMode.I2V || shot.getDriveMode() == ShotDriveMode.FLF2V));
        if (needsFirstFrame) {
            if (shot.getAdoptedFirstFrameId() == null) {
                blockingErrors.add("当前目标（" + normalizedTarget + "）强依赖已采纳首帧，请先审核并采纳本镜首帧，禁止静默降级为文生");
            } else {
                StoryboardShotFrame first = repository.findFrame(projectId, shot.getAdoptedFirstFrameId()).orElse(null);
                if (first != null) {
                    CreativeArtifact firstArt = first.getArtifactId() == null ? null
                            : repository.findArtifactsByIds(List.of(first.getArtifactId())).get(first.getArtifactId());
                    String url = firstArt != null && StringUtils.hasText(firstArt.getUrl()) ? firstArt.getUrl() : first.getMediaUrl();
                    references.add(new ReferenceAnchorItem(priority++, "FIRST_FRAME", null, null, first.getArtifactId(),
                            "本镜已采纳首帧 v" + first.getVersionNo(), "FIRST",
                            resolveImagePreview(url, first.getArtifactId() != null || firstArt != null, project.getOwnerUserId()), true));
                    if (first.getReviewStatus() != ShotMediaReviewStatus.APPROVED) {
                        warnings.add("本镜首帧尚未标记为人工审核通过（APPROVED），建议先验收首帧再发起下游生成");
                    }
                    if (Boolean.TRUE.equals(first.getStale())) {
                        warnings.add("本镜首帧当前处于待复核（STALE）状态，请确认是否需要先重绘首帧");
                    }
                }
            }
        }
        if ("VIDEO".equals(normalizedTarget) && shot.getDriveMode() == ShotDriveMode.FLF2V) {
            if (shot.getAdoptedLastFrameId() == null) {
                blockingErrors.add("当前镜头驱动模式为首尾帧闭环（FLF2V），尚未采纳尾帧；请补生成尾帧或改用 I2V，禁止静默丢弃尾帧");
            } else {
                StoryboardShotFrame last = repository.findFrame(projectId, shot.getAdoptedLastFrameId()).orElse(null);
                if (last != null) {
                    CreativeArtifact lastArt = last.getArtifactId() == null ? null
                            : repository.findArtifactsByIds(List.of(last.getArtifactId())).get(last.getArtifactId());
                    String url = lastArt != null && StringUtils.hasText(lastArt.getUrl()) ? lastArt.getUrl() : last.getMediaUrl();
                    references.add(new ReferenceAnchorItem(priority++, "LAST_FRAME", null, null, last.getArtifactId(),
                            "本镜已采纳尾帧 v" + last.getVersionNo(), "LAST",
                            resolveImagePreview(url, last.getArtifactId() != null || lastArt != null, project.getOwnerUserId()), true));
                }
            }
        }

        Set<Long> assetIds = new LinkedHashSet<>();
        if (scene != null && scene.getSceneAssetId() != null) {
            assetIds.add(scene.getSceneAssetId());
        }
        if (state.characterStates() != null) {
            for (CharacterShotState cs : state.characterStates()) {
                if (cs.assetId() != null) assetIds.add(cs.assetId());
                if (cs.propAssetId() != null) assetIds.add(cs.propAssetId());
            }
        }
        Map<Long, ProjectAsset> assetsById = assetIds.isEmpty() ? Map.of()
                : assetRepository.findProjectAssetsByIds(projectId, assetIds).stream()
                        .collect(Collectors.toMap(ProjectAsset::getId, Function.identity()));
        List<AssetVisual> allVisuals = assetIds.isEmpty() ? List.of() : assetRepository.findVisuals(assetIds);
        Map<Long, AssetVisual> visualsById = allVisuals.stream()
                .collect(Collectors.toMap(AssetVisual::getId, Function.identity(), (l, r) -> l));
        Map<Long, List<AssetVisual>> visualsByAsset = allVisuals.stream()
                .collect(Collectors.groupingBy(AssetVisual::getProjectAssetId));
        List<Long> artifactIds = new ArrayList<>();
        for (AssetVisual v : allVisuals) {
            if (v.getCurrentArtifactId() != null) artifactIds.add(v.getCurrentArtifactId());
        }
        AssetVisual styleAnchorVisual = project.getStyleAnchorVisualId() == null ? null
                : assetRepository.findVisual(project.getStyleAnchorVisualId()).orElse(null);
        if (styleAnchorVisual != null && styleAnchorVisual.getCurrentArtifactId() != null) {
            artifactIds.add(styleAnchorVisual.getCurrentArtifactId());
        }
        Map<Long, CreativeArtifact> artifactsById = repository.findArtifactsByIds(artifactIds);

        if (scene != null && scene.getSceneAssetId() != null) {
            ProjectAsset sceneAsset = assetsById.get(scene.getSceneAssetId());
            AssetVisual sceneVisual = pickAssetVisual(sceneAsset, null, visualsById, visualsByAsset);
            if (sceneVisual == null || sceneVisual.getCurrentArtifactId() == null) {
                if ("FIRST_FRAME".equals(normalizedTarget)) {
                    blockingErrors.add("场次已关联场景资产《" + (sceneAsset == null ? scene.getSceneAssetId() : sceneAsset.getDisplayName())
                            + "》，但尚未生成有效场景设定图，请先补齐场景图避免首帧自由发挥偏离布景");
                } else {
                    warnings.add("场次场景资产尚未生成有效场景设定图");
                }
            } else {
                CreativeArtifact art = artifactsById.get(sceneVisual.getCurrentArtifactId());
                references.add(new ReferenceAnchorItem(priority++, "SCENE", sceneAsset.getId(), sceneVisual.getId(),
                        sceneVisual.getCurrentArtifactId(),
                        sceneAsset.getDisplayName() + " · " + sceneVisual.getDisplayName(),
                        sceneVisual.getVariantTag(),
                        art == null ? null : mediaStorageService.previewGeneratedMedia(art.getUrl()), true));
            }
        } else if ("FIRST_FRAME".equals(normalizedTarget)) {
            warnings.add("导演场次尚未绑定场景资产，建议先在场次导演卡中绑定场景空镜以锁定空间布局与光源");
        }

        if (state.characterStates() != null) {
            for (CharacterShotState cs : state.characterStates()) {
                if (cs.assetId() == null) continue;
                ProjectAsset charAsset = assetsById.get(cs.assetId());
                AssetVisual chosen = pickAssetVisual(charAsset, cs.visualId(), visualsById, visualsByAsset);
                String name = charAsset != null ? charAsset.getDisplayName()
                        : (StringUtils.hasText(cs.assetName()) ? cs.assetName() : "角色#" + cs.assetId());
                if (chosen == null || chosen.getCurrentArtifactId() == null) {
                    warnings.add("可见角色《" + name + "》尚未绑定已生成的造型/状态图，生成易出现换脸或服装漂移");
                } else {
                    CreativeArtifact art = artifactsById.get(chosen.getCurrentArtifactId());
                    references.add(new ReferenceAnchorItem(priority++, "CHARACTER_VARIANT", cs.assetId(), chosen.getId(),
                            chosen.getCurrentArtifactId(),
                            name + " · " + chosen.getDisplayName(),
                            chosen.getVariantTag(),
                            art == null ? null : mediaStorageService.previewGeneratedMedia(art.getUrl()), true));
                }
            }

            Set<Long> seenProps = new LinkedHashSet<>();
            for (CharacterShotState cs : state.characterStates()) {
                if (cs.propAssetId() == null || !seenProps.add(cs.propAssetId())) continue;
                ProjectAsset propAsset = assetsById.get(cs.propAssetId());
                AssetVisual chosen = pickAssetVisual(propAsset, null, visualsById, visualsByAsset);
                if (chosen != null && chosen.getCurrentArtifactId() != null) {
                    CreativeArtifact art = artifactsById.get(chosen.getCurrentArtifactId());
                    references.add(new ReferenceAnchorItem(priority++, "PROP", cs.propAssetId(), chosen.getId(),
                            chosen.getCurrentArtifactId(),
                            (propAsset == null ? "道具#" + cs.propAssetId() : propAsset.getDisplayName()) + " · " + chosen.getDisplayName(),
                            chosen.getVariantTag(),
                            art == null ? null : mediaStorageService.previewGeneratedMedia(art.getUrl()), false));
                }
            }
        }

        if (!"VIDEO".equals(normalizedTarget) && styleAnchorVisual != null && styleAnchorVisual.getCurrentArtifactId() != null) {
            CreativeArtifact art = artifactsById.get(styleAnchorVisual.getCurrentArtifactId());
            references.add(new ReferenceAnchorItem(priority, "STYLE_ANCHOR", styleAnchorVisual.getProjectAssetId(),
                    styleAnchorVisual.getId(), styleAnchorVisual.getCurrentArtifactId(),
                    "项目画风锚点 · " + styleAnchorVisual.getDisplayName(),
                    styleAnchorVisual.getVariantTag(),
                    art == null ? null : mediaStorageService.previewGeneratedMedia(art.getUrl()), false));
        }

        return new ShotReferencePlanResponse(shotId, normalizedTarget, references, blockingErrors, warnings);
    }

    /**
     * 批量无 JOIN 查询项目全部角色、场景、道具及其多态衣橱视觉项与场景可站位槽位，供导演工作台下拉选择。
     *
     * @param projectId 项目主键
     * @param userId 当前登录用户主键
     * @return 导演工作台资产选项列表
     */
    @Transactional(readOnly = true)
    public List<DirectingAssetOption> listDirectingAssets(long projectId, long userId) {
        projectService.requireAccessibleProject(projectId, userId);
        List<ProjectAsset> assets = assetRepository.findProject(projectId);
        if (assets.isEmpty()) {
            return List.of();
        }
        List<Long> assetIds = assets.stream().map(ProjectAsset::getId).toList();
        List<AssetVisual> visuals = assetRepository.findVisuals(assetIds);
        List<Long> artifactIds = visuals.stream()
                .map(AssetVisual::getCurrentArtifactId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, CreativeArtifact> artifactsById = repository.findArtifactsByIds(artifactIds);
        Map<Long, List<AssetVisual>> visualsByAsset = visuals.stream()
                .collect(Collectors.groupingBy(AssetVisual::getProjectAssetId));

        return assets.stream().map(asset -> {
            List<DirectingVisualOption> visualOptions = visualsByAsset.getOrDefault(asset.getId(), List.of()).stream()
                    .map(v -> {
                        CreativeArtifact art = v.getCurrentArtifactId() == null ? null : artifactsById.get(v.getCurrentArtifactId());
                        return new DirectingVisualOption(
                                v.getId(),
                                v.getVisualKind() == null ? null : v.getVisualKind().name(),
                                v.getDisplayName(),
                                v.getVariantTag(),
                                v.getCurrentArtifactId(),
                                art == null ? null : mediaStorageService.previewGeneratedMedia(art.getUrl()),
                                Objects.equals(asset.getPrimaryVisualId(), v.getId()));
                    })
                    .toList();
            return new DirectingAssetOption(
                    asset.getId(),
                    asset.getAssetKind() == null ? null : asset.getAssetKind().name(),
                    asset.getDisplayName(),
                    asset.getOverview(),
                    asset.getPrimaryVisualId(),
                    parseSpatialSlots(asset.getSpatialSlotsJson()),
                    visualOptions,
                    parseJson(asset.getVoiceProfileJson(), VoiceProfile.class));
        }).toList();
    }

    /**
     * 更新单个项目资产的场景可站位槽位表或指定视觉项的多态衣橱状态标签（不触发无关下游标脏）。
     *
     * @param projectId 项目主键
     * @param assetId 项目资产主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 更新请求
     * @return 更新后的资产选项视图
     */
    @Transactional
    public DirectingAssetOption updateAssetDirectingMeta(
            long projectId, long assetId, long userId, String actor, AssetDirectingMetaUpdateRequest request) {
        revisionService.lock(projectId, userId);
        assetRepository.findAsset(projectId, assetId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.NOT_FOUND));
        if (request.spatialSlots() != null) {
            assetRepository.updateSpatialSlots(projectId, assetId, codec.write(request.spatialSlots()), actor);
        }
        if (request.visualId() != null) {
            AssetVisual visual = assetRepository.findVisual(request.visualId())
                    .filter(v -> Objects.equals(v.getProjectAssetId(), assetId))
                    .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.NOT_FOUND));
            assetRepository.updateVisualVariantTag(visual.getId(), normalizeOptional(request.variantTag()), actor);
        }
        return listDirectingAssets(projectId, userId).stream()
                .filter(item -> Objects.equals(item.assetId(), assetId))
                .findFirst()
                .orElseThrow();
    }

    /** 按显式指定变体图 > 资产基准图 > 首个已生成图顺序解析资产视觉锚点。 */
    private AssetVisual pickAssetVisual(
            ProjectAsset asset,
            Long preferredVisualId,
            Map<Long, AssetVisual> visualsById,
            Map<Long, List<AssetVisual>> visualsByAsset) {
        if (preferredVisualId != null) {
            AssetVisual preferred = visualsById.get(preferredVisualId);
            if (preferred != null) {
                return preferred;
            }
        }
        if (asset == null) {
            return null;
        }
        if (asset.getPrimaryVisualId() != null && visualsById.containsKey(asset.getPrimaryVisualId())) {
            return visualsById.get(asset.getPrimaryVisualId());
        }
        return visualsByAsset.getOrDefault(asset.getId(), List.of()).stream()
                .filter(v -> v.getCurrentArtifactId() != null)
                .findFirst()
                .orElse(null);
    }

    private List<SpatialSlot> parseSpatialSlots(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception exception) {
            return List.of();
        }
    }

    /** 将关键帧实体与批量查回的作业状态、产物地址装配为前端只读视图。 */
    public ShotFrameView toFrameView(
            StoryboardShotFrame frame,
            StoryboardShot shot,
            GenerationJob job,
            CreativeArtifact artifact,
            long projectOwnerId) {
        String resolvedUrl = artifact != null && StringUtils.hasText(artifact.getUrl())
                ? artifact.getUrl() : frame.getMediaUrl();
        String previewUrl = resolveImagePreview(resolvedUrl, frame.getArtifactId() != null || artifact != null, projectOwnerId);
        boolean adopted = frame.getFrameRole() == ShotFrameRole.FIRST
                ? Objects.equals(shot.getAdoptedFirstFrameId(), frame.getId())
                : Objects.equals(shot.getAdoptedLastFrameId(), frame.getId());
        return new ShotFrameView(
                frame.getId(),
                frame.getShotId(),
                frame.getFrameRole(),
                Objects.requireNonNullElse(frame.getVersionNo(), 1),
                frame.getGenerationJobId(),
                job == null ? null : job.getJobId(),
                job == null ? null : job.getStatus(),
                job == null ? null : job.getProgress(),
                job == null ? null : job.getErrorMessage(),
                frame.getArtifactId(),
                resolvedUrl,
                previewUrl,
                frame.getPromptDraft(),
                frame.getSubmittedPrompt(),
                frame.getInputSnapshotJson(),
                parseJson(frame.getDependencyRefsJson(), ShotDependencyRefs.class),
                Objects.requireNonNullElse(frame.getReviewStatus(), ShotMediaReviewStatus.PENDING),
                frame.getReviewNote(),
                Boolean.TRUE.equals(frame.getStale()),
                frame.getStaleReason(),
                adopted,
                frame.getCreatedAt(),
                frame.getUpdatedAt());
    }

    /** 将候选视频实体与批量查回的作业状态、产物地址装配为前端视图。 */
    public ShotTakeView toTakeView(
            StoryboardShotTake take,
            StoryboardShot shot,
            GenerationJob job,
            CreativeArtifact artifact,
            long projectOwnerId) {
        String resolvedUrl = artifact != null && StringUtils.hasText(artifact.getUrl())
                ? artifact.getUrl() : take.getMediaUrl();
        String previewUrl = StringUtils.hasText(resolvedUrl)
                ? (take.getArtifactId() != null || artifact != null
                        ? mediaStorageService.previewGeneratedMedia(resolvedUrl)
                        : mediaStorageService.previewUserImage(resolvedUrl, projectOwnerId))
                : null;
        String lipsyncPreviewUrl = StringUtils.hasText(take.getLipsyncMediaUrl())
                ? (take.getLipsyncArtifactId() != null
                        ? mediaStorageService.previewGeneratedMedia(take.getLipsyncMediaUrl())
                        : mediaStorageService.previewUserImage(take.getLipsyncMediaUrl(), projectOwnerId))
                : null;
        String motionRefPreviewUrl = StringUtils.hasText(take.getMotionRefUrl())
                ? mediaStorageService.previewUserImage(take.getMotionRefUrl(), projectOwnerId)
                : null;
        return new ShotTakeView(
                take.getId(),
                take.getShotId(),
                Objects.requireNonNullElse(take.getTakeNo(), 1),
                take.getExperimentGroup(),
                Objects.requireNonNullElse(take.getDriveMode(), ShotDriveMode.I2V),
                take.getGenerationJobId(),
                job == null ? null : job.getJobId(),
                job == null ? null : job.getStatus(),
                job == null ? null : job.getProgress(),
                job == null ? null : job.getErrorMessage(),
                take.getArtifactId(),
                resolvedUrl,
                previewUrl,
                take.getProviderKey(),
                take.getModelName(),
                take.getGenerationSeconds(),
                Objects.requireNonNullElse(take.getTrimStartMs(), 0),
                take.getTrimEndMs(),
                take.getPromptDraft(),
                take.getSubmittedPrompt(),
                take.getInputSnapshotJson(),
                parseJson(take.getDependencyRefsJson(), ShotDependencyRefs.class),
                Objects.requireNonNullElse(take.getReviewStatus(), ShotMediaReviewStatus.PENDING),
                parseJson(take.getEvaluationJson(), ShotTakeEvaluation.class),
                Boolean.TRUE.equals(take.getStale()),
                take.getStaleReason(),
                Objects.equals(shot.getAdoptedTakeId(), take.getId()),
                take.getLipsyncArtifactId(),
                take.getLipsyncMediaUrl(),
                lipsyncPreviewUrl,
                Objects.requireNonNullElse(take.getLipsyncStatus(), LipSyncStatus.NOT_REQUIRED),
                take.getMotionRefUrl(),
                motionRefPreviewUrl,
                parseJson(take.getMotionRefMetaJson(), MotionRefMeta.class),
                take.getCreatedAt(),
                take.getUpdatedAt());
    }

    /** 切换首/尾帧采纳指针，并精准标脏依赖旧帧的下游尾帧与候选视频。 */
    private void applyFrameAdoption(long projectId, StoryboardShot shot, StoryboardShotFrame frame, String actor) {
        if (frame.getFrameRole() == ShotFrameRole.FIRST) {
            Long previousFirstId = shot.getAdoptedFirstFrameId();
            repository.adoptFirstFrame(projectId, shot.getId(), frame.getId(),
                    frame.getArtifactId(), frame.getMediaUrl(), actor);
            if (!Objects.equals(previousFirstId, frame.getId())) {
                lineageService.markStaleOnFrameAdopted(projectId, shot.getId(), ShotFrameRole.FIRST,
                        previousFirstId, frame.getId(),
                        "镜头已切换采纳首帧（v" + frame.getVersionNo() + "），依赖旧首帧的尾帧与视频待复核", actor);
            }
        } else {
            Long previousLastId = shot.getAdoptedLastFrameId();
            repository.adoptLastFrame(projectId, shot.getId(), frame.getId(), actor);
            if (!Objects.equals(previousLastId, frame.getId())) {
                lineageService.markStaleOnFrameAdopted(projectId, shot.getId(), ShotFrameRole.LAST,
                        previousLastId, frame.getId(),
                        "镜头已切换采纳尾帧（v" + frame.getVersionNo() + "），依赖旧尾帧的视频待复核", actor);
            }
        }
    }

    /** 自动采集本次生成实际引用的场次、分镜、首尾帧、资产视觉项、对白及模型配置版本。 */
    private ShotDependencyRefs captureDependencies(
            long projectId,
            StoryboardScene scene,
            StoryboardShot shot,
            boolean includeFirstFrame,
            boolean includeVideoDeps,
            GenerationJob linkedJob) {
        ShotContinuityState state = parseJson(shot.getContinuityStateJson(), ShotContinuityState.class);
        Set<Long> assetIds = new LinkedHashSet<>();
        Set<Long> visualIds = new LinkedHashSet<>();
        if (scene != null && scene.getSceneAssetId() != null) {
            assetIds.add(scene.getSceneAssetId());
        }
        if (state != null && state.characterStates() != null) {
            for (CharacterShotState cs : state.characterStates()) {
                if (cs.assetId() != null) {
                    assetIds.add(cs.assetId());
                }
                if (cs.propAssetId() != null) {
                    assetIds.add(cs.propAssetId());
                }
                if (cs.visualId() != null) {
                    visualIds.add(cs.visualId());
                }
            }
        }
        Map<Long, Long> visualArtifacts = new LinkedHashMap<>();
        if (!assetIds.isEmpty()) {
            List<AssetVisual> visuals = assetRepository.findVisuals(new ArrayList<>(assetIds));
            for (AssetVisual visual : visuals) {
                if ((visualIds.isEmpty() || visualIds.contains(visual.getId())) && visual.getCurrentArtifactId() != null) {
                    visualArtifacts.put(visual.getId(), visual.getCurrentArtifactId());
                }
            }
        }
        Map<Long, Integer> dialogueVersions = new LinkedHashMap<>();
        if (includeVideoDeps && scene != null && state != null && state.trigger() != null
                && state.trigger().dialogueId() != null) {
            for (StoryboardDialogue dlg : repository.findDialogues(projectId, scene.getId())) {
                if (Objects.equals(dlg.getId(), state.trigger().dialogueId())) {
                    dialogueVersions.put(dlg.getId(), Objects.requireNonNullElse(dlg.getContentVersion(), 1));
                }
            }
        }
        Long firstFrameId = includeFirstFrame ? shot.getAdoptedFirstFrameId() : null;
        Long lastFrameId = includeVideoDeps ? shot.getAdoptedLastFrameId() : null;
        return new ShotDependencyRefs(
                scene == null ? null : scene.getId(),
                scene == null ? null : Objects.requireNonNullElse(scene.getContentVersion(), 1),
                Objects.requireNonNullElse(shot.getContentVersion(), 1),
                firstFrameId,
                lastFrameId,
                visualArtifacts.isEmpty() ? null : visualArtifacts,
                assetIds.isEmpty() ? null : new ArrayList<>(assetIds),
                dialogueVersions.isEmpty() ? null : dialogueVersions,
                linkedJob == null ? null : linkedJob.getConfigId(),
                null);
    }

    /** 构造不可变脱敏输入快照 JSON，确保每次生成的参数与版本 100% 可复盘。 */
    private String buildSnapshotJson(
            Map<String, Object> explicitSnapshot,
            StoryboardScene scene,
            StoryboardShot shot,
            ShotDependencyRefs refs,
            GenerationJob linkedJob,
            String promptDraft,
            String submittedPrompt) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        if (explicitSnapshot != null && !explicitSnapshot.isEmpty()) {
            snapshot.putAll(explicitSnapshot);
        }
        snapshot.putIfAbsent("sceneId", scene == null ? null : scene.getId());
        snapshot.putIfAbsent("sceneVersion", scene == null ? null : scene.getContentVersion());
        snapshot.putIfAbsent("shotId", shot.getId());
        snapshot.putIfAbsent("shotVersion", shot.getContentVersion());
        snapshot.putIfAbsent("driveMode", shot.getDriveMode());
        snapshot.putIfAbsent("motionDifficulty", shot.getMotionDifficulty());
        snapshot.putIfAbsent("dependencyRefs", refs);
        if (StringUtils.hasText(promptDraft)) {
            snapshot.putIfAbsent("promptDraft", promptDraft.strip());
        }
        if (StringUtils.hasText(submittedPrompt)) {
            snapshot.putIfAbsent("submittedPrompt", submittedPrompt.strip());
        }
        if (linkedJob != null) {
            snapshot.putIfAbsent("generationJobId", linkedJob.getId());
            snapshot.putIfAbsent("generationJobKey", linkedJob.getJobId());
            snapshot.putIfAbsent("provider", linkedJob.getProvider());
            snapshot.putIfAbsent("configId", linkedJob.getConfigId());
        }
        return codec.write(snapshot);
    }

    private GenerationJob resolveJob(long projectId, long shotId, String jobKey) {
        if (!StringUtils.hasText(jobKey)) {
            return null;
        }
        GenerationJob job = repository.findJobByBusinessId(projectId, jobKey)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.NOT_FOUND));
        if (job.getShotId() != null && !Objects.equals(job.getShotId(), shotId)) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
        }
        return job;
    }

    private CreativeArtifact requireArtifact(long projectId, long artifactId) {
        CreativeArtifact artifact = repository.findArtifactsByIds(List.of(artifactId)).get(artifactId);
        if (artifact == null || !Objects.equals(artifact.getProjectId(), projectId)) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.NOT_FOUND);
        }
        return artifact;
    }

    private StoryboardShot requireShot(long projectId, long shotId) {
        return repository.findShot(projectId, shotId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private StoryboardShotFrame requireShotFrame(long projectId, long shotId, long frameId) {
        return repository.findFrame(projectId, frameId)
                .filter(frame -> Objects.equals(frame.getShotId(), shotId))
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_FRAME_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private StoryboardShotTake requireShotTake(long projectId, long shotId, long takeId) {
        return repository.findTake(projectId, takeId)
                .filter(take -> Objects.equals(take.getShotId(), shotId))
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_TAKE_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private void validateTrimWindow(int trimStartMs, Integer trimEndMs) {
        if (trimStartMs < 0 || (trimEndMs != null && trimEndMs <= trimStartMs)) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
        }
    }

    private String resolveImagePreview(String url, boolean generated, long ownerId) {
        if (!StringUtils.hasText(url)) {
            return null;
        }
        return generated
                ? mediaStorageService.previewGeneratedMedia(url)
                : mediaStorageService.previewUserImage(url, ownerId);
    }

    private <T> T parseJson(String json, Class<T> type) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return codec.read(json, type);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static String normalizeOptional(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
