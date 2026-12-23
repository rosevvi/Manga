package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.generation.GenerationJobStatus;
import com.manga.agent.prompt.StoryboardVideoPromptCompiler;
import com.manga.common.enums.MotionDifficulty;
import com.manga.common.enums.NarrativeRealityMode;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.TtsSynthesisStatus;
import com.manga.common.exception.BusinessException;
import com.manga.dto.directing.StoryboardDirectingContracts.DialogueItemRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.DialogueView;
import com.manga.dto.directing.StoryboardDirectingContracts.ExperimentGroupSummary;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneDialoguesSaveRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneExperimentSummaryResponse;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneUpsertRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotDirectingUpdateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotDirectingView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileResponse;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeView;
import com.manga.dto.directing.StoryboardDirectingModels.AnimaticReviewRecord;
import com.manga.dto.directing.StoryboardDirectingModels.QcBudgetPolicy;
import com.manga.dto.directing.StoryboardDirectingModels.SceneDirectingNotes;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotDependencyRefs;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTakeEvaluation;
import com.manga.dto.directing.StoryboardDirectingModels.ShotValidationIssue;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AcknowledgeStaleRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AnimaticReviewSaveRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.SceneLineageReportResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.StaleItemSummary;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationJob;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectScriptDialogue;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotFrame;
import com.manga.entity.StoryboardShotTake;
import com.manga.mapper.ProjectScriptDialogueMapper;
import com.manga.repository.StoryboardDirectingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 导演场次、跨镜独立对白、单镜 V2 导演规格、分模式提示词编译与 P0 对照实验聚合服务。
 * 所有聚合读取采用分步批量单表查询与内存装配，彻底避免多表大联查与 N+1 查询。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardSceneService {

    private static final String SCENE_CODE_FORMAT = "SCENE-%03d";

    private final StoryboardDirectingRepository repository;
    private final ProjectScriptDialogueMapper scriptDialogueMapper;
    private final ProjectService projectService;
    private final ProjectRevisionService revisionService;
    private final MediaStorageService mediaStorageService;
    private final StoryboardSemanticFingerprint fingerprint;
    private final StoryboardContinuityValidator validator;
    private final StoryboardLineageService lineageService;
    private final StoryboardMediaLifecycleService mediaLifecycle;
    private final StoryboardVideoPromptCompiler promptCompiler;
    private final ChangeSetCodec codec;

    /**
     * 查询项目（及可选章节）下的全部导演场次，一次无 JOIN 批量装配对白、镜头、关键帧、候选视频与校验告警。
     *
     * @param projectId 项目主键
     * @param chapterId 章节主键（可为空）
     * @param userId 当前登录用户主键
     * @return 按 sortOrder 排列的完整场次视图列表
     */
    @Transactional(readOnly = true)
    public List<SceneView> listScenes(long projectId, Long chapterId, long userId) {
        MangaProject project = projectService.requireAccessibleProject(projectId, userId);
        List<StoryboardScene> scenes = repository.findScenes(projectId, chapterId);
        if (scenes.isEmpty()) {
            return List.of();
        }
        return assembleSceneViews(project, scenes);
    }

    /**
     * 查询单个导演场次完整视图。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @return 导演场次完整视图
     */
    @Transactional(readOnly = true)
    public SceneView getScene(long projectId, long sceneId, long userId) {
        MangaProject project = projectService.requireAccessibleProject(projectId, userId);
        StoryboardScene scene = requireScene(projectId, sceneId);
        return assembleSceneViews(project, List.of(scene)).getFirst();
    }

    /**
     * 新建导演场次，允许同一剧本场景（{@code scriptSceneId}）拆分为多个导演场次，并支持自动导入原剧本对白。
     *
     * @param projectId 项目主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 场次创建请求
     * @return 新建后的完整场次视图
     */
    @Transactional
    public SceneView createScene(long projectId, long userId, String actor, SceneUpsertRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        if (request.chapterId() != null) {
            revisionService.chapter(projectId, request.chapterId());
        }
        int sortOrder = repository.nextSceneSortOrder(projectId, request.chapterId());
        SceneDirectingNotes notes = request.directingNotes() == null ? SceneDirectingNotes.empty() : request.directingNotes();
        StoryboardScene scene = StoryboardScene.builder()
                .projectId(projectId)
                .chapterId(request.chapterId())
                .scriptSceneId(request.scriptSceneId())
                .sceneAssetId(request.sceneAssetId())
                .sortOrder(sortOrder)
                .sceneCode(StringUtils.hasText(request.sceneCode())
                        ? request.sceneCode().strip() : SCENE_CODE_FORMAT.formatted(sortOrder))
                .title(request.title().strip())
                .realityMode(Objects.requireNonNullElse(request.realityMode(), NarrativeRealityMode.PHYSICAL))
                .coreConflict(normalizeOptional(request.coreConflict()))
                .perspective(normalizeOptional(request.perspective()))
                .emotionalArc(normalizeOptional(request.emotionalArc()))
                .lightingDirection(normalizeOptional(request.lightingDirection()))
                .spatialAxis(normalizeOptional(request.spatialAxis()))
                .directingNotesJson(codec.write(notes))
                .contentVersion(1)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        scene.setSemanticHash(fingerprint.sceneHash(scene, notes));
        repository.insertScene(scene);

        if (Boolean.TRUE.equals(request.importScriptDialogues()) && request.scriptSceneId() != null) {
            importDialoguesFromScriptScene(projectId, scene.getId(), request.scriptSceneId(), actor);
        }
        log.info("Storyboard scene created projectId={} sceneId={} scriptSceneId={}",
                projectId, scene.getId(), scene.getScriptSceneId());
        return assembleSceneViews(project, List.of(scene)).getFirst();
    }

    /**
     * 更新导演场次导演卡与连续性圣经；仅在实质视觉语义变化时递增版本并标脏下游，修改展示标题不触发返工。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 更新请求
     * @return 更新后的完整场次视图
     */
    @Transactional
    public SceneView updateScene(long projectId, long sceneId, long userId, String actor, SceneUpsertRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardScene current = requireScene(projectId, sceneId);
        if (request.chapterId() != null) {
            revisionService.chapter(projectId, request.chapterId());
        }
        SceneDirectingNotes existingNotes = parseJson(current.getDirectingNotesJson(), SceneDirectingNotes.class, SceneDirectingNotes.empty());
        SceneDirectingNotes notes = request.directingNotes() != null
                ? new SceneDirectingNotes(
                        request.directingNotes().allowedAdaptation(),
                        request.directingNotes().audienceFocusPoints(),
                        request.directingNotes().explicitExclusions(),
                        request.directingNotes().characterInitialStates(),
                        request.directingNotes().animaticReview() != null
                                ? request.directingNotes().animaticReview() : existingNotes.animaticReview(),
                        request.directingNotes().qcBudgetPolicy() != null
                                ? request.directingNotes().qcBudgetPolicy() : existingNotes.qcBudgetPolicy())
                : existingNotes;

        StoryboardScene updated = StoryboardScene.builder()
                .id(current.getId())
                .projectId(projectId)
                .chapterId(request.chapterId() != null ? request.chapterId() : current.getChapterId())
                .scriptSceneId(request.scriptSceneId() != null ? request.scriptSceneId() : current.getScriptSceneId())
                .sceneAssetId(request.sceneAssetId() != null ? request.sceneAssetId() : current.getSceneAssetId())
                .sortOrder(current.getSortOrder())
                .sceneCode(StringUtils.hasText(request.sceneCode()) ? request.sceneCode().strip() : current.getSceneCode())
                .title(request.title().strip())
                .realityMode(request.realityMode() != null ? request.realityMode() : current.getRealityMode())
                .coreConflict(normalizeOptional(request.coreConflict()))
                .perspective(normalizeOptional(request.perspective()))
                .emotionalArc(normalizeOptional(request.emotionalArc()))
                .lightingDirection(normalizeOptional(request.lightingDirection()))
                .spatialAxis(normalizeOptional(request.spatialAxis()))
                .directingNotesJson(codec.write(notes))
                .updatedBy(actor)
                .build();

        String newHash = fingerprint.sceneHash(updated, notes);
        boolean semanticChanged = !Objects.equals(current.getSemanticHash(), newHash);
        int nextVersion = Objects.requireNonNullElse(current.getContentVersion(), 1) + (semanticChanged ? 1 : 0);
        updated.setContentVersion(nextVersion);
        updated.setSemanticHash(newHash);
        repository.updateScene(updated, projectId);

        if (semanticChanged) {
            lineageService.markStaleOnSceneChanged(projectId, sceneId, nextVersion,
                    "导演场次《" + updated.getTitle() + "》的时空、光源或空间轴线已变更（v" + nextVersion + "），相关画面待复核", actor);
        }
        log.info("Storyboard scene updated projectId={} sceneId={} semanticChanged={} version={}",
                projectId, sceneId, semanticChanged, nextVersion);
        StoryboardScene refreshed = requireScene(projectId, sceneId);
        return assembleSceneViews(project, List.of(refreshed)).getFirst();
    }

    /**
     * 保存场次 S2.5 动态预演三遍审片打卡与 P3 重试/预算熔断策略；
     * 属于管理审核与预算配置，绝不递增场次视觉语义版本，也不会标脏任何已有关键帧或候选视频。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 预演审片与策略保存请求
     * @return 更新后的完整场次视图
     */
    @Transactional
    public SceneView saveAnimaticAndBudgetPolicy(
            long projectId, long sceneId, long userId, String actor, AnimaticReviewSaveRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardScene current = requireScene(projectId, sceneId);
        SceneDirectingNotes notes = parseJson(current.getDirectingNotesJson(), SceneDirectingNotes.class, SceneDirectingNotes.empty());
        AnimaticReviewRecord review = request.animaticReview();
        if (review != null) {
            review = new AnimaticReviewRecord(
                    review.silentPass(),
                    review.audioSyncPass(),
                    review.cutPointPass(),
                    normalizeOptional(review.silentRetellNote()),
                    normalizeOptional(review.audioTimingNote()),
                    normalizeOptional(review.cutPointNote()),
                    java.time.OffsetDateTime.now().toString(),
                    actor);
        }
        QcBudgetPolicy policy = request.qcBudgetPolicy() == null ? null : request.qcBudgetPolicy().normalized();
        SceneDirectingNotes mergedNotes = notes.withReviewAndPolicy(review, policy);

        StoryboardScene updated = StoryboardScene.builder()
                .id(current.getId())
                .projectId(projectId)
                .chapterId(current.getChapterId())
                .scriptSceneId(current.getScriptSceneId())
                .sceneAssetId(current.getSceneAssetId())
                .sortOrder(current.getSortOrder())
                .sceneCode(current.getSceneCode())
                .title(current.getTitle())
                .realityMode(current.getRealityMode())
                .coreConflict(current.getCoreConflict())
                .perspective(current.getPerspective())
                .emotionalArc(current.getEmotionalArc())
                .lightingDirection(current.getLightingDirection())
                .spatialAxis(current.getSpatialAxis())
                .directingNotesJson(codec.write(mergedNotes))
                .contentVersion(current.getContentVersion())
                .semanticHash(current.getSemanticHash())
                .updatedBy(actor)
                .build();
        repository.updateScene(updated, projectId);
        StoryboardScene refreshed = requireScene(projectId, sceneId);
        return assembleSceneViews(project, List.of(refreshed)).getFirst();
    }

    /**
     * 盘点指定导演场次内受上游变更影响的全部待复核关键帧与候选视频，呈现精确血缘影响面。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @return 场次血缘与待复核影响面报告
     */
    @Transactional(readOnly = true)
    public SceneLineageReportResponse inspectSceneLineage(long projectId, long sceneId, long userId) {
        projectService.requireAccessibleProject(projectId, userId);
        StoryboardScene scene = requireScene(projectId, sceneId);
        List<StoryboardShot> shots = repository.findShotsByScenes(projectId, List.of(sceneId));
        if (shots.isEmpty()) {
            return new SceneLineageReportResponse(sceneId, scene.getTitle(),
                    Objects.requireNonNullElse(scene.getContentVersion(), 1), 0, 0, 0, List.of());
        }
        Map<Long, StoryboardShot> shotsById = shots.stream()
                .collect(Collectors.toMap(StoryboardShot::getId, Function.identity()));
        List<Long> shotIds = shots.stream().map(StoryboardShot::getId).toList();
        List<StoryboardShotFrame> frames = repository.findFramesByShots(projectId, shotIds);
        List<StoryboardShotTake> takes = repository.findTakesByShots(projectId, shotIds);

        List<StaleItemSummary> staleItems = new ArrayList<>();
        int staleFrameCount = 0;
        int staleTakeCount = 0;
        int staleAdoptedCount = 0;

        for (StoryboardShotFrame frame : frames) {
            if (!Boolean.TRUE.equals(frame.getStale())) continue;
            staleFrameCount++;
            StoryboardShot shot = shotsById.get(frame.getShotId());
            boolean adopted = shot != null && (Objects.equals(shot.getAdoptedFirstFrameId(), frame.getId())
                    || Objects.equals(shot.getAdoptedLastFrameId(), frame.getId()));
            if (adopted) staleAdoptedCount++;
            staleItems.add(new StaleItemSummary(
                    "FRAME",
                    frame.getId(),
                    frame.getShotId(),
                    shot == null ? null : shot.getShotNumber(),
                    (frame.getFrameRole() == null ? "FRAME" : frame.getFrameRole().name()) + " v" + frame.getVersionNo(),
                    adopted,
                    frame.getStaleReason(),
                    parseJson(frame.getDependencyRefsJson(), ShotDependencyRefs.class, null)));
        }
        for (StoryboardShotTake take : takes) {
            if (!Boolean.TRUE.equals(take.getStale())) continue;
            staleTakeCount++;
            StoryboardShot shot = shotsById.get(take.getShotId());
            boolean adopted = shot != null && Objects.equals(shot.getAdoptedTakeId(), take.getId());
            if (adopted) staleAdoptedCount++;
            staleItems.add(new StaleItemSummary(
                    "TAKE",
                    take.getId(),
                    take.getShotId(),
                    shot == null ? null : shot.getShotNumber(),
                    "Take #" + take.getTakeNo() + (StringUtils.hasText(take.getExperimentGroup()) ? " (" + take.getExperimentGroup() + ")" : ""),
                    adopted,
                    take.getStaleReason(),
                    parseJson(take.getDependencyRefsJson(), ShotDependencyRefs.class, null)));
        }
        return new SceneLineageReportResponse(
                sceneId,
                scene.getTitle(),
                Objects.requireNonNullElse(scene.getContentVersion(), 1),
                staleFrameCount,
                staleTakeCount,
                staleAdoptedCount,
                staleItems);
    }

    /**
     * 批量确认保留场次下指定的待复核关键帧/候选视频并清除其待复核标志。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 批量清除请求
     * @return 更新后的血缘影响面报告
     */
    @Transactional
    public SceneLineageReportResponse acknowledgeSceneStale(
            long projectId, long sceneId, long userId, String actor, AcknowledgeStaleRequest request) {
        revisionService.lock(projectId, userId);
        requireScene(projectId, sceneId);
        List<Long> shotIds = repository.findShotsByScenes(projectId, List.of(sceneId)).stream()
                .map(StoryboardShot::getId).toList();
        if (!shotIds.isEmpty()) {
            Set<Long> allowedFrameIds = repository.findFramesByShots(projectId, shotIds).stream()
                    .map(StoryboardShotFrame::getId).collect(Collectors.toSet());
            Set<Long> allowedTakeIds = repository.findTakesByShots(projectId, shotIds).stream()
                    .map(StoryboardShotTake::getId).collect(Collectors.toSet());
            List<Long> safeFrames = request.frameIds() == null ? List.of()
                    : request.frameIds().stream().filter(allowedFrameIds::contains).toList();
            List<Long> safeTakes = request.takeIds() == null ? List.of()
                    : request.takeIds().stream().filter(allowedTakeIds::contains).toList();
            lineageService.acknowledgeStaleItems(projectId, safeFrames, safeTakes, actor);
        }
        return inspectSceneLineage(projectId, sceneId, userId);
    }

    /**
     * 删除导演场次并解除其下镜头的场次引用（保留镜头本身不误删）。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     */
    @Transactional
    public void deleteScene(long projectId, long sceneId, long userId, String actor) {
        revisionService.lock(projectId, userId);
        requireScene(projectId, sceneId);
        repository.deleteScene(projectId, sceneId, actor);
        log.info("Storyboard scene deleted projectId={} sceneId={}", projectId, sceneId);
    }

    /**
     * 批量保存场次独立对白时间线（支持一句台词跨镜头），仅实质发生台词/语气/时间落点变更时精准标脏下游视频。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 对白列表保存请求
     * @return 保存后的场次独立对白列表
     */
    @Transactional
    public List<DialogueView> saveDialogues(
            long projectId, long sceneId, long userId, String actor, SceneDialoguesSaveRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        requireScene(projectId, sceneId);

        List<StoryboardDialogue> existingList = repository.findDialogues(projectId, sceneId);
        Map<Long, StoryboardDialogue> existingById = existingList.stream()
                .collect(Collectors.toMap(StoryboardDialogue::getId, Function.identity()));

        List<Long> keepIds = new ArrayList<>();
        Map<Long, Integer> changedVersions = new LinkedHashMap<>();
        int sortOrder = 1;
        for (DialogueItemRequest item : request.dialogues()) {
            StoryboardDialogue existing = item.id() == null ? null : existingById.get(item.id());
            if (item.id() != null && existing == null) {
                throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.NOT_FOUND);
            }
            if (item.startOffsetMs() != null && item.endOffsetMs() != null && item.endOffsetMs() < item.startOffsetMs()) {
                throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
            }
            String dialogueType = StringUtils.hasText(item.dialogueType()) ? item.dialogueType().strip() : "DIALOGUE";
            String pronunciation = item.pronunciationText() != null
                    ? normalizeOptional(item.pronunciationText())
                    : (existing == null ? null : existing.getPronunciationText());
            BigDecimal emotionStrength = item.emotionStrength() != null
                    ? BigDecimal.valueOf(Math.max(0.10, Math.min(0.50, item.emotionStrength()))).setScale(2, RoundingMode.HALF_UP)
                    : (existing == null ? null : existing.getEmotionStrength());
            StoryboardDialogue candidate = StoryboardDialogue.builder()
                    .id(existing == null ? null : existing.getId())
                    .projectId(projectId)
                    .sceneId(sceneId)
                    .scriptDialogueId(item.scriptDialogueId())
                    .speakerAssetId(item.speakerAssetId())
                    .speakerName(normalizeOptional(item.speakerName()))
                    .dialogueType(dialogueType)
                    .spokenText(item.spokenText().strip())
                    .pronunciationText(pronunciation)
                    .emotionStrength(emotionStrength)
                    .deliveryTone(normalizeOptional(item.deliveryTone()))
                    .startOffsetMs(item.startOffsetMs())
                    .endOffsetMs(item.endOffsetMs())
                    .sortOrder(sortOrder++)
                    .createdBy(existing == null ? actor : existing.getCreatedBy())
                    .updatedBy(actor)
                    .build();

            if (existing == null) {
                candidate.setContentVersion(1);
                candidate.setTtsStatus(TtsSynthesisStatus.PENDING);
                repository.insertDialogue(candidate);
                keepIds.add(candidate.getId());
            } else {
                boolean changed = fingerprint.dialogueSemanticallyChanged(existing, candidate);
                boolean ttsTextChanged = !Objects.equals(existing.getSpokenText(), candidate.getSpokenText())
                        || !Objects.equals(existing.getPronunciationText(), candidate.getPronunciationText());
                int nextVersion = Objects.requireNonNullElse(existing.getContentVersion(), 1) + (changed ? 1 : 0);
                candidate.setContentVersion(nextVersion);
                candidate.setTtsStatus(ttsTextChanged ? TtsSynthesisStatus.PENDING : existing.getTtsStatus());
                repository.updateDialogue(candidate, projectId);
                keepIds.add(existing.getId());
                if (changed) {
                    changedVersions.put(existing.getId(), nextVersion);
                }
            }
        }

        Set<Long> keptSet = new HashSet<>(keepIds);
        for (StoryboardDialogue old : existingList) {
            if (!keptSet.contains(old.getId())) {
                changedVersions.put(old.getId(), Integer.MAX_VALUE);
            }
        }
        repository.deleteMissingDialogues(projectId, sceneId, keepIds);

        if (!changedVersions.isEmpty()) {
            List<Long> sceneShotIds = repository.findShotsByScenes(projectId, List.of(sceneId)).stream()
                    .map(StoryboardShot::getId).toList();
            lineageService.markStaleOnDialogueChanged(projectId, sceneShotIds, changedVersions,
                    "场次对白文本、语气或落点已修改，引用该对白的视频待复核", actor);
        }
        return repository.findDialogues(projectId, sceneId).stream()
                .map(d -> toDialogueView(d, project.getOwnerUserId())).toList();
    }

    /**
     * 更新单个分镜的 V2 导演规格（叙事目的、三态、驱动模式、L1–L5 难度、跨镜人物状态、双时长），
     * 仅在视觉语义实质变化时递增镜头版本并精准标脏该镜头下的关键帧与候选视频。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 单镜导演规格更新请求
     * @return 更新后的单镜完整导演视图（含实时连续性告警）
     */
    @Transactional
    public ShotDirectingView updateShotDirecting(
            long projectId, long shotId, long userId, String actor, ShotDirectingUpdateRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardShot current = requireShot(projectId, shotId);
        if (request.sceneId() != null) {
            requireScene(projectId, request.sceneId());
        }
        ShotContinuityState nextState = request.continuityState() != null
                ? request.continuityState()
                : parseJson(current.getContinuityStateJson(), ShotContinuityState.class, ShotContinuityState.empty());

        Integer nextDurationSec = request.durationSeconds() != null ? request.durationSeconds() : current.getDurationSeconds();
        Integer nextEditMs = request.editDurationMs() != null ? request.editDurationMs() : current.getEditDurationMs();
        Integer nextGenMs = request.generationDurationMs() != null ? request.generationDurationMs() : current.getGenerationDurationMs();

        StoryboardShot updated = StoryboardShot.builder()
                .id(current.getId())
                .projectId(projectId)
                .sceneId(request.sceneId() != null ? request.sceneId() : current.getSceneId())
                .purpose(request.purpose() != null ? normalizeOptional(request.purpose()) : current.getPurpose())
                .realityMode(request.realityMode() != null ? request.realityMode() : current.getRealityMode())
                .shotType(request.shotType() != null ? normalizeOptional(request.shotType()) : current.getShotType())
                .cameraMovement(request.cameraMovement() != null ? normalizeOptional(request.cameraMovement()) : current.getCameraMovement())
                .driveMode(request.driveMode() != null ? request.driveMode() : Objects.requireNonNullElse(current.getDriveMode(), ShotDriveMode.I2V))
                .motionDifficulty(request.motionDifficulty() != null ? request.motionDifficulty() : Objects.requireNonNullElse(current.getMotionDifficulty(), MotionDifficulty.L2))
                .durationSeconds(Objects.requireNonNullElse(nextDurationSec, 5))
                .editDurationMs(nextEditMs)
                .generationDurationMs(nextGenMs)
                .content(request.content() != null ? normalizeOptional(request.content()) : current.getContent())
                .startState(request.startState() != null ? normalizeOptional(request.startState()) : current.getStartState())
                .coreChange(request.coreChange() != null ? normalizeOptional(request.coreChange()) : current.getCoreChange())
                .endState(request.endState() != null ? normalizeOptional(request.endState()) : current.getEndState())
                .continuityStateJson(codec.write(nextState))
                .soundEffect(request.soundEffect() != null ? normalizeOptional(request.soundEffect()) : current.getSoundEffect())
                .notes(request.notes() != null ? normalizeOptional(request.notes()) : current.getNotes())
                .updatedBy(actor)
                .build();

        String newHash = fingerprint.shotHash(updated, nextState);
        boolean semanticChanged = !Objects.equals(current.getSemanticHash(), newHash);
        int nextVersion = Objects.requireNonNullElse(current.getContentVersion(), 1) + (semanticChanged ? 1 : 0);
        updated.setContentVersion(nextVersion);
        updated.setSemanticHash(newHash);
        repository.updateShotDirecting(updated, projectId);

        if (semanticChanged) {
            lineageService.markStaleOnShotChanged(projectId, shotId, nextVersion,
                    "分镜起止状态、构图或人物表演设定已修改（v" + nextVersion + "），已有关键帧或候选视频待复核", actor);
        }
        StoryboardShot refreshed = requireShot(projectId, shotId);
        return assembleSingleShotView(project, refreshed);
    }

    /**
     * 按驱动模式编译首帧、尾帧或视频高信号动作稿，并同步返回供应商能力边界与连续性校验告警。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param userId 当前登录用户主键
     * @param request 编译请求
     * @return 编译草稿、最终提交正文与告警列表
     */
    @Transactional(readOnly = true)
    public ShotPromptCompileResponse compileShotPrompt(
            long projectId, long shotId, long userId, ShotPromptCompileRequest request) {
        MangaProject project = projectService.requireAccessibleProject(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        StoryboardScene scene = shot.getSceneId() == null ? null
                : repository.findScene(projectId, shot.getSceneId()).orElse(null);
        SceneDirectingNotes sceneNotes = scene == null ? null
                : parseJson(scene.getDirectingNotesJson(), SceneDirectingNotes.class, SceneDirectingNotes.empty());
        List<StoryboardDialogue> dialogues = scene == null ? List.of() : repository.findDialogues(projectId, scene.getId());
        List<StoryboardShot> sceneShots = scene == null ? List.of(shot) : repository.findShotsByScenes(projectId, List.of(scene.getId()));
        Map<Long, ShotContinuityState> stateMap = sceneShots.stream().collect(Collectors.toMap(
                StoryboardShot::getId,
                item -> parseJson(item.getContinuityStateJson(), ShotContinuityState.class, ShotContinuityState.empty())));
        List<ShotValidationIssue> allIssues = validator.validateScene(scene, sceneShots, stateMap);
        List<ShotValidationIssue> shotIssues = allIssues.stream()
                .filter(issue -> issue.shotId() == null || Objects.equals(issue.shotId(), shotId))
                .toList();
        return promptCompiler.compile(project, scene, sceneNotes, shot,
                stateMap.getOrDefault(shotId, ShotContinuityState.empty()),
                dialogues, userId, request, shotIssues);
    }

    /**
     * 汇总指定场次下 P0 各对照实验组（A/B/C/D/E 等）的静音可读率、关键动作完成率、采用率与每秒成片成本。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @return 分组量化汇总报表
     */
    @Transactional(readOnly = true)
    public SceneExperimentSummaryResponse summarizeExperiments(long projectId, long sceneId, long userId) {
        projectService.requireAccessibleProject(projectId, userId);
        StoryboardScene scene = requireScene(projectId, sceneId);
        List<StoryboardShot> shots = repository.findShotsByScenes(projectId, List.of(sceneId));
        if (shots.isEmpty()) {
            return new SceneExperimentSummaryResponse(sceneId, scene.getTitle(), 0, List.of());
        }
        Map<Long, Long> adoptedTakeByShot = shots.stream()
                .filter(shot -> shot.getAdoptedTakeId() != null)
                .collect(Collectors.toMap(StoryboardShot::getId, StoryboardShot::getAdoptedTakeId));
        List<Long> shotIds = shots.stream().map(StoryboardShot::getId).toList();
        List<StoryboardShotTake> takes = repository.findTakesByShots(projectId, shotIds);
        List<Long> jobIds = takes.stream().map(StoryboardShotTake::getGenerationJobId).filter(Objects::nonNull).distinct().toList();
        Map<Long, GenerationJob> jobs = repository.findJobSummariesByIds(jobIds);

        Map<String, List<StoryboardShotTake>> grouped = takes.stream().collect(Collectors.groupingBy(
                take -> StringUtils.hasText(take.getExperimentGroup()) ? take.getExperimentGroup().strip() : "DEFAULT",
                LinkedHashMap::new, Collectors.toList()));

        List<ExperimentGroupSummary> summaries = new ArrayList<>();
        for (Map.Entry<String, List<StoryboardShotTake>> entry : grouped.entrySet()) {
            List<StoryboardShotTake> groupTakes = entry.getValue();
            int total = groupTakes.size();
            int evaluated = 0;
            int silentPass = 0;
            int silentMeasured = 0;
            int actionsCompleted = 0;
            int actionsRequired = 0;
            int adopted = 0;
            int failedJobs = 0;
            int totalCostCents = 0;
            long totalMachineMs = 0;
            long totalManualMs = 0;
            long adoptedMs = 0;

            for (StoryboardShotTake take : groupTakes) {
                boolean isAdopted = Objects.equals(adoptedTakeByShot.get(take.getShotId()), take.getId());
                if (isAdopted) {
                    adopted++;
                    adoptedMs += effectiveClipDurationMs(take);
                }
                GenerationJob job = take.getGenerationJobId() == null ? null : jobs.get(take.getGenerationJobId());
                if (job != null && job.getStatus() == GenerationJobStatus.FAILED) {
                    failedJobs++;
                }
                ShotTakeEvaluation eval = parseJson(take.getEvaluationJson(), ShotTakeEvaluation.class, null);
                if (eval != null) {
                    evaluated++;
                    if (eval.silentReadable() != null) {
                        silentMeasured++;
                        if (Boolean.TRUE.equals(eval.silentReadable())) {
                            silentPass++;
                        }
                    }
                    if (eval.actionRequiredCount() != null && eval.actionRequiredCount() > 0) {
                        actionsRequired += eval.actionRequiredCount();
                        actionsCompleted += Math.min(eval.actionRequiredCount(),
                                Objects.requireNonNullElse(eval.actionCompletedCount(), 0));
                    }
                    totalCostCents += Objects.requireNonNullElse(eval.costCents(), 0);
                    totalMachineMs += Objects.requireNonNullElse(eval.machineDurationMs(), 0L);
                    totalManualMs += Objects.requireNonNullElse(eval.manualDurationMs(), 0L);
                }
            }
            Double silentRate = silentMeasured == 0 ? null : roundRate((double) silentPass / silentMeasured);
            Double actionRate = actionsRequired == 0 ? null : roundRate((double) actionsCompleted / actionsRequired);
            Double adoptionRate = total == 0 ? null : roundRate((double) adopted / total);
            Double costPerAdoptedSec = adoptedMs <= 0 ? null : roundRate(totalCostCents / (adoptedMs / 1000.0));
            summaries.add(new ExperimentGroupSummary(
                    entry.getKey(), total, evaluated, adopted, failedJobs,
                    silentRate, actionRate, adoptionRate, totalCostCents,
                    totalMachineMs, totalManualMs, costPerAdoptedSec));
        }
        return new SceneExperimentSummaryResponse(sceneId, scene.getTitle(), shots.size(), summaries);
    }

    /** 批量无 JOIN 装配多个导演场次及其对白、镜头、关键帧、候选视频与校验告警。 */
    private List<SceneView> assembleSceneViews(MangaProject project, List<StoryboardScene> scenes) {
        long projectId = project.getId();
        List<Long> sceneIds = scenes.stream().map(StoryboardScene::getId).toList();
        Map<Long, List<StoryboardDialogue>> dialoguesByScene = repository.findDialoguesByScenes(projectId, sceneIds)
                .stream().collect(Collectors.groupingBy(StoryboardDialogue::getSceneId));
        List<StoryboardShot> allShots = repository.findShotsByScenes(projectId, sceneIds);
        Map<Long, List<StoryboardShot>> shotsByScene = allShots.stream()
                .collect(Collectors.groupingBy(StoryboardShot::getSceneId));

        ShotMediaBundle bundle = loadMediaBundle(projectId, allShots);
        List<SceneView> result = new ArrayList<>(scenes.size());
        for (StoryboardScene scene : scenes) {
            List<StoryboardShot> sceneShots = shotsByScene.getOrDefault(scene.getId(), List.of());
            Map<Long, ShotContinuityState> stateMap = sceneShots.stream().collect(Collectors.toMap(
                    StoryboardShot::getId,
                    s -> parseJson(s.getContinuityStateJson(), ShotContinuityState.class, ShotContinuityState.empty())));
            List<ShotValidationIssue> allIssues = validator.validateScene(scene, sceneShots, stateMap);
            Map<Long, List<ShotValidationIssue>> issuesByShot = new HashMap<>();
            List<ShotValidationIssue> sceneOnlyIssues = new ArrayList<>();
            for (ShotValidationIssue issue : allIssues) {
                if (issue.shotId() == null) {
                    sceneOnlyIssues.add(issue);
                } else {
                    issuesByShot.computeIfAbsent(issue.shotId(), k -> new ArrayList<>()).add(issue);
                }
            }

            List<ShotDirectingView> shotViews = sceneShots.stream()
                    .map(shot -> toShotView(project, shot, stateMap.get(shot.getId()), bundle,
                            issuesByShot.getOrDefault(shot.getId(), List.of())))
                    .toList();
            List<DialogueView> dialogueViews = dialoguesByScene.getOrDefault(scene.getId(), List.of()).stream()
                    .map(d -> toDialogueView(d, project.getOwnerUserId())).toList();

            result.add(new SceneView(
                    scene.getId(),
                    scene.getProjectId(),
                    scene.getChapterId(),
                    scene.getScriptSceneId(),
                    scene.getSceneAssetId(),
                    Objects.requireNonNullElse(scene.getSortOrder(), 1),
                    scene.getSceneCode(),
                    scene.getTitle(),
                    Objects.requireNonNullElse(scene.getRealityMode(), NarrativeRealityMode.PHYSICAL),
                    scene.getCoreConflict(),
                    scene.getPerspective(),
                    scene.getEmotionalArc(),
                    scene.getLightingDirection(),
                    scene.getSpatialAxis(),
                    parseJson(scene.getDirectingNotesJson(), SceneDirectingNotes.class, SceneDirectingNotes.empty()),
                    Objects.requireNonNullElse(scene.getContentVersion(), 1),
                    dialogueViews,
                    shotViews,
                    sceneOnlyIssues,
                    scene.getCreatedAt(),
                    scene.getUpdatedAt()));
        }
        return result;
    }

    /** 装配单个镜头导演视图（含其所属场次校验上下文）。 */
    private ShotDirectingView assembleSingleShotView(MangaProject project, StoryboardShot shot) {
        StoryboardScene scene = shot.getSceneId() == null ? null
                : repository.findScene(project.getId(), shot.getSceneId()).orElse(null);
        List<StoryboardShot> contextShots = scene == null ? List.of(shot)
                : repository.findShotsByScenes(project.getId(), List.of(scene.getId()));
        Map<Long, ShotContinuityState> stateMap = contextShots.stream().collect(Collectors.toMap(
                StoryboardShot::getId,
                s -> parseJson(s.getContinuityStateJson(), ShotContinuityState.class, ShotContinuityState.empty())));
        List<ShotValidationIssue> issues = validator.validateScene(scene, contextShots, stateMap).stream()
                .filter(issue -> Objects.equals(issue.shotId(), shot.getId())).toList();
        ShotMediaBundle bundle = loadMediaBundle(project.getId(), List.of(shot));
        return toShotView(project, shot, stateMap.get(shot.getId()), bundle, issues);
    }

    /** 常数次批量查询装载一批镜头的关键帧、候选视频、作业状态摘要与产物元数据（零多表 JOIN）。 */
    private ShotMediaBundle loadMediaBundle(long projectId, List<StoryboardShot> shots) {
        if (shots.isEmpty()) {
            return ShotMediaBundle.empty();
        }
        List<Long> shotIds = shots.stream().map(StoryboardShot::getId).toList();
        List<StoryboardShotFrame> frames = repository.findFramesByShots(projectId, shotIds);
        List<StoryboardShotTake> takes = repository.findTakesByShots(projectId, shotIds);

        List<Long> jobIds = new ArrayList<>();
        List<Long> artifactIds = new ArrayList<>();
        for (StoryboardShotFrame f : frames) {
            if (f.getGenerationJobId() != null) jobIds.add(f.getGenerationJobId());
            if (f.getArtifactId() != null) artifactIds.add(f.getArtifactId());
        }
        for (StoryboardShotTake t : takes) {
            if (t.getGenerationJobId() != null) jobIds.add(t.getGenerationJobId());
            if (t.getArtifactId() != null) artifactIds.add(t.getArtifactId());
        }
        Map<Long, GenerationJob> jobsById = repository.findJobSummariesByIds(jobIds);
        Map<Long, CreativeArtifact> artifactsById = repository.findArtifactsByIds(artifactIds);
        Map<Long, List<StoryboardShotFrame>> framesByShot = frames.stream()
                .collect(Collectors.groupingBy(StoryboardShotFrame::getShotId));
        Map<Long, List<StoryboardShotTake>> takesByShot = takes.stream()
                .collect(Collectors.groupingBy(StoryboardShotTake::getShotId));
        return new ShotMediaBundle(framesByShot, takesByShot, jobsById, artifactsById);
    }

    private ShotDirectingView toShotView(
            MangaProject project,
            StoryboardShot shot,
            ShotContinuityState state,
            ShotMediaBundle bundle,
            List<ShotValidationIssue> issues) {
        List<ShotFrameView> frameViews = bundle.framesByShot().getOrDefault(shot.getId(), List.of()).stream()
                .map(frame -> mediaLifecycle.toFrameView(frame, shot,
                        frame.getGenerationJobId() == null ? null : bundle.jobsById().get(frame.getGenerationJobId()),
                        frame.getArtifactId() == null ? null : bundle.artifactsById().get(frame.getArtifactId()),
                        project.getOwnerUserId()))
                .toList();
        List<ShotTakeView> takeViews = bundle.takesByShot().getOrDefault(shot.getId(), List.of()).stream()
                .map(take -> mediaLifecycle.toTakeView(take, shot,
                        take.getGenerationJobId() == null ? null : bundle.jobsById().get(take.getGenerationJobId()),
                        take.getArtifactId() == null ? null : bundle.artifactsById().get(take.getArtifactId()),
                        project.getOwnerUserId()))
                .toList();
        String fallbackPreview = StringUtils.hasText(shot.getImageUrl())
                ? (shot.getImageArtifactId() != null
                        ? mediaStorageService.previewGeneratedMedia(shot.getImageUrl())
                        : mediaStorageService.previewUserImage(shot.getImageUrl(), project.getOwnerUserId()))
                : null;
        return new ShotDirectingView(
                shot.getId(),
                shot.getProjectId(),
                shot.getChapterId(),
                shot.getSceneId(),
                Objects.requireNonNullElse(shot.getSortOrder(), 1),
                shot.getShotNumber(),
                shot.getTitle(),
                shot.getPurpose(),
                shot.getRealityMode(),
                shot.getSceneName(),
                shot.getShotType(),
                shot.getCameraMovement(),
                Objects.requireNonNullElse(shot.getDriveMode(), ShotDriveMode.I2V),
                Objects.requireNonNullElse(shot.getMotionDifficulty(), MotionDifficulty.L2),
                Objects.requireNonNullElse(shot.getDurationSeconds(), 0),
                shot.getEditDurationMs(),
                shot.getGenerationDurationMs(),
                shot.getContent(),
                shot.getStartState(),
                shot.getCoreChange(),
                shot.getEndState(),
                state == null ? ShotContinuityState.empty() : state,
                shot.getDialogue(),
                shot.getSoundEffect(),
                shot.getNotes(),
                shot.getVideoPrompt(),
                shot.getVideoPromptZh(),
                shot.getStatus(),
                Objects.requireNonNullElse(shot.getContentVersion(), 1),
                shot.getAdoptedFirstFrameId(),
                shot.getAdoptedLastFrameId(),
                shot.getAdoptedTakeId(),
                fallbackPreview,
                frameViews,
                takeViews,
                issues);
    }

    /** 将原剧本场景的对白顺序复制为导演场次独立对白，保留来源引用。 */
    private void importDialoguesFromScriptScene(long projectId, long storyboardSceneId, long scriptSceneId, String actor) {
        List<ProjectScriptDialogue> scriptDialogues = scriptDialogueMapper.findBySceneId(scriptSceneId);
        int sortOrder = 1;
        for (ProjectScriptDialogue item : scriptDialogues) {
            if (!StringUtils.hasText(item.getText())) {
                continue;
            }
            repository.insertDialogue(StoryboardDialogue.builder()
                    .projectId(projectId)
                    .sceneId(storyboardSceneId)
                    .scriptDialogueId(item.getId())
                    .speakerName(normalizeOptional(item.getSpeaker()))
                    .dialogueType(StringUtils.hasText(item.getDialogueType()) ? item.getDialogueType().strip() : "DIALOGUE")
                    .spokenText(item.getText().strip())
                    .ttsStatus(TtsSynthesisStatus.PENDING)
                    .sortOrder(sortOrder++)
                    .contentVersion(1)
                    .createdBy(actor)
                    .updatedBy(actor)
                    .build());
        }
    }

    private DialogueView toDialogueView(StoryboardDialogue dialogue, long projectOwnerId) {
        String audioPreview = StringUtils.hasText(dialogue.getAudioUrl())
                ? (dialogue.getAudioArtifactId() != null
                        ? mediaStorageService.previewGeneratedMedia(dialogue.getAudioUrl())
                        : mediaStorageService.previewUserAudio(dialogue.getAudioUrl(), projectOwnerId))
                : null;
        return new DialogueView(
                dialogue.getId(),
                dialogue.getSceneId(),
                dialogue.getScriptDialogueId(),
                dialogue.getSpeakerAssetId(),
                dialogue.getSpeakerName(),
                dialogue.getDialogueType(),
                dialogue.getSpokenText(),
                dialogue.getPronunciationText(),
                dialogue.getEmotionStrength() == null ? null : dialogue.getEmotionStrength().doubleValue(),
                dialogue.getDeliveryTone(),
                dialogue.getStartOffsetMs(),
                dialogue.getEndOffsetMs(),
                dialogue.getAudioArtifactId(),
                dialogue.getAudioUrl(),
                audioPreview,
                dialogue.getActualDurationMs(),
                Objects.requireNonNullElse(dialogue.getTtsStatus(), TtsSynthesisStatus.PENDING),
                Objects.requireNonNullElse(dialogue.getSortOrder(), 1),
                Objects.requireNonNullElse(dialogue.getContentVersion(), 1));
    }

    private StoryboardScene requireScene(long projectId, long sceneId) {
        return repository.findScene(projectId, sceneId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SCENE_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private StoryboardShot requireShot(long projectId, long shotId) {
        return repository.findShot(projectId, shotId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private <T> T parseJson(String json, Class<T> type, T fallback) {
        if (!StringUtils.hasText(json)) {
            return fallback;
        }
        try {
            return codec.read(json, type);
        } catch (RuntimeException exception) {
            return fallback;
        }
    }

    private static long effectiveClipDurationMs(StoryboardShotTake take) {
        int start = Objects.requireNonNullElse(take.getTrimStartMs(), 0);
        if (take.getTrimEndMs() != null && take.getTrimEndMs() > start) {
            return take.getTrimEndMs() - start;
        }
        int seconds = Objects.requireNonNullElse(take.getGenerationSeconds(), 5);
        return Math.max(1000L, seconds * 1000L - start);
    }

    private static double roundRate(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    private static String normalizeOptional(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }

    private record ShotMediaBundle(
            Map<Long, List<StoryboardShotFrame>> framesByShot,
            Map<Long, List<StoryboardShotTake>> takesByShot,
            Map<Long, GenerationJob> jobsById,
            Map<Long, CreativeArtifact> artifactsById
    ) {
        static ShotMediaBundle empty() {
            return new ShotMediaBundle(Map.of(), Map.of(), Map.of(), Map.of());
        }
    }
}
