package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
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
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotDependencyRefs;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTakeEvaluation;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationJob;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotFrame;
import com.manga.entity.StoryboardShotTake;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardDirectingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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
    private final ProjectRevisionService revisionService;
    private final MediaStorageService mediaStorageService;
    private final StoryboardLineageService lineageService;
    private final ChangeSetCodec codec;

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
