package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.StoryboardChangeSet;
import com.manga.common.enums.MotionDifficulty;
import com.manga.common.enums.NarrativeRealityMode;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.ProjectWorkflowStage;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.StoryboardShotStatus;
import com.manga.common.exception.BusinessException;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.StoryboardShotCreateRequest;
import com.manga.dto.StoryboardShotOrderRequest;
import com.manga.dto.StoryboardShotResponse;
import com.manga.dto.StoryboardShotUpdateRequest;
import com.manga.dto.StoryboardImageSnapshot;
import com.manga.dto.StoryboardVideoArtifact;
import com.manga.agent.changeset.ChangeSetResponseCode;
import com.manga.dto.directing.StoryboardDirectingModels.SceneDirectingNotes;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotRequiredEvent;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.repository.GenerationJobRepository;
import com.manga.repository.StoryboardDirectingRepository;
import com.manga.repository.StoryboardShotRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.manga.common.constant.StoryboardConstants.SHOT_NUMBER_FORMAT;

/** 提供项目内分镜镜头的编辑、删除与批量排序能力。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardShotService {

    private final StoryboardShotRepository storyboardShotRepository;
    private final ProjectService projectService;
    private final ProjectWorkflowService workflowService;
    private final ProjectRevisionService revisionService;
    private final MediaStorageService mediaStorageService;
    private final GenerationJobRepository generationJobs;

    /** 可选 V2 导演场次持久化组件，审批含 V2 导演字段的分镜提案时自动落库场次与跨镜对白。 */
    private StoryboardDirectingRepository directingRepository;
    private StoryboardSemanticFingerprint semanticFingerprint;
    private ChangeSetCodec codec;

    @Autowired(required = false)
    void setV2DirectingComponents(
            StoryboardDirectingRepository directingRepository,
            StoryboardSemanticFingerprint semanticFingerprint,
            ChangeSetCodec codec) {
        this.directingRepository = directingRepository;
        this.semanticFingerprint = semanticFingerprint;
        this.codec = codec;
    }
    /** 预览采用时读取同一项目版本下的当前图片，客户端不能自行指定原图。 */
    @Transactional
    public StoryboardImageSnapshot imageSnapshot(long projectId, long shotId, long userId) {
        var project = revisionService.lock(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        return new StoryboardImageSnapshot(shotId, shot.getTitle(), project.getRevision(),
                previewImage(shot, project.getOwnerUserId()), shot.getImageArtifactId());
    }
    /** 只在预览版本仍有效时采用；与产物审计事务一起提交或回滚。 */
    @Transactional
    public long adoptGeneratedImage(long projectId, long shotId, long userId, long expectedRevision,
            long artifactId, String url, String actor) {
        var project = revisionService.lock(projectId, userId);
        if (!Objects.equals(project.getRevision(), expectedRevision)) throw new BusinessException(ChangeSetResponseCode.REVISION_CONFLICT, HttpStatus.CONFLICT);
        StoryboardShot shot = requireShot(projectId, shotId);
        revisionService.edit(projectId, userId, shot.getChapterId(), actor);
        if (!storyboardShotRepository.adoptImage(projectId, shotId, artifactId, url, actor)) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND);
        }
        workflowService.advanceTo(projectId, ProjectWorkflowStage.ASSETS, actor);
        log.info("Generated image adopted projectId={} shotId={} artifactId={} userId={}", projectId, shotId, artifactId, userId);
        return project.getRevision() + 1;
    }

    /** 视频工作台一次读取全部镜头的已发布视频，其他调用沿用参考图预览。 */
    public List<StoryboardShotResponse> findAll(long projectId, Long chapterId, boolean videoPreview) {
        long userId = SecurityUtils.requireCurrentUserId();
        var project = projectService.requireAccessibleProject(projectId, userId);
        Map<Long, StoryboardVideoArtifact> videos = videoPreview
                ? generationJobs.latestStoryboardVideos(userId, projectId, chapterId).stream()
                        .collect(Collectors.toMap(StoryboardVideoArtifact::shotId, Function.identity()))
                : Map.of();
        return storyboardShotRepository.findAllByProjectId(projectId, chapterId).stream()
                .map(shot -> videoPreview
                        ? toResponse(shot, null, previewVideo(videos.get(shot.getId())))
                        : toResponse(shot, previewImage(shot, project.getOwnerUserId())))
                .toList();
    }

    /** 按显式用户范围查询分镜，供异步助手工具调用。 */
    public List<StoryboardShotResponse> findAllForUser(long projectId, long userId, Long chapterId) {
        projectService.requireAccessibleProject(projectId, userId);
        return storyboardShotRepository.findAllByProjectId(projectId, chapterId).stream()
                .map(shot -> toResponse(shot, null)).toList();
    }

    /** 创建项目分镜镜头。 */
    @Transactional
    public StoryboardShotResponse create(long projectId, StoryboardShotCreateRequest request) {
        requireProject(projectId);
        advanceChapterRevision(projectId, request.chapterId());
        String actor = SecurityUtils.requireCurrentUsername();
        int sortOrder = storyboardShotRepository.nextSortOrder(projectId);
        StoryboardShot shot = StoryboardShot.builder()
                .projectId(projectId)
                .chapterId(request.chapterId())
                .sortOrder(sortOrder)
                .shotNumber(SHOT_NUMBER_FORMAT.formatted(sortOrder))
                .title(request.title().trim())
                .sceneName(normalize(request.sceneName()))
                .shotType(normalize(request.shotType()))
                .cameraMovement(normalize(request.cameraMovement()))
                .durationSeconds(request.durationSeconds() == null ? 0 : request.durationSeconds())
                .content(normalize(request.content()))
                .dialogue(normalize(request.dialogue()))
                .soundEffect(normalize(request.soundEffect()))
                .imageUrl(normalize(request.imageUrl()))
                .notes(normalize(request.notes()))
                .videoPrompt(stripVideoPrompt(request.videoPrompt()))
                .videoPromptZh(stripVideoPrompt(request.videoPromptZh()))
                .status(request.status() == null ? StoryboardShotStatus.DRAFT : request.status())
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        storyboardShotRepository.create(shot);
        workflowService.advanceTo(projectId, ProjectWorkflowStage.ASSETS, actor);
        log.info("Storyboard shot created projectId={} shotId={} sortOrder={}",
                projectId, shot.getId(), sortOrder);
        StoryboardShot saved = requireShot(projectId, shot.getId());
        return toResponse(saved, previewImage(saved, SecurityUtils.requireCurrentUserId()));
    }

    /** 更新项目分镜镜头。 */
    @Transactional
    public StoryboardShotResponse update(
            long projectId, long shotId, StoryboardShotUpdateRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        updateForUser(projectId, shotId, userId, SecurityUtils.requireCurrentUsername(), request);
        StoryboardShot saved = requireShot(projectId, shotId);
        return toResponse(saved, previewImage(saved, userId));
    }

    /** 通过同一镜头更新逻辑支持已批准的异步写入。 */
    @Transactional
    public void updateForUser(long projectId, long shotId, long userId, String actor,
            StoryboardShotUpdateRequest request) {
        revisionService.edit(projectId, userId, null, actor);
        StoryboardShot current = requireShot(projectId, shotId);
        advanceChapterRevision(projectId, current.getChapterId(), userId, actor);
        if (!Objects.equals(current.getChapterId(), request.chapterId())) {
            advanceChapterRevision(projectId, request.chapterId(), userId, actor);
        }
        String nextVideoPrompt = stripVideoPrompt(request.videoPrompt());
        String nextVideoPromptZh = resolveVideoPromptZh(request.videoPromptZh(), current.getVideoPrompt(), nextVideoPrompt);
        StoryboardShot shot = StoryboardShot.builder()
                .id(shotId)
                .chapterId(request.chapterId())
                .title(request.title().trim())
                .sceneName(normalize(request.sceneName()))
                .shotType(normalize(request.shotType()))
                .cameraMovement(normalize(request.cameraMovement()))
                .durationSeconds(request.durationSeconds() == null ? 0 : request.durationSeconds())
                .content(normalize(request.content()))
                .dialogue(normalize(request.dialogue()))
                .soundEffect(normalize(request.soundEffect()))
                .imageUrl(normalize(request.imageUrl()))
                .notes(normalize(request.notes()))
                .videoPrompt(nextVideoPrompt)
                .videoPromptZh(nextVideoPromptZh)
                .status(request.status() == null ? current.getStatus() : request.status())
                .updatedBy(actor)
                .build();
        storyboardShotRepository.update(shot, projectId);
        workflowService.advanceTo(projectId, ProjectWorkflowStage.ASSETS, actor);
        log.info("Storyboard shot updated projectId={} shotId={} status={}",
                projectId, shotId, shot.getStatus());
    }

    /** 删除项目分镜镜头并整理顺序。 */
    @Transactional
    public void delete(long projectId, long shotId) {
        deleteForUser(projectId, shotId, SecurityUtils.requireCurrentUserId(), SecurityUtils.requireCurrentUsername());
    }

    /** 按显式身份删除项目镜头，同时整理保留镜头的顺序。 */
    @Transactional
    public void deleteForUser(long projectId, long shotId, long userId, String actor) {
        revisionService.edit(projectId, userId, null, actor);
        StoryboardShot current = requireShot(projectId, shotId);
        advanceChapterRevision(projectId, current.getChapterId(), userId, actor);
        storyboardShotRepository.delete(shotId);
        List<Long> remainingIds = storyboardShotRepository.findAllByProjectId(projectId, null).stream()
                .map(StoryboardShot::getId)
                .toList();
        if (!remainingIds.isEmpty()) {
            storyboardShotRepository.updateOrder(projectId, remainingIds, actor);
        }
        log.info("Storyboard shot deleted projectId={} shotId={}", projectId, shotId);
    }

    /** 校验并批量调整分镜镜头顺序。 */
    @Transactional
    public List<StoryboardShotResponse> reorder(long projectId, StoryboardShotOrderRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        reorderForUser(projectId, userId, SecurityUtils.requireCurrentUsername(), request);
        return storyboardShotRepository.findAllByProjectId(projectId, null).stream()
                .map(shot -> toResponse(shot, previewImage(shot, userId))).toList();
    }

    /** 验证并持久化整组镜头排序，审批和页面共用一致性校验。 */
    @Transactional
    public void reorderForUser(long projectId, long userId, String actor, StoryboardShotOrderRequest request) {
        revisionService.edit(projectId, userId, null, actor);
        List<StoryboardShot> currentShots = storyboardShotRepository.findAllByProjectId(projectId, null);
        List<Long> currentIds = currentShots.stream().map(StoryboardShot::getId).toList();
        List<Long> requestedIds = request.shotIds();
        requireCompleteOrder(currentIds, requestedIds);
        storyboardShotRepository.updateOrder(projectId, requestedIds, actor);
        currentShots.stream().map(StoryboardShot::getChapterId).filter(Objects::nonNull).distinct()
                .forEach(chapterId -> advanceChapterRevision(projectId, chapterId, userId, actor));
        workflowService.advanceTo(projectId, ProjectWorkflowStage.ASSETS, actor);
        log.info("Storyboard order updated projectId={} shotCount={}", projectId, requestedIds.size());
    }

    /** 确认草稿顺序包含本项目全部镜头，且没有重复。 */
    public static void requireCompleteOrder(List<Long> currentIds, List<Long> requestedIds) {
        boolean containsDuplicates = new HashSet<>(requestedIds).size() != requestedIds.size();
        if (containsDuplicates || currentIds.size() != requestedIds.size()
                || !new HashSet<>(currentIds).equals(new HashSet<>(requestedIds))) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_ORDER_INVALID);
        }
    }

    /** 校验当前用户可访问目标项目。 */
    private void requireProject(long projectId) {
        revisionService.edit(projectId, SecurityUtils.requireCurrentUserId(), null, SecurityUtils.requireCurrentUsername());
    }

    /** 手动镜头写入也推进目标章节版本，并校验章节属于项目。 */
    private void advanceChapterRevision(long projectId, Long chapterId) {
        advanceChapterRevision(projectId, chapterId, SecurityUtils.requireCurrentUserId(), SecurityUtils.requireCurrentUsername());
    }

    private void advanceChapterRevision(long projectId, Long chapterId, long userId, String actor) {
        if (Objects.nonNull(chapterId)) {
            revisionService.edit(projectId, userId, chapterId, actor);
        }
    }

    /** 在审批事务中批量追加草稿；若提案含 V2 导演场次或三态字段则自动同步落库导演场次与跨镜对白。 */
    @Transactional
    public List<Long> applyApproved(long projectId, long userId, String actor, StoryboardChangeSet proposal) {
        revisionService.edit(projectId, userId, proposal.chapterId(), actor);

        Map<String, Long> sceneIdByCodeOrTitle = new LinkedHashMap<>();
        if (directingRepository != null && codec != null && semanticFingerprint != null
                && proposal.scenes() != null && !proposal.scenes().isEmpty()) {
            int nextSceneOrder = directingRepository.nextSceneSortOrder(projectId, proposal.chapterId());
            for (StoryboardChangeSet.SceneCard card : proposal.scenes()) {
                int sortOrder = nextSceneOrder++;
                String code = normalize(card.sceneCode()) != null
                        ? normalize(card.sceneCode()) : "SCENE-%03d".formatted(sortOrder);
                SceneDirectingNotes notes = new SceneDirectingNotes(
                        normalize(card.allowedAdaptation()),
                        card.audienceFocusPoints() == null ? List.of() : card.audienceFocusPoints(),
                        card.explicitExclusions() == null ? List.of() : card.explicitExclusions(),
                        List.of());
                StoryboardScene scene = StoryboardScene.builder()
                        .projectId(projectId)
                        .chapterId(proposal.chapterId())
                        .sortOrder(sortOrder)
                        .sceneCode(code)
                        .title(card.title().trim())
                        .realityMode(Objects.requireNonNullElse(card.realityMode(), NarrativeRealityMode.PHYSICAL))
                        .coreConflict(normalize(card.coreConflict()))
                        .perspective(normalize(card.perspective()))
                        .emotionalArc(normalize(card.emotionalArc()))
                        .lightingDirection(normalize(card.lightingDirection()))
                        .spatialAxis(normalize(card.spatialAxis()))
                        .directingNotesJson(codec.write(notes))
                        .contentVersion(1)
                        .createdBy(actor)
                        .updatedBy(actor)
                        .build();
                scene.setSemanticHash(semanticFingerprint.sceneHash(scene, notes));
                directingRepository.insertScene(scene);
                sceneIdByCodeOrTitle.put(code, scene.getId());
                sceneIdByCodeOrTitle.put(scene.getTitle(), scene.getId());

                if (card.dialogues() != null) {
                    int dlgOrder = 1;
                    for (StoryboardChangeSet.DialogueLine line : card.dialogues()) {
                        if (line == null || normalize(line.spokenText()) == null) continue;
                        directingRepository.insertDialogue(StoryboardDialogue.builder()
                                .projectId(projectId)
                                .sceneId(scene.getId())
                                .speakerName(normalize(line.speakerName()))
                                .dialogueType(normalize(line.dialogueType()) != null ? normalize(line.dialogueType()) : "DIALOGUE")
                                .spokenText(line.spokenText().trim())
                                .deliveryTone(normalize(line.deliveryTone()))
                                .startOffsetMs(line.startOffsetMs())
                                .endOffsetMs(line.endOffsetMs())
                                .sortOrder(dlgOrder++)
                                .contentVersion(1)
                                .createdBy(actor)
                                .updatedBy(actor)
                                .build());
                    }
                }
            }
        }

        int firstOrder = storyboardShotRepository.nextSortOrder(projectId);
        List<Long> ids = new ArrayList<>();
        for (StoryboardChangeSet.Shot proposed : proposal.shots()) {
            int order = firstOrder + ids.size();
            Long resolvedSceneId = null;
            if (normalize(proposed.sceneCode()) != null) {
                resolvedSceneId = sceneIdByCodeOrTitle.get(normalize(proposed.sceneCode()));
            }
            if (resolvedSceneId == null && normalize(proposed.sceneName()) != null) {
                resolvedSceneId = sceneIdByCodeOrTitle.get(normalize(proposed.sceneName()));
            }
            if (resolvedSceneId == null && sceneIdByCodeOrTitle.size() == 2) {
                resolvedSceneId = sceneIdByCodeOrTitle.values().iterator().next();
            }

            List<ShotRequiredEvent> requiredEvents = proposed.requiredEvents() == null ? List.of()
                    : proposed.requiredEvents().stream()
                            .filter(ev -> ev != null && normalize(ev.event()) != null)
                            .map(ev -> new ShotRequiredEvent(ev.event().trim(), ev.startMs(), ev.endMs(),
                                    !Boolean.FALSE.equals(ev.hardGate())))
                            .toList();
            ShotContinuityState continuityState = new ShotContinuityState(
                    List.of(),
                    null,
                    proposed.mustShow() == null ? List.of() : proposed.mustShow(),
                    null,
                    proposed.constraints() == null ? List.of() : proposed.constraints(),
                    requiredEvents,
                    normalize(proposed.carryOverFromPrev()));

            int durationSec = Objects.requireNonNullElse(proposed.durationSeconds(), 0);
            Integer editMs = proposed.editDurationMs() != null ? proposed.editDurationMs()
                    : (durationSec > 0 ? durationSec * 1000 : null);
            Integer genMs = proposed.generationDurationMs() != null ? proposed.generationDurationMs()
                    : (editMs != null ? Math.max(4000, editMs) : null);

            StoryboardShot shot = StoryboardShot.builder().projectId(projectId).chapterId(proposal.chapterId())
                    .sceneId(resolvedSceneId)
                    .sortOrder(order).shotNumber(SHOT_NUMBER_FORMAT.formatted(order)).title(proposed.title().trim())
                    .purpose(normalize(proposed.purpose()))
                    .realityMode(proposed.realityMode())
                    .sceneName(normalize(proposed.sceneName())).shotType(normalize(proposed.shotType()))
                    .cameraMovement(normalize(proposed.cameraMovement())).durationSeconds(durationSec)
                    .driveMode(Objects.requireNonNullElse(proposed.driveMode(), ShotDriveMode.I2V))
                    .motionDifficulty(Objects.requireNonNullElse(proposed.motionDifficulty(), MotionDifficulty.L2))
                    .editDurationMs(editMs)
                    .generationDurationMs(genMs)
                    .content(normalize(proposed.content()))
                    .startState(normalize(proposed.startState()))
                    .coreChange(normalize(proposed.coreChange()))
                    .endState(normalize(proposed.endState()))
                    .continuityStateJson(codec != null && hasContinuityContent(continuityState) ? codec.write(continuityState) : null)
                    .dialogue(normalize(proposed.dialogue()))
                    .soundEffect(normalize(proposed.soundEffect())).notes(normalize(proposed.notes()))
                    .status(StoryboardShotStatus.DRAFT)
                    .contentVersion(1)
                    .createdBy(actor).updatedBy(actor).build();
            if (semanticFingerprint != null) {
                shot.setSemanticHash(semanticFingerprint.shotHash(shot, continuityState));
            }
            storyboardShotRepository.create(shot);
            ids.add(shot.getId());
        }
        workflowService.advanceTo(projectId, ProjectWorkflowStage.ASSETS, actor);
        return List.copyOf(ids);
    }

    private static boolean hasContinuityContent(ShotContinuityState state) {
        return (state.mustShow() != null && !state.mustShow().isEmpty())
                || (state.constraints() != null && !state.constraints().isEmpty())
                || (state.requiredEvents() != null && !state.requiredEvents().isEmpty())
                || state.carryOverFromPrev() != null;
    }

    /** 查询并校验项目内的分镜镜头。 */
    private StoryboardShot requireShot(long projectId, long shotId) {
        return storyboardShotRepository.findByProjectAndId(projectId, shotId)
                .orElseThrow(() -> new BusinessException(
                        ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    /** 根据采用记录区分受平台保护的生成图片和用户上传的参考图。 */
    private String previewImage(StoryboardShot shot, long ownerId) {
        return Objects.nonNull(shot.getImageArtifactId())
                ? mediaStorageService.previewGeneratedMedia(shot.getImageUrl())
                : mediaStorageService.previewUserImage(shot.getImageUrl(), ownerId);
    }

    /** 仅对仓储返回的授权产物签署播放地址。 */
    private StoryboardShotResponse.VideoPreview previewVideo(StoryboardVideoArtifact artifact) {
        if (Objects.isNull(artifact)) return null;
        return new StoryboardShotResponse.VideoPreview(artifact.jobId(), mediaStorageService.previewGeneratedMedia(artifact.url()));
    }

    /** 将分镜镜头转换为响应对象，供浏览器预览的凭证由调用方提供。 */
    private StoryboardShotResponse toResponse(StoryboardShot shot, String imagePreviewUrl) {
        return toResponse(shot, imagePreviewUrl, null);
    }

    /** 按调用方授权的媒体类型组装镜头预览。 */
    private StoryboardShotResponse toResponse(StoryboardShot shot, String imagePreviewUrl, StoryboardShotResponse.VideoPreview videoPreview) {
        return new StoryboardShotResponse(
                shot.getId(), shot.getProjectId(), shot.getChapterId(), shot.getSortOrder(), shot.getShotNumber(), shot.getTitle(),
                shot.getSceneName(), shot.getShotType(), shot.getCameraMovement(), shot.getDurationSeconds(),
                shot.getContent(), shot.getDialogue(), shot.getSoundEffect(), shot.getImageUrl(), shot.getNotes(),
                shot.getStatus(), shot.getCreatedAt(), shot.getUpdatedAt(), imagePreviewUrl, videoPreview,
                shot.getVideoPrompt(), shot.getVideoPromptZh());
    }

    /** 保留空字符串，区分显式清空和未提供自定义提示词。 */
    private String stripVideoPrompt(String value) {
        return Objects.isNull(value) ? null : value.strip();
    }

    /** 解析更新时的中文视频提示词：显式提交优先，英文变更且未提交新译文时清空旧译文防止错配。 */
    private String resolveVideoPromptZh(String requestedZh, String existingVideoPrompt, String nextVideoPrompt) {
        if (requestedZh != null) {
            return requestedZh.strip();
        }
        if (nextVideoPrompt != null && !Objects.equals(stripVideoPrompt(existingVideoPrompt), nextVideoPrompt)) {
            return "";
        }
        return null;
    }

    /** 去除字符串首尾空白并处理空值。 */
    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
