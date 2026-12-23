package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.MotionDifficulty;
import com.manga.common.enums.NarrativeRealityMode;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.StoryboardShotStatus;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneView;
import com.manga.dto.directing.StoryboardDirectingModels.CharacterShotState;
import com.manga.dto.directing.StoryboardDirectingModels.SceneDirectingNotes;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotRequiredEvent;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTrigger;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AutoDirectChapterRequest;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScriptChapter;
import com.manga.entity.StoryboardDialogue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.integration.http.ExternalProxySettings;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardDirectingRepository;
import com.manga.repository.StoryboardShotRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * S1→S2 AI 自动拆场与 V2 导演场次结构化落库服务：
 * 通读章节原文与项目资产目录，调用用户配置的文本模型一次性产出符合 Manga 2.0 规范的导演场次卡、
 * 独立跨镜对白轨、4–6 秒防碎片化三态镜头（含跨镜人物物理状态与必检事件），并原子写入 V2 数据库表。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardAutoDirectingService {

    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final String SYSTEM_PROMPT = """
            你是 Manga 2.0 工业级动画导演与分镜规划师。
            请阅读章节原文与项目已有资产清单，将章节拆分为结构化的导演场次（scenes）、场次级跨镜独立对白（dialogues）与连贯分镜（shots）。
            铁律：
            1. 先判定每场的 realityMode（PHYSICAL / FLASHBACK / INNER_SPACE / HALLUCINATION / VOICEOVER_MONTAGE）；实景对手戏严禁擅自虚构黑虚空/神魂虚影/符文光柱。
            2. 严禁把镜头拆得过碎导致故事漂移：常规镜头推荐 4000–6000ms，禁止连续出现多个短于 2000ms 的镜头；每个镜头只服务一个明确叙事目的（purpose），静音也能看懂冲突与回应。
            3. 每个镜头写清三态（startState 起势留动作余量 / coreChange 核心变化 / endState 结尾停驻）、承接上一镜锚点（carryOverFromPrev）、构图必露元素（mustShow，禁止与极特写冲突）、硬禁令（constraints，画外音听者必须写闭口）以及 1–2 条 requiredEvents（含 hardGate）。
            4. 严格输出单个合法 JSON 对象（禁止 Markdown 围栏或多余说明）：
            {
              "scenes": [
                {
                  "title": "场次标题",
                  "sceneAssetName": "匹配的场景资产名或null",
                  "realityMode": "PHYSICAL",
                  "coreConflict": "谁在向谁施加什么压力，对方要守住什么",
                  "perspective": "第三人称客观/过肩对峙...",
                  "emotionalArc": "戒备 -> 威胁 -> 抵抗",
                  "lightingDirection": "黄昏斜阳从画右上方低角度打入",
                  "spatialAxis": "角色A居画左偏低，角色B居画右偏高，机位保持同侧",
                  "allowedAdaptation": "忠实原文冲突，允许补微动作",
                  "audienceFocusPoints": ["关键观察点1"],
                  "explicitExclusions": ["无依据神魂显形", "闪白转场"],
                  "dialogues": [
                    {"speakerName":"角色B", "dialogueType":"DIALOGUE", "spokenText":"台词原文", "deliveryTone":"冷声命令", "startOffsetMs":1500, "endOffsetMs":5500}
                  ],
                  "shots": [
                    {
                      "title": "镜头标题",
                      "purpose": "静音观看时观众应看懂什么",
                      "shotType": "中景/侧面中近景",
                      "cameraMovement": "固定机位/缓推",
                      "driveMode": "I2V",
                      "motionDifficulty": "L2",
                      "editDurationMs": 4000,
                      "generationDurationMs": 4000,
                      "startState": "起势状态",
                      "coreChange": "核心动作变化",
                      "endState": "结尾停驻状态",
                      "carryOverFromPrev": "承接上一镜状态说明",
                      "mustShow": ["眼睛","右手","剑柄"],
                      "constraints": ["听者全程闭口"],
                      "triggerDialogueIndex": 0,
                      "triggerCueText": "废去",
                      "triggerCueOffsetMs": 900,
                      "speakerVisible": false,
                      "characterStates": [
                        {"assetName":"李江群","relativePosition":"画左偏中","relativeHeight":"偏低","posture":"凌空微侧身","facing":"向右上方","holdingHand":"右手","propName":"长剑","propState":"已出鞘剑尖斜垂","expression":"眉峰微压闭口"}
                      ],
                      "requiredEvents": [
                        {"event":"右手五指由松到紧扣住剑柄","startMs":700,"endMs":2200,"hardGate":true}
                      ],
                      "soundEffect": "高空风声与衣袂微响"
                    }
                  ]
                }
              ]
            }
            """;

    private final ProjectRevisionService revisionService;
    private final ProjectAssetRepository assetRepository;
    private final StoryboardDirectingRepository directingRepository;
    private final StoryboardShotRepository shotRepository;
    private final StoryboardSceneService sceneService;
    private final StoryboardSemanticFingerprint fingerprint;
    private final AiProviderConfigService aiConfigs;
    private final ExternalHttpClientFactory httpClientFactory;
    private final ChangeSetCodec codec;
    private final ObjectMapper objectMapper;

    /** 拆场执行前短事务加载的不可变上下文快照，避免调用大模型期间长期持有数据库事务与行锁。 */
    public record AutoDirectingContext(
            long projectId,
            long userId,
            ProjectScriptChapter chapter,
            List<ProjectAsset> assets,
            ResolvedAiProviderConfig config,
            String extraDirection
    ) {
    }

    /**
     * 在短事务内校验项目/章节归属与文本模型配置，并加载拆场所需的章节正文与项目资产目录。
     *
     * @param projectId 项目主键
     * @param userId 当前用户主键
     * @param request 自动拆场请求
     * @return 供非事务阶段调用大模型的不可变上下文快照
     */
    @Transactional
    public AutoDirectingContext prepareContext(long projectId, long userId, AutoDirectChapterRequest request) {
        revisionService.lock(projectId, userId);
        ProjectScriptChapter chapter = revisionService.chapter(projectId, request.chapterId());
        List<ProjectAsset> assets = assetRepository.findProject(projectId);
        ResolvedAiProviderConfig config = resolveTextConfig(userId, request.configId());
        return new AutoDirectingContext(projectId, userId, chapter, List.copyOf(assets), config, request.extraDirection());
    }

    /**
     * 调用用户配置的文本模型读取指定章节正文与资产目录，自动拆场并原子落库为 V2 导演场次、独立对白与三态分镜。
     * 注意：不在本方法上持有外层长事务，避免模型推理期间长时间占用数据库连接与项目行锁。
     *
     * @param projectId 项目主键
     * @param userId 当前用户主键
     * @param actor 操作者标识
     * @param request 自动拆场请求
     * @return 新创建并装配好的导演场次完整视图列表
     */
    public List<SceneView> autoDirectChapter(
            long projectId, long userId, String actor, AutoDirectChapterRequest request) {
        AutoDirectingContext context = prepareContext(projectId, userId, request);
        String rawJson = invokeDirectorModel(context, null);
        return persistStructuredDirectingJson(projectId, context.chapter().getId(), userId, actor, rawJson, context.assets());
    }

    /**
     * 解析并原子持久化结构化 V2 导演拆场 JSON（同时供自动拆场调用与单元测试离线验证）。
     *
     * @param projectId 项目主键
     * @param chapterId 章节主键
     * @param userId 当前用户主键
     * @param actor 操作者标识
     * @param rawJson 模型返回的结构化 JSON 字符串
     * @param projectAssets 项目已有资产清单（自动完成名称到稳定资产 ID 的消歧映射）
     * @return 新建后的完整场次视图列表
     */
    @Transactional
    public List<SceneView> persistStructuredDirectingJson(
            long projectId,
            long chapterId,
            long userId,
            String actor,
            String rawJson,
            List<ProjectAsset> projectAssets) {
        JsonNode root = parseJsonPayload(rawJson);
        JsonNode scenesNode = root.path("scenes");
        if (!scenesNode.isArray() || scenesNode.isEmpty()) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                    "AI 自动拆场未返回有效场次列表", HttpStatus.BAD_GATEWAY);
        }

        Map<String, ProjectAsset> assetByName = new LinkedHashMap<>();
        for (ProjectAsset asset : projectAssets) {
            if (StringUtils.hasText(asset.getDisplayName())) {
                assetByName.put(asset.getDisplayName().strip(), asset);
            }
        }

        int nextSceneOrder = directingRepository.nextSceneSortOrder(projectId, chapterId);
        int nextShotOrder = shotRepository.nextSortOrder(projectId);
        List<Long> createdSceneIds = new ArrayList<>();

        for (JsonNode sceneNode : scenesNode) {
            String title = textOr(sceneNode, "title", "导演场次 " + nextSceneOrder);
            ProjectAsset matchedSceneAsset = matchAsset(assetByName, textOr(sceneNode, "sceneAssetName", null));
            NarrativeRealityMode reality = parseEnum(NarrativeRealityMode.class,
                    textOr(sceneNode, "realityMode", "PHYSICAL"), NarrativeRealityMode.PHYSICAL);

            SceneDirectingNotes notes = new SceneDirectingNotes(
                    textOr(sceneNode, "allowedAdaptation", null),
                    readStringList(sceneNode.path("audienceFocusPoints")),
                    readStringList(sceneNode.path("explicitExclusions")),
                    List.of());

            int sceneSort = nextSceneOrder++;
            StoryboardScene scene = StoryboardScene.builder()
                    .projectId(projectId)
                    .chapterId(chapterId)
                    .sceneAssetId(matchedSceneAsset == null ? null : matchedSceneAsset.getId())
                    .sortOrder(sceneSort)
                    .sceneCode("SCENE-%03d".formatted(sceneSort))
                    .title(title)
                    .realityMode(reality)
                    .coreConflict(textOr(sceneNode, "coreConflict", null))
                    .perspective(textOr(sceneNode, "perspective", null))
                    .emotionalArc(textOr(sceneNode, "emotionalArc", null))
                    .lightingDirection(textOr(sceneNode, "lightingDirection", null))
                    .spatialAxis(textOr(sceneNode, "spatialAxis", null))
                    .directingNotesJson(codec.write(notes))
                    .contentVersion(1)
                    .createdBy(actor)
                    .updatedBy(actor)
                    .build();
            scene.setSemanticHash(fingerprint.sceneHash(scene, notes));
            directingRepository.insertScene(scene);
            createdSceneIds.add(scene.getId());

            List<StoryboardDialogue> createdDialogues = new ArrayList<>();
            int dlgSort = 1;
            JsonNode dialoguesNode = sceneNode.path("dialogues");
            if (dialoguesNode.isArray()) {
                for (JsonNode dNode : dialoguesNode) {
                    String spoken = textOr(dNode, "spokenText", null);
                    if (!StringUtils.hasText(spoken)) continue;
                    String speakerName = textOr(dNode, "speakerName", null);
                    ProjectAsset speakerAsset = matchAsset(assetByName, speakerName);
                    StoryboardDialogue dlg = StoryboardDialogue.builder()
                            .projectId(projectId)
                            .sceneId(scene.getId())
                            .speakerAssetId(speakerAsset == null ? null : speakerAsset.getId())
                            .speakerName(speakerName)
                            .dialogueType(textOr(dNode, "dialogueType", "DIALOGUE"))
                            .spokenText(spoken)
                            .deliveryTone(textOr(dNode, "deliveryTone", null))
                            .startOffsetMs(intOrNull(dNode, "startOffsetMs"))
                            .endOffsetMs(intOrNull(dNode, "endOffsetMs"))
                            .sortOrder(dlgSort++)
                            .contentVersion(1)
                            .createdBy(actor)
                            .updatedBy(actor)
                            .build();
                    directingRepository.insertDialogue(dlg);
                    createdDialogues.add(dlg);
                }
            }

            JsonNode shotsNode = sceneNode.path("shots");
            if (shotsNode.isArray()) {
                for (JsonNode sNode : shotsNode) {
                    int shotOrder = nextShotOrder++;
                    int editMs = Math.max(1500, Objects.requireNonNullElse(intOrNull(sNode, "editDurationMs"), 4000));
                    int genMs = Math.max(4000, Objects.requireNonNullElse(intOrNull(sNode, "generationDurationMs"), editMs));
                    ShotDriveMode driveMode = parseEnum(ShotDriveMode.class, textOr(sNode, "driveMode", "I2V"), ShotDriveMode.I2V);
                    MotionDifficulty difficulty = parseEnum(MotionDifficulty.class, textOr(sNode, "motionDifficulty", "L2"), MotionDifficulty.L2);

                    List<CharacterShotState> charStates = parseCharacterStates(sNode.path("characterStates"), assetByName);
                    ShotTrigger trigger = parseTrigger(sNode, createdDialogues);
                    List<ShotRequiredEvent> requiredEvents = parseRequiredEvents(sNode.path("requiredEvents"));
                    ShotContinuityState continuity = new ShotContinuityState(
                            charStates,
                            trigger,
                            readStringList(sNode.path("mustShow")),
                            textOr(sNode, "depthOfField", null),
                            readStringList(sNode.path("constraints")),
                            requiredEvents,
                            textOr(sNode, "carryOverFromPrev", null));

                    String startState = textOr(sNode, "startState", null);
                    String coreChange = textOr(sNode, "coreChange", null);
                    String endState = textOr(sNode, "endState", null);
                    String summaryContent = String.join(" -> ",
                            java.util.stream.Stream.of(startState, coreChange, endState).filter(StringUtils::hasText).toList());

                    StoryboardShot shot = StoryboardShot.builder()
                            .projectId(projectId)
                            .chapterId(chapterId)
                            .sceneId(scene.getId())
                            .sortOrder(shotOrder)
                            .shotNumber("S%02d".formatted(shotOrder))
                            .title(textOr(sNode, "title", "镜头 " + shotOrder))
                            .purpose(textOr(sNode, "purpose", null))
                            .realityMode(reality)
                            .sceneName(title)
                            .shotType(textOr(sNode, "shotType", "中景"))
                            .cameraMovement(textOr(sNode, "cameraMovement", "固定机位"))
                            .driveMode(driveMode)
                            .motionDifficulty(difficulty)
                            .durationSeconds(Math.max(1, Math.round(editMs / 1000.0f)))
                            .editDurationMs(editMs)
                            .generationDurationMs(genMs)
                            .content(StringUtils.hasText(summaryContent) ? summaryContent : textOr(sNode, "content", null))
                            .startState(startState)
                            .coreChange(coreChange)
                            .endState(endState)
                            .continuityStateJson(codec.write(continuity))
                            .soundEffect(textOr(sNode, "soundEffect", null))
                            .status(StoryboardShotStatus.DRAFT)
                            .contentVersion(1)
                            .createdBy(actor)
                            .updatedBy(actor)
                            .build();
                    shot.setSemanticHash(fingerprint.shotHash(shot, continuity));
                    shotRepository.create(shot);
                }
            }
        }

        List<SceneView> result = new ArrayList<>();
        for (Long sceneId : createdSceneIds) {
            result.add(sceneService.getScene(projectId, sceneId, userId));
        }
        log.info("Auto-directed chapter into V2 scenes projectId={} chapterId={} sceneCount={}",
                projectId, chapterId, result.size());
        return result;
    }

    /**
     * 在事务外调用用户已配置的 OpenAI 兼容聊天端点生成结构化 V2 导演拆场 JSON。
     * 当传入 {@code cancelSignal}（如任务管理器触发停止或租约丢失）时，立即中断在途模型 HTTP 请求。
     *
     * @param context 预加载的拆场上下文快照
     * @param cancelSignal 可选取消/失租中断信号
     * @return 模型返回的结构化拆场 JSON 原文
     */
    public String invokeDirectorModel(AutoDirectingContext context, Mono<Void> cancelSignal) {
        ResolvedAiProviderConfig config = context.config();
        ProjectScriptChapter chapter = context.chapter();
        List<ProjectAsset> assets = context.assets();
        String extraDirection = context.extraDirection();

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("章节标题：").append(chapter.getTitle()).append("\n\n");
        if (!assets.isEmpty()) {
            userPrompt.append("项目已有资产目录（请尽量复用准确名称）：\n");
            for (ProjectAsset a : assets) {
                userPrompt.append("- [").append(a.getAssetKind()).append("] ").append(a.getDisplayName());
                if (StringUtils.hasText(a.getOverview())) {
                    userPrompt.append("：").append(a.getOverview().strip());
                }
                userPrompt.append('\n');
            }
            userPrompt.append('\n');
        }
        if (StringUtils.hasText(extraDirection)) {
            userPrompt.append("导演补充要求：").append(extraDirection.strip()).append("\n\n");
        }
        String content = chapter.getRawContent() == null ? "" : chapter.getRawContent().strip();
        userPrompt.append("章节正文：\n").append(content.length() > 12000 ? content.substring(0, 12000) : content);

        String endpointBase = normalizeChatBaseUrl(config.baseUrl());
        Duration rawTimeout = config.callTimeout() == null ? Duration.ofMinutes(10) : config.callTimeout().duration();
        Duration timeout = (rawTimeout == null || rawTimeout.isZero() || rawTimeout.isNegative())
                ? Duration.ofMinutes(15) : rawTimeout;
        ExternalProxySettings proxy = config.proxyHost() != null && config.proxyPort() != null
                ? new AiProviderProxySettings(config.proxyType(), config.proxyHost(), config.proxyPort(),
                config.proxyUsername(), config.proxyPassword()).toExternalProxySettings()
                : null;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.defaultModel());
        body.put("temperature", 0.3);
        body.put("messages", List.of(
                Map.of("role", "system", "content", SYSTEM_PROMPT),
                Map.of("role", "user", "content", userPrompt.toString())));

        WebClient client = httpClientFactory.createBoundedWebClient(endpointBase, proxy, timeout, MAX_RESPONSE_BYTES);
        log.info("Invoking director LLM for V2 auto-direct projectId={} chapterId={} model={} timeoutSec={}",
                context.projectId(), chapter.getId(), config.defaultModel(), timeout.toSeconds());
        try {
            Mono<String> responseMono = client.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(h -> {
                        if (StringUtils.hasText(config.apiKey())) {
                            h.setBearerAuth(config.apiKey());
                        }
                    })
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(String.class);
            if (cancelSignal != null) {
                responseMono = Mono.firstWithSignal(responseMono, cancelSignal.then(Mono.never()));
            }
            String resp = responseMono.block(timeout);
            JsonNode tree = objectMapper.readTree(resp);
            return tree.path("choices").path(0).path("message").path("content").asText("");
        } catch (com.manga.agent.harness.AgentRuntimeException runtimeException) {
            throw runtimeException;
        } catch (Exception exception) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                    "AI 自动拆场模型调用失败：" + exception.getMessage(), HttpStatus.BAD_GATEWAY);
        }
    }

    private ResolvedAiProviderConfig resolveTextConfig(long userId, Long configId) {
        if (configId != null) {
            return aiConfigs.resolveOwned(userId, configId, AiModelType.TEXT)
                    .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                            "所选文本模型配置不可用", HttpStatus.BAD_REQUEST));
        }
        return aiConfigs.resolveDefault(userId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                        "尚未配置默认文本模型，请先在 AI 设置中添加并启用文本模型", HttpStatus.BAD_REQUEST));
    }

    private JsonNode parseJsonPayload(String raw) {
        String s = raw == null ? "" : raw.strip();
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start >= 0 && end > start) {
            s = s.substring(start, end + 1);
        }
        try {
            return objectMapper.readTree(s);
        } catch (Exception exception) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                    "AI 自动拆场返回 JSON 无法解析", HttpStatus.BAD_GATEWAY);
        }
    }

    private List<CharacterShotState> parseCharacterStates(JsonNode node, Map<String, ProjectAsset> assetByName) {
        if (!node.isArray()) return List.of();
        List<CharacterShotState> list = new ArrayList<>();
        for (JsonNode item : node) {
            String name = textOr(item, "assetName", null);
            ProjectAsset charAsset = matchAsset(assetByName, name);
            String propName = textOr(item, "propName", null);
            ProjectAsset propAsset = matchAsset(assetByName, propName);
            list.add(new CharacterShotState(
                    charAsset == null ? null : charAsset.getId(),
                    charAsset != null ? charAsset.getDisplayName() : name,
                    charAsset == null ? null : charAsset.getPrimaryVisualId(),
                    textOr(item, "posture", null),
                    textOr(item, "facing", null),
                    textOr(item, "relativePosition", null),
                    textOr(item, "relativeHeight", null),
                    textOr(item, "holdingHand", null),
                    propAsset == null ? null : propAsset.getId(),
                    propAsset != null ? propAsset.getDisplayName() : propName,
                    textOr(item, "propState", null),
                    textOr(item, "expression", null)));
        }
        return list;
    }

    private ShotTrigger parseTrigger(JsonNode sNode, List<StoryboardDialogue> dialogues) {
        Integer dlgIdx = intOrNull(sNode, "triggerDialogueIndex");
        String cue = textOr(sNode, "triggerCueText", null);
        Integer offset = intOrNull(sNode, "triggerCueOffsetMs");
        Boolean visible = sNode.has("speakerVisible") && sNode.get("speakerVisible").isBoolean()
                ? sNode.get("speakerVisible").asBoolean() : null;
        StoryboardDialogue dlg = dlgIdx != null && dlgIdx >= 0 && dlgIdx < dialogues.size() ? dialogues.get(dlgIdx) : null;
        if (dlg == null && !StringUtils.hasText(cue) && offset == null && visible == null) {
            return null;
        }
        return new ShotTrigger(
                dlg == null ? null : dlg.getId(),
                dlg == null ? null : dlg.getSpeakerAssetId(),
                dlg == null ? null : dlg.getSpeakerName(),
                cue,
                offset,
                visible);
    }

    private List<ShotRequiredEvent> parseRequiredEvents(JsonNode node) {
        if (!node.isArray()) return List.of();
        List<ShotRequiredEvent> list = new ArrayList<>();
        for (JsonNode item : node) {
            String ev = textOr(item, "event", null);
            if (!StringUtils.hasText(ev)) continue;
            list.add(new ShotRequiredEvent(
                    ev,
                    intOrNull(item, "startMs"),
                    intOrNull(item, "endMs"),
                    !item.has("hardGate") || item.path("hardGate").asBoolean(true)));
        }
        return list;
    }

    private static ProjectAsset matchAsset(Map<String, ProjectAsset> map, String name) {
        if (!StringUtils.hasText(name)) return null;
        ProjectAsset exact = map.get(name.strip());
        if (exact != null) return exact;
        for (Map.Entry<String, ProjectAsset> e : map.entrySet()) {
            if (e.getKey().contains(name.strip()) || name.strip().contains(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    private static List<String> readStringList(JsonNode node) {
        if (!node.isArray()) return List.of();
        List<String> list = new ArrayList<>();
        for (JsonNode n : node) {
            if (n.isTextual() && StringUtils.hasText(n.asText())) {
                list.add(n.asText().strip());
            }
        }
        return list;
    }

    private static String textOr(JsonNode node, String field, String fallback) {
        JsonNode child = node.path(field);
        return child.isTextual() && StringUtils.hasText(child.asText()) ? child.asText().strip() : fallback;
    }

    private static Integer intOrNull(JsonNode node, String field) {
        JsonNode child = node.path(field);
        return child.isIntegralNumber() ? child.asInt() : null;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, E fallback) {
        if (!StringUtils.hasText(value)) return fallback;
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private static String normalizeChatBaseUrl(String baseUrl) {
        String trimmed = baseUrl.strip().replaceAll("/+$", "");
        if (trimmed.endsWith("/chat/completions")) {
            return trimmed.substring(0, trimmed.length() - "/chat/completions".length());
        }
        return trimmed.matches(".*/v[0-9]+$") ? trimmed : trimmed + "/v1";
    }
}
