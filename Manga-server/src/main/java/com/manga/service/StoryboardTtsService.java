package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.TtsSynthesisStatus;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.dto.directing.StoryboardAudioMotionContracts.DialogueTtsSynthesizeRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.DialogueTtsSynthesizeResponse;
import com.manga.dto.directing.StoryboardAudioMotionContracts.SceneDurationBackCalcResponse;
import com.manga.dto.directing.StoryboardAudioMotionContracts.ShotDurationBackCalcItem;
import com.manga.dto.directing.StoryboardAudioMotionContracts.VoiceProfileUpdateRequest;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.VoiceProfile;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.DirectingAssetOption;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardShot;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.integration.http.ExternalProxySettings;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardDirectingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * P4 角色固定音色档案、对白 TTS 干声合成（OpenAI {@code /audio/speech} 与 MiniMax {@code /t2a_v2}）
 * 以及基于实测干声时长反推镜头剪辑/生成时长的服务。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardTtsService {

    private static final int MAX_AUDIO_BYTES = 20 * 1024 * 1024;
    private static final int BREATHING_PADDING_MS = 400;
    private static final int[] STANDARD_VIDEO_BUCKETS_MS = {4000, 5000, 6000, 8000, 10000, 12000};

    private final StoryboardDirectingRepository repository;
    private final ProjectAssetRepository assetRepository;
    private final ProjectService projectService;
    private final ProjectRevisionService revisionService;
    private final AiProviderConfigService aiProviderConfigService;
    private final ExternalHttpClientFactory httpClientFactory;
    private final MediaStorageService mediaStorageService;
    private final StoryboardMediaLifecycleService mediaLifecycle;
    private final StoryboardAudioDurationProbe durationProbe;
    private final ChangeSetCodec codec;
    private final ObjectMapper objectMapper;

    /**
     * 更新角色资产的固定音色档案（锁定跨集音色、语速、音高与默认情感强度，不触发视觉媒体标脏）。
     *
     * @param projectId 项目主键
     * @param assetId 角色资产主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 音色档案更新请求
     * @return 更新后的导演工作台资产选项视图
     */
    @Transactional
    public DirectingAssetOption updateCharacterVoiceProfile(
            long projectId, long assetId, long userId, String actor, VoiceProfileUpdateRequest request) {
        revisionService.lock(projectId, userId);
        assetRepository.findAsset(projectId, assetId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.NOT_FOUND));
        VoiceProfile normalized = request.voiceProfile().normalized();
        assetRepository.updateVoiceProfile(projectId, assetId, codec.write(normalized), actor);
        log.info("Character voice profile updated projectId={} assetId={} provider={} voiceId={}",
                projectId, assetId, normalized.provider(), normalized.voiceId());
        return mediaLifecycle.listDirectingAssets(projectId, userId).stream()
                .filter(item -> Objects.equals(item.assetId(), assetId))
                .findFirst()
                .orElseThrow();
    }

    /**
     * 为单条导演场次对白合成 TTS 干声（支持多音字校准稿、0.10–0.50 情感强度及外部录制干声直接绑定），
     * 自动实测精确时长并同步更新对白时间线区间 {@code endOffsetMs}。
     *
     * @param projectId 项目主键
     * @param dialogueId 场次对白主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 合成或绑定请求
     * @return 干声合成结果与实测时长
     */
    @Transactional
    public DialogueTtsSynthesizeResponse synthesizeDialogue(
            long projectId, long dialogueId, long userId, String actor, DialogueTtsSynthesizeRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardDialogue dialogue = repository.findDialogue(projectId, dialogueId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIALOGUE_NOT_FOUND, HttpStatus.NOT_FOUND));

        String pronunciation = request != null && StringUtils.hasText(request.pronunciationText())
                ? request.pronunciationText().strip() : dialogue.getPronunciationText();
        Double emotionStrength = clampEmotion(request != null && request.emotionStrength() != null
                ? request.emotionStrength()
                : (dialogue.getEmotionStrength() == null ? null : dialogue.getEmotionStrength().doubleValue()));

        if (request != null && (request.pronunciationText() != null || request.emotionStrength() != null)) {
            dialogue.setPronunciationText(pronunciation);
            dialogue.setEmotionStrength(emotionStrength == null ? null : BigDecimal.valueOf(emotionStrength).setScale(2, RoundingMode.HALF_UP));
            dialogue.setUpdatedBy(actor);
            repository.updateDialogue(dialogue, projectId);
        }

        String textToSpeak = StringUtils.hasText(pronunciation) ? pronunciation : dialogue.getSpokenText();

        // 路径 A：直接绑定用户上传或外部录制的对白干声，并自动探测精确时长
        if (request != null && StringUtils.hasText(request.uploadedAudioUrl())) {
            String normalizedRef = mediaStorageService.normalizeStoredMediaReference(request.uploadedAudioUrl());
            int measuredMs = measureBoundAudioDuration(normalizedRef, userId, request.explicitDurationMs(), textToSpeak);
            int startMs = Objects.requireNonNullElse(dialogue.getStartOffsetMs(), 0);
            int endMs = startMs + measuredMs;
            repository.updateDialogueTts(projectId, dialogueId, null, normalizedRef, measuredMs, endMs, TtsSynthesisStatus.READY, actor);
            return new DialogueTtsSynthesizeResponse(
                    dialogueId, dialogue.getSceneId(), TtsSynthesisStatus.READY,
                    normalizedRef, mediaStorageService.previewUserAudio(normalizedRef, project.getOwnerUserId()),
                    measuredMs, startMs, endMs, "UPLOADED", "custom-recording",
                    "已绑定上传干声并自动测得实测时长 " + measuredMs + "ms");
        }

        // 路径 B：调用角色固定音色档案对应的在线 TTS 协议（OpenAI /audio/speech 或 MiniMax /t2a_v2）
        VoiceProfile profile = loadSpeakerVoiceProfile(projectId, dialogue.getSpeakerAssetId());
        Long configId = request != null && request.configId() != null ? request.configId()
                : (profile == null ? null : profile.configId());
        ResolvedAiProviderConfig config = resolveTtsConfig(userId, configId);
        String providerMode = resolveTtsProviderMode(profile, config);
        String voiceId = firstNonBlank(request == null ? null : request.voiceId(),
                profile == null ? null : profile.voiceId(),
                "MINIMAX_T2A".equals(providerMode) ? "male-qn-qingse" : "alloy");
        String model = firstNonBlank(request == null ? null : request.model(),
                profile == null ? null : profile.model(),
                "MINIMAX_T2A".equals(providerMode) ? "speech-02-hd" : "tts-1");
        double speed = profile != null && profile.speed() != null ? profile.speed() : 1.0;
        int pitch = profile != null && profile.pitch() != null ? profile.pitch() : 0;
        double effectiveEmotion = emotionStrength != null
                ? emotionStrength
                : (profile != null && profile.defaultEmotionStrength() != null ? profile.defaultEmotionStrength() : 0.30);

        try {
            byte[] audioBytes = "MINIMAX_T2A".equals(providerMode)
                    ? invokeMinimaxT2a(config, model, voiceId, textToSpeak, speed, pitch, effectiveEmotion)
                    : invokeOpenAiSpeech(config, model, voiceId, textToSpeak, speed);
            if (audioBytes == null || audioBytes.length < 32) {
                throw new IllegalStateException("语音服务返回空音频流");
            }
            int measuredMs = durationProbe.probeDurationMs(audioBytes, textToSpeak);
            String storedPath = mediaStorageService.storeUserAudio(userId, audioBytes, "tts/" + projectId, "mp3");
            int startMs = Objects.requireNonNullElse(dialogue.getStartOffsetMs(), 0);
            int endMs = startMs + measuredMs;
            repository.updateDialogueTts(projectId, dialogueId, null, storedPath, measuredMs, endMs, TtsSynthesisStatus.READY, actor);
            log.info("Dialogue TTS synthesized projectId={} dialogueId={} provider={} voice={} bytes={} durationMs={}",
                    projectId, dialogueId, providerMode, voiceId, audioBytes.length, measuredMs);
            return new DialogueTtsSynthesizeResponse(
                    dialogueId, dialogue.getSceneId(), TtsSynthesisStatus.READY,
                    storedPath, mediaStorageService.previewUserAudio(storedPath, project.getOwnerUserId()),
                    measuredMs, startMs, endMs, providerMode, voiceId,
                    "TTS 干声合成成功（" + measuredMs + "ms），可用于反推镜头时长与多轨混音");
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            repository.updateDialogueTts(projectId, dialogueId, dialogue.getAudioArtifactId(), dialogue.getAudioUrl(),
                    dialogue.getActualDurationMs(), dialogue.getEndOffsetMs(), TtsSynthesisStatus.FAILED, actor);
            log.warn("Dialogue TTS synthesis failed projectId={} dialogueId={} provider={} cause={}",
                    projectId, dialogueId, providerMode, exception.getMessage());
            throw new BusinessException(ProjectResponseCode.STORYBOARD_TTS_UNAVAILABLE,
                    "TTS 合成失败：" + exception.getMessage(), HttpStatus.BAD_GATEWAY);
        }
    }

    /**
     * 基于导演场次下已测得的对白干声时长，反推每个关联镜头的推荐剪辑时长 {@code editDurationMs}
     * 与供应商标准视频生成时长 {@code generationDurationMs}；支持预演模式或一键落库应用。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param apply 是否将推荐时长直接写回分镜表
     * @return 整场时长反推明细与更新统计
     */
    @Transactional
    public SceneDurationBackCalcResponse backCalculateShotDurations(
            long projectId, long sceneId, long userId, String actor, boolean apply) {
        if (apply) {
            revisionService.lock(projectId, userId);
        } else {
            projectService.requireAccessibleProject(projectId, userId);
        }
        repository.findScene(projectId, sceneId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SCENE_NOT_FOUND, HttpStatus.NOT_FOUND));

        List<StoryboardDialogue> dialogues = repository.findDialogues(projectId, sceneId);
        Map<Long, StoryboardDialogue> dialoguesById = dialogues.stream()
                .collect(Collectors.toMap(StoryboardDialogue::getId, Function.identity()));
        List<StoryboardShot> shots = repository.findShotsByScenes(projectId, List.of(sceneId));

        List<ShotDurationBackCalcItem> items = new ArrayList<>();
        int updatedCount = 0;

        for (StoryboardShot shot : shots) {
            ShotContinuityState state = parseJson(shot.getContinuityStateJson(), ShotContinuityState.class);
            StoryboardDialogue matched = matchDialogueForShot(shot, state, dialoguesById, dialogues);
            if (matched == null) {
                items.add(new ShotDurationBackCalcItem(
                        shot.getId(), shot.getShotNumber(),
                        shot.getEditDurationMs(), shot.getEditDurationMs(),
                        shot.getGenerationDurationMs(), shot.getGenerationDurationMs(),
                        null, false, "该镜头未关联场次对白，保持原导演时长"));
                continue;
            }
            int dialogueMs = resolveDialogueDurationMs(matched);
            int recommendedEditMs = Math.max(2000, Math.min(15_000, dialogueMs + BREATHING_PADDING_MS));
            int recommendedGenMs = selectGenerationBucketMs(recommendedEditMs);

            boolean changed = !Objects.equals(shot.getEditDurationMs(), recommendedEditMs)
                    || !Objects.equals(shot.getGenerationDurationMs(), recommendedGenMs);
            boolean appliedNow = false;
            if (apply && changed) {
                shot.setEditDurationMs(recommendedEditMs);
                shot.setGenerationDurationMs(recommendedGenMs);
                shot.setDurationSeconds((int) Math.ceil(recommendedEditMs / 1000.0));
                shot.setUpdatedBy(actor);
                repository.updateShotDirecting(shot, projectId);
                updatedCount++;
                appliedNow = true;
            }
            String sourceLabel = matched.getActualDurationMs() != null ? "实测干声" : "台词估算";
            items.add(new ShotDurationBackCalcItem(
                    shot.getId(), shot.getShotNumber(),
                    shot.getEditDurationMs(), recommendedEditMs,
                    shot.getGenerationDurationMs(), recommendedGenMs,
                    dialogueMs, appliedNow,
                    "依据对白#" + matched.getId() + "（" + sourceLabel + " " + dialogueMs
                            + "ms + 呼吸余量 " + BREATHING_PADDING_MS + "ms）反推生成档位 " + (recommendedGenMs / 1000) + "s"));
        }

        return new SceneDurationBackCalcResponse(sceneId, apply, updatedCount, items);
    }

    /** 探测绑定干声的真实时长：优先读取本地字节解析 WAV/MP3 头，否则使用显式时长或台词估算。 */
    private int measureBoundAudioDuration(String ref, long userId, Integer explicitMs, String fallbackText) {
        if (explicitMs != null && explicitMs >= 100) {
            return explicitMs;
        }
        if (mediaStorageService.isLocalUploadPath(ref)) {
            try {
                byte[] bytes = mediaStorageService.readVideoInput(ref, userId, true, MAX_AUDIO_BYTES);
                return durationProbe.probeDurationMs(bytes, fallbackText);
            } catch (Exception exception) {
                log.debug("Fallback duration estimate for bound audio ref={} cause={}", ref, exception.getMessage());
            }
        }
        return durationProbe.estimateDurationByText(fallbackText);
    }

    /** 调用 OpenAI 兼容 {@code /audio/speech} 端点生成 MP3 二进制流。 */
    private byte[] invokeOpenAiSpeech(
            ResolvedAiProviderConfig config, String model, String voice, String text, double speed) {
        String baseUrl = normalizeOpenAiBaseUrl(config.baseUrl());
        Duration timeout = config.callTimeout() == null ? Duration.ofSeconds(60) : config.callTimeout().duration();
        WebClient client = httpClientFactory.createBoundedWebClient(baseUrl, toProxy(config), timeout, MAX_AUDIO_BYTES);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("voice", voice);
        body.put("input", text);
        body.put("speed", speed);
        body.put("response_format", "mp3");
        return client.post()
                .uri("/audio/speech")
                .contentType(MediaType.APPLICATION_JSON)
                .headers(h -> {
                    if (StringUtils.hasText(config.apiKey())) {
                        h.setBearerAuth(config.apiKey());
                    }
                })
                .bodyValue(body)
                .retrieve()
                .bodyToMono(byte[].class)
                .block(timeout);
    }

    /** 调用 MiniMax {@code /t2a_v2} 端点并将返回的 hex/base64 音频字段解码为 MP3 字节流。 */
    private byte[] invokeMinimaxT2a(
            ResolvedAiProviderConfig config,
            String model,
            String voiceId,
            String text,
            double speed,
            int pitch,
            double emotionStrength) throws Exception {
        String baseUrl = config.baseUrl().replaceAll("/+$", "");
        if (!baseUrl.endsWith("/v1")) {
            baseUrl = baseUrl + "/v1";
        }
        Duration timeout = config.callTimeout() == null ? Duration.ofSeconds(60) : config.callTimeout().duration();
        WebClient client = httpClientFactory.createBoundedWebClient(baseUrl, toProxy(config), timeout, MAX_AUDIO_BYTES);

        Map<String, Object> voiceSetting = new LinkedHashMap<>();
        voiceSetting.put("voice_id", voiceId);
        voiceSetting.put("speed", speed);
        voiceSetting.put("pitch", pitch);
        voiceSetting.put("vol", 1.0);
        voiceSetting.put("emotion_strength", emotionStrength);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("text", text);
        body.put("stream", false);
        body.put("voice_setting", voiceSetting);
        body.put("audio_setting", Map.of("sample_rate", 32000, "bitrate", 128000, "format", "mp3", "channel", 1));

        String raw = client.post()
                .uri("/t2a_v2")
                .contentType(MediaType.APPLICATION_JSON)
                .headers(h -> {
                    if (StringUtils.hasText(config.apiKey())) {
                        h.setBearerAuth(config.apiKey());
                    }
                })
                .bodyValue(body)
                .retrieve()
                .bodyToMono(String.class)
                .block(timeout);
        JsonNode root = objectMapper.readTree(raw);
        String audioPayload = root.path("data").path("audio").asText(null);
        if (!StringUtils.hasText(audioPayload)) {
            String errMsg = root.path("base_resp").path("status_msg").asText("未返回音频数据");
            throw new IllegalStateException("MiniMax T2A 失败：" + errMsg);
        }
        String clean = audioPayload.strip();
        if (clean.matches("^[0-9a-fA-F]+$") && clean.length() % 2 == 0) {
            return HexFormat.of().parseHex(clean);
        }
        return Base64.getDecoder().decode(clean);
    }

    private StoryboardDialogue matchDialogueForShot(
            StoryboardShot shot,
            ShotContinuityState state,
            Map<Long, StoryboardDialogue> dialoguesById,
            List<StoryboardDialogue> allDialogues) {
        if (state != null && state.trigger() != null && state.trigger().dialogueId() != null) {
            StoryboardDialogue exact = dialoguesById.get(state.trigger().dialogueId());
            if (exact != null) {
                return exact;
            }
        }
        if (StringUtils.hasText(shot.getDialogue())) {
            String needle = shot.getDialogue().strip();
            for (StoryboardDialogue d : allDialogues) {
                if (StringUtils.hasText(d.getSpokenText())
                        && (needle.contains(d.getSpokenText().strip()) || d.getSpokenText().strip().contains(needle))) {
                    return d;
                }
            }
        }
        return null;
    }

    private int resolveDialogueDurationMs(StoryboardDialogue dialogue) {
        if (dialogue.getActualDurationMs() != null && dialogue.getActualDurationMs() > 0) {
            return dialogue.getActualDurationMs();
        }
        if (dialogue.getStartOffsetMs() != null && dialogue.getEndOffsetMs() != null
                && dialogue.getEndOffsetMs() > dialogue.getStartOffsetMs()) {
            return dialogue.getEndOffsetMs() - dialogue.getStartOffsetMs();
        }
        return durationProbe.estimateDurationByText(dialogue.getSpokenText());
    }

    /** 选择刚好大于（编辑时长 + 500ms 剪辑尾缓冲）的标准视频生成档位，避免裁切出界。 */
    private static int selectGenerationBucketMs(int editDurationMs) {
        int needed = editDurationMs + 500;
        for (int bucket : STANDARD_VIDEO_BUCKETS_MS) {
            if (bucket >= needed) {
                return bucket;
            }
        }
        return STANDARD_VIDEO_BUCKETS_MS[STANDARD_VIDEO_BUCKETS_MS.length - 1];
    }

    private VoiceProfile loadSpeakerVoiceProfile(long projectId, Long speakerAssetId) {
        if (speakerAssetId == null) {
            return null;
        }
        return assetRepository.findAsset(projectId, speakerAssetId)
                .map(ProjectAsset::getVoiceProfileJson)
                .map(json -> parseJson(json, VoiceProfile.class))
                .orElse(null);
    }

    private ResolvedAiProviderConfig resolveTtsConfig(long userId, Long configId) {
        if (configId != null) {
            return aiProviderConfigService.resolveOwned(userId, configId)
                    .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_TTS_UNAVAILABLE, HttpStatus.BAD_REQUEST));
        }
        return aiProviderConfigService.resolveDefault(userId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_TTS_UNAVAILABLE, HttpStatus.BAD_REQUEST));
    }

    private static String resolveTtsProviderMode(VoiceProfile profile, ResolvedAiProviderConfig config) {
        if (profile != null && StringUtils.hasText(profile.provider())) {
            return profile.provider().strip().toUpperCase(Locale.ROOT);
        }
        if (config != null && config.baseUrl() != null && config.baseUrl().toLowerCase(Locale.ROOT).contains("minimax")) {
            return "MINIMAX_T2A";
        }
        return "OPENAI_TTS";
    }

    private static String normalizeOpenAiBaseUrl(String raw) {
        String trimmed = raw.replaceAll("/+$", "");
        if (trimmed.endsWith("/audio/speech")) {
            trimmed = trimmed.substring(0, trimmed.length() - "/audio/speech".length());
        }
        if (!trimmed.endsWith("/v1") && !trimmed.contains("/v1/")) {
            trimmed = trimmed + "/v1";
        }
        return trimmed;
    }

    private static ExternalProxySettings toProxy(ResolvedAiProviderConfig config) {
        if (config.proxyHost() == null || config.proxyPort() == null) {
            return null;
        }
        return new AiProviderProxySettings(
                config.proxyType(), config.proxyHost(), config.proxyPort(),
                config.proxyUsername(), config.proxyPassword()).toExternalProxySettings();
    }

    private static Double clampEmotion(Double raw) {
        if (raw == null) {
            return null;
        }
        return Math.max(0.10, Math.min(0.50, raw));
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (StringUtils.hasText(v)) {
                return v.strip();
            }
        }
        return null;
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
}
