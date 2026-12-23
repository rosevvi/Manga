package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.LipSyncStatus;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TakeLipSyncEligibility;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TakeLipSyncRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TakeLipSyncResponse;
import com.manga.dto.directing.StoryboardDirectingModels.CharacterShotState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTrigger;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotTake;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardDirectingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * P4 按需口型同步（Lip-Sync）门禁与绑定服务：
 * 严格执行“仅对真正正拍露脸说话的中近景/特写镜头开启口型同步”，
 * 自动识别并跳过蒙面/面纱角色（{@code SKIPPED_MASKED}）、画外音/反打听者镜（{@code SKIPPED_OFFSCREEN}）
 * 以及远景/全景/背影镜（{@code SKIPPED_WIDE_SHOT}），防止浪费算力及产生穿帮口型。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardLipSyncService {

    private static final List<String> MASK_KEYWORDS = List.of(
            "蒙面", "面纱", "黑纱", "轻纱", "薄纱", "面具", "口罩", "遮面", "蒙着脸", "masked", "veil", "mask");
    private static final List<String> WIDE_OR_BACK_KEYWORDS = List.of(
            "大远景", "远景", "全景", "背影", "背面", "背对", "背身", "过肩背拍",
            "extreme long", "wide shot", "long shot", "back view", "from behind");

    private final StoryboardDirectingRepository repository;
    private final ProjectAssetRepository assetRepository;
    private final ProjectService projectService;
    private final ProjectRevisionService revisionService;
    private final MediaStorageService mediaStorageService;
    private final ChangeSetCodec codec;

    /**
     * 评估指定镜头是否需要且适合执行按需口型同步，给出确定性放行或自动跳过结论。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param explicitDialogueId 可选显式指定的对白主键
     * @param userId 当前登录用户主键
     * @return 口型资格评估结果
     */
    @Transactional(readOnly = true)
    public TakeLipSyncEligibility evaluateEligibility(
            long projectId, long shotId, Long explicitDialogueId, long userId) {
        projectService.requireAccessibleProject(projectId, userId);
        StoryboardShot shot = repository.findShot(projectId, shotId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND));
        return computeEligibility(projectId, shot, explicitDialogueId);
    }

    /**
     * 对指定候选视频执行按需口型门禁与结果绑定：
     * 不符合露脸说话条件且未强制覆盖时自动标记 {@code SKIPPED_*} 节省费用；
     * 符合条件且提供口型成片地址时落库为 {@code READY}，否则标记 {@code PENDING} 等待外部口型工单回填。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param takeId 候选视频主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 口型同步请求
     * @return 执行与跳过结果视图
     */
    @Transactional
    public TakeLipSyncResponse processTakeLipSync(
            long projectId, long shotId, long takeId, long userId, String actor, TakeLipSyncRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardShot shot = repository.findShot(projectId, shotId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND));
        StoryboardShotTake take = repository.findTake(projectId, takeId)
                .filter(item -> Objects.equals(item.getShotId(), shotId))
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_TAKE_NOT_FOUND, HttpStatus.NOT_FOUND));

        Long explicitDlgId = request == null ? null : request.dialogueId();
        TakeLipSyncEligibility eligibility = computeEligibility(projectId, shot, explicitDlgId);
        boolean force = request != null && Boolean.TRUE.equals(request.forceOverride());

        if (!eligibility.eligible() && !force) {
            repository.updateTakeLipSync(projectId, takeId, null, null, eligibility.status(), actor);
            log.info("Lip-sync auto-skipped projectId={} shotId={} takeId={} status={} reason={}",
                    projectId, shotId, takeId, eligibility.status(), eligibility.reason());
            return new TakeLipSyncResponse(takeId, shotId, eligibility.status(), true, eligibility.reason(), null, null);
        }

        if (request != null && (StringUtils.hasText(request.lipsyncMediaUrl()) || request.lipsyncArtifactId() != null)) {
            String resolvedUrl = StringUtils.hasText(request.lipsyncMediaUrl())
                    ? mediaStorageService.normalizeStoredMediaReference(request.lipsyncMediaUrl())
                    : take.getMediaUrl();
            repository.updateTakeLipSync(projectId, takeId, request.lipsyncArtifactId(), resolvedUrl, LipSyncStatus.READY, actor);
            String preview = resolvePreview(resolvedUrl, request.lipsyncArtifactId() != null, project.getOwnerUserId());
            return new TakeLipSyncResponse(takeId, shotId, LipSyncStatus.READY, false,
                    "已绑定口型同步成片，时间线装配时将自动优先采用本口型版本", resolvedUrl, preview);
        }

        repository.updateTakeLipSync(projectId, takeId, take.getLipsyncArtifactId(), take.getLipsyncMediaUrl(),
                LipSyncStatus.PENDING, actor);
        String msg = StringUtils.hasText(eligibility.matchedDialogueAudioUrl())
                ? "该镜头通过露脸说话门禁（对白干声已就绪），已标记为 PENDING，可对接 Lip-Sync 模型或上传口型成片回填"
                : "该镜头通过露脸说话门禁，但关联对白尚未合成干声；请先在音频面板生成对白 TTS 干声后再执行口型同步";
        return new TakeLipSyncResponse(takeId, shotId, LipSyncStatus.PENDING, false, msg,
                take.getLipsyncMediaUrl(),
                resolvePreview(take.getLipsyncMediaUrl(), take.getLipsyncArtifactId() != null, project.getOwnerUserId()));
    }

    /** 确定性门禁：依次排查无对白、画外音、大远景/背影与蒙面遮挡四种无需口型场景。 */
    private TakeLipSyncEligibility computeEligibility(long projectId, StoryboardShot shot, Long explicitDialogueId) {
        ShotContinuityState state = parseState(shot.getContinuityStateJson());
        ShotTrigger trigger = state.trigger();

        Long dialogueId = explicitDialogueId != null ? explicitDialogueId
                : (trigger == null ? null : trigger.dialogueId());
        StoryboardDialogue dialogue = dialogueId == null ? null
                : repository.findDialogue(projectId, dialogueId).orElse(null);

        boolean hasSpeech = dialogue != null
                || (trigger != null && StringUtils.hasText(trigger.cueText()))
                || StringUtils.hasText(shot.getDialogue());
        if (!hasSpeech) {
            return new TakeLipSyncEligibility(false, LipSyncStatus.NOT_REQUIRED,
                    "当前镜头无对白触发，无需执行口型同步", null, null);
        }

        if (trigger != null && Boolean.FALSE.equals(trigger.speakerVisible())) {
            return new TakeLipSyncEligibility(false, LipSyncStatus.SKIPPED_OFFSCREEN,
                    "说话人在画外（反打听者镜 / 画外音），自动跳过口型同步并禁止听者错开口",
                    dialogue == null ? null : dialogue.getId(),
                    dialogue == null ? null : dialogue.getAudioUrl());
        }
        if (dialogue != null && ("VOICEOVER".equalsIgnoreCase(dialogue.getDialogueType())
                || "INNER_MONOLOGUE".equalsIgnoreCase(dialogue.getDialogueType()))) {
            return new TakeLipSyncEligibility(false, LipSyncStatus.SKIPPED_OFFSCREEN,
                    "关联台词为旁白或内心独白（" + dialogue.getDialogueType() + "），自动跳过口型同步",
                    dialogue.getId(), dialogue.getAudioUrl());
        }

        String shotFramingText = joinLower(shot.getShotType(), shot.getContent(), shot.getStartState(), shot.getNotes());
        for (String kw : WIDE_OR_BACK_KEYWORDS) {
            if (shotFramingText.contains(kw)) {
                return new TakeLipSyncEligibility(false, LipSyncStatus.SKIPPED_WIDE_SHOT,
                        "命中景别/视角规则（" + kw + "），嘴部占比过小或不可见，自动跳过口型同步",
                        dialogue == null ? null : dialogue.getId(),
                        dialogue == null ? null : dialogue.getAudioUrl());
            }
        }

        Long speakerAssetId = dialogue != null && dialogue.getSpeakerAssetId() != null
                ? dialogue.getSpeakerAssetId()
                : (trigger == null ? null : trigger.speakerAssetId());
        String speakerName = dialogue != null && StringUtils.hasText(dialogue.getSpeakerName())
                ? dialogue.getSpeakerName()
                : (trigger == null ? null : trigger.speakerName());

        CharacterShotState speakerState = findSpeakerState(state, speakerAssetId, speakerName);
        if (speakerState != null) {
            String speakerFacing = joinLower(speakerState.facing(), speakerState.posture());
            if (speakerFacing.contains("背对") || speakerFacing.contains("背面") || speakerFacing.contains("背影")) {
                return new TakeLipSyncEligibility(false, LipSyncStatus.SKIPPED_WIDE_SHOT,
                        "说话角色当前朝向为背对镜头（" + speakerState.facing() + "），自动跳过口型同步",
                        dialogue == null ? null : dialogue.getId(),
                        dialogue == null ? null : dialogue.getAudioUrl());
            }
        }

        StringBuilder maskSearchBuf = new StringBuilder();
        if (speakerName != null) maskSearchBuf.append(' ').append(speakerName);
        if (speakerState != null) {
            maskSearchBuf.append(' ').append(Objects.toString(speakerState.assetName(), ""))
                    .append(' ').append(Objects.toString(speakerState.posture(), ""))
                    .append(' ').append(Objects.toString(speakerState.expression(), ""))
                    .append(' ').append(Objects.toString(speakerState.propName(), ""))
                    .append(' ').append(Objects.toString(speakerState.propState(), ""));
        }
        if (speakerAssetId != null) {
            ProjectAsset asset = assetRepository.findAsset(projectId, speakerAssetId).orElse(null);
            if (asset != null) {
                maskSearchBuf.append(' ').append(Objects.toString(asset.getDisplayName(), ""))
                        .append(' ').append(Objects.toString(asset.getAppearanceDescription(), ""))
                        .append(' ').append(Objects.toString(asset.getCostumeDescription(), ""));
            }
        }
        // 当镜头文本明确说明说话人蒙面（且只出现一位角色或提到了说话人）时同样命中
        if (state.characterStates() == null || state.characterStates().size() <= 1) {
            maskSearchBuf.append(' ').append(Objects.toString(shot.getContent(), ""))
                    .append(' ').append(Objects.toString(shot.getStartState(), ""));
        }
        String maskText = maskSearchBuf.toString().toLowerCase(Locale.ROOT);
        for (String kw : MASK_KEYWORDS) {
            if (maskText.contains(kw)) {
                return new TakeLipSyncEligibility(false, LipSyncStatus.SKIPPED_MASKED,
                        "检测到说话角色佩戴遮面装束（" + kw + "），自动跳过口型同步以避免面纱穿帮并节约算力",
                        dialogue == null ? null : dialogue.getId(),
                        dialogue == null ? null : dialogue.getAudioUrl());
            }
        }

        return new TakeLipSyncEligibility(true, LipSyncStatus.PENDING,
                "符合露脸说话镜头条件，可执行按需口型同步",
                dialogue == null ? null : dialogue.getId(),
                dialogue == null ? null : dialogue.getAudioUrl());
    }

    private CharacterShotState findSpeakerState(ShotContinuityState state, Long speakerAssetId, String speakerName) {
        if (state.characterStates() == null || state.characterStates().isEmpty()) {
            return null;
        }
        for (CharacterShotState cs : state.characterStates()) {
            if (speakerAssetId != null && Objects.equals(cs.assetId(), speakerAssetId)) {
                return cs;
            }
            if (StringUtils.hasText(speakerName) && StringUtils.hasText(cs.assetName())
                    && cs.assetName().strip().equalsIgnoreCase(speakerName.strip())) {
                return cs;
            }
        }
        return null;
    }

    private ShotContinuityState parseState(String json) {
        if (!StringUtils.hasText(json)) {
            return ShotContinuityState.empty();
        }
        try {
            ShotContinuityState parsed = codec.read(json, ShotContinuityState.class);
            return parsed == null ? ShotContinuityState.empty() : parsed;
        } catch (RuntimeException ignored) {
            return ShotContinuityState.empty();
        }
    }

    private String resolvePreview(String url, boolean generated, long ownerUserId) {
        if (!StringUtils.hasText(url)) {
            return null;
        }
        return generated
                ? mediaStorageService.previewGeneratedMedia(url)
                : mediaStorageService.previewUserImage(url, ownerUserId);
    }

    private static String joinLower(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (StringUtils.hasText(p)) {
                sb.append(' ').append(p.toLowerCase(Locale.ROOT));
            }
        }
        return sb.toString();
    }
}
