package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.application.RunAdmissionService;
import com.manga.agent.application.StartCreativeRunCommand;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.execution.AgentStepResult;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.agent.prompt.PromptDraftRequest.ShotDraft;
import com.manga.common.exception.BusinessException;
import com.manga.config.ArtStylePresets;
import com.manga.dto.ArtStylePresetResponse;
import com.manga.dto.ProjectAssetContracts;
import com.manga.entity.AssetVisual;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScriptChapter;
import com.manga.entity.StoryboardShot;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectRevisionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.manga.agent.domain.CreativeOperationType.GENERATE_PROMPT_DRAFT;

/**
 * 收集项目内可信的画风、世界观、章节、资产及基准图锚点上下文，统一调度提示词设计师执行单字段起草与中英互译。
 */
@Service
@Slf4j
public class PromptDraftService {

    /** 项目版本锁与章节查询服务。 */
    private final ProjectRevisionService revisions;
    /** 项目资产与资产视觉仓储。 */
    private final ProjectAssetRepository assets;
    /** 分镜镜头仓储。 */
    private final StoryboardShotRepository shots;
    /** 创作运行记录仓储。 */
    private final CreativeRunRepository runs;
    /** 创作步骤记录仓储。 */
    private final CreativeStepRepository steps;
    /** 规范化 JSON 编解码器。 */
    private final ChangeSetCodec codec;
    /** Blueprint 编译依赖工具注册，受理服务按需延迟解析。 */
    private final ObjectProvider<RunAdmissionService> admission;
    /** 业务表中文译文持久化查询与回填服务。 */
    private final PromptTranslationPersistenceService translationPersistence;

    /** 构造包含表内译文复用能力的提示词草稿服务。 */
    @Autowired
    public PromptDraftService(
            ProjectRevisionService revisions,
            ProjectAssetRepository assets,
            StoryboardShotRepository shots,
            CreativeRunRepository runs,
            CreativeStepRepository steps,
            ChangeSetCodec codec,
            ObjectProvider<RunAdmissionService> admission,
            PromptTranslationPersistenceService translationPersistence) {
        this.revisions = revisions;
        this.assets = assets;
        this.shots = shots;
        this.runs = runs;
        this.steps = steps;
        this.codec = codec;
        this.admission = admission;
        this.translationPersistence = translationPersistence;
    }

    /** 兼容未注入译文持久化服务的旧单元测试构造。 */
    public PromptDraftService(
            ProjectRevisionService revisions,
            ProjectAssetRepository assets,
            StoryboardShotRepository shots,
            CreativeRunRepository runs,
            CreativeStepRepository steps,
            ChangeSetCodec codec,
            ObjectProvider<RunAdmissionService> admission) {
        this(revisions, assets, shots, runs, steps, codec, admission, null);
    }

    /**
     * 在同一项目版本门内冻结表单草稿、画风预设、所选参考图、同资产一致性锚点及章节资料并提交提示词起草任务。
     *
     * @param projectId 所属项目主键
     * @param userId 当前登录用户主键
     * @param request 单字段起草请求
     * @return 已受理或幂等重放的任务状态与结果
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result start(long projectId, long userId, PromptDraftRequest request) {
        if (!request.isTargetValid()) {
            throw invalidTarget();
        }
        MangaProject project = revisions.lock(projectId, userId);
        String fingerprint = requestFingerprint(request);
        Optional<CreativeRun> existing = runs.findByRequestId(userId, request.requestId());
        if (existing.isPresent()) {
            return replay(existing.orElseThrow(), projectId, fingerprint);
        }

        PromptProjectContext projectContext = buildProjectContext(project);
        PromptDraftContext context = request.field().isImage()
                ? imageContext(projectId, request, projectContext)
                : shotContext(projectId, request, projectContext);
        var started = admission.getObject().admit(StartCreativeRunCommand.manual(
                userId,
                request.requestId(),
                projectId,
                GENERATE_PROMPT_DRAFT,
                new CreativeResourceReference(CreativeResourceType.PROJECT, projectId),
                AgentPermissionPolicy.READ_ONLY,
                codec.write(PromptDraftSnapshot.generate(fingerprint, context))));
        return new Result(started.runId(), started.status(), null, started.errorMessage());
    }

    /**
     * 提交提示词中英互译任务：先做 {@code requestId} 幂等校验；命中表内已保存译文时直接登记已完结 Run 记录
     * （不调模型、不派发线程池），确保重试幂等和 {@code GET /{runId}} 查询行为与普通任务完全一致。
     *
     * @param projectId 所属项目主键
     * @param userId 当前登录用户主键
     * @param request 互译请求
     * @return 已受理、命中持久化译文直返或幂等重放的任务状态与结果
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result startTranslation(long projectId, long userId, PromptTranslateRequest request) {
        if (!request.isLanguageDirectionValid() || !request.isSourceWithinFieldLimit()) {
            throw invalidTarget();
        }
        revisions.lock(projectId, userId);
        String fingerprint = requestFingerprint(request);
        Optional<CreativeRun> existing = runs.findByRequestId(userId, request.requestId());
        if (existing.isPresent()) {
            return replay(existing.orElseThrow(), projectId, fingerprint);
        }

        PromptTranslationContext translation = PromptTranslationContext.builder()
                .field(request.field())
                .sourceText(request.sourceText().strip())
                .sourceLanguage(request.sourceLanguage())
                .targetLanguage(request.targetLanguage())
                .visualKind(request.visualKind())
                .visualId(request.visualId())
                .shotId(request.shotId())
                .build();
        StartCreativeRunCommand command = StartCreativeRunCommand.manual(
                userId,
                request.requestId(),
                projectId,
                GENERATE_PROMPT_DRAFT,
                new CreativeResourceReference(CreativeResourceType.PROJECT, projectId),
                AgentPermissionPolicy.READ_ONLY,
                codec.write(PromptDraftSnapshot.translate(fingerprint, translation)));
        if (translationPersistence != null) {
            Optional<String> persistedZh = translationPersistence.findPersistedChinese(projectId, request);
            if (persistedZh.isPresent()) {
                String cachedZh = persistedZh.orElseThrow();
                var completed = admission.getObject().admitCompletedPromptDraft(
                        command, codec.write(new AgentStepResult(cachedZh)));
                log.debug("Prompt translation served from persisted column projectId={} field={} runId={}",
                        projectId, request.field(), completed.runId());
                return new Result(completed.runId(), completed.status(), cachedZh, null, completed.errorMessage());
            }
        }
        var started = admission.getObject().admit(command);
        return new Result(started.runId(), started.status(), null, started.errorMessage());
    }

    /**
     * 查询当前用户可见的同项目提示词草稿或互译结果。
     *
     * @param projectId 所属项目主键
     * @param userId 当前登录用户主键
     * @param runId 创作运行标识
     * @return 任务状态与已校验结果
     */
    @Transactional(readOnly = true)
    public Result find(long projectId, long userId, String runId) {
        CreativeRun run = runs.findOwned(runId, userId)
                .filter(candidate -> matches(candidate, projectId))
                .orElseThrow(() -> new BusinessException(
                        CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.NOT_FOUND));
        return result(run);
    }

    /**
     * 在非事务上下文中有界同步等待指定草稿任务完成，供主助手工具在同一轮直接取得生成结果。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param runId 提示词任务标识
     * @param maxWait 允许等待的最长时长
     * @return 终态结果或超时前的最新状态快照
     */
    public Result awaitResult(long projectId, long userId, String runId, Duration maxWait) {
        Result latest = find(projectId, userId, runId);
        if (latest.status().isTerminal() || maxWait == null || maxWait.isZero() || maxWait.isNegative()) {
            return latest;
        }
        Instant deadline = Instant.now().plus(maxWait);
        while (!latest.status().isTerminal() && Instant.now().isBefore(deadline)) {
            long remainingMillis = Duration.between(Instant.now(), deadline).toMillis();
            if (remainingMillis <= 0L) {
                break;
            }
            long sleepMillis = Math.min(PromptDraftConstants.DIRECTOR_SYNC_POLL_INTERVAL_MILLIS, remainingMillis);
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
            latest = find(projectId, userId, runId);
        }
        return latest;
    }

    /** 校验幂等重放请求的指纹一致性。 */
    private Result replay(CreativeRun run, long projectId, String fingerprint) {
        boolean sameRequest = matches(run, projectId) && root(run)
                .map(step -> codec.read(step.getInputJson(), CreativeStepInput.class))
                .map(input -> codec.read(input.instruction(), PromptDraftSnapshot.class).requestFingerprint())
                .filter(fingerprint::equals)
                .isPresent();
        if (!sameRequest) {
            throw new BusinessException(CreativeRuntimeResponseCode.IDEMPOTENCY_KEY_CONFLICT, HttpStatus.CONFLICT);
        }
        return result(run);
    }

    /** 判断运行记录是否属于当前项目的提示词草稿任务。 */
    private static boolean matches(CreativeRun run, long projectId) {
        return Objects.equals(run.getProjectId(), projectId) && run.getOperationType() == GENERATE_PROMPT_DRAFT;
    }

    /** 构造对调用方公开的任务结果投影（双语字段起草时同时返回英文原稿与中文译文）。 */
    private Result result(CreativeRun run) {
        AgentStepResult stepResult = run.getStatus() == CreativeRunStatus.COMPLETED
                ? root(run).map(CreativeStep::getOutputJson)
                        .map(output -> codec.read(output, AgentStepResult.class))
                        .orElse(null)
                : null;
        return new Result(
                run.getRunId(),
                run.getStatus(),
                stepResult == null ? null : stepResult.content(),
                stepResult == null ? null : stepResult.contentZh(),
                run.getErrorMessage());
    }

    /** 查找提示词任务的根步骤记录。 */
    private Optional<CreativeStep> root(CreativeRun run) {
        return steps.findByRunId(run.getRunId()).stream()
                .filter(step -> step.getParentStepId() == null)
                .findFirst();
    }

    /** 构建项目级上下文，并在使用内置画风预设时自动回填预设画风描述与英文风格提示词。 */
    private PromptProjectContext buildProjectContext(MangaProject project) {
        ArtStylePresetResponse preset = StringUtils.hasText(project.getArtStyle())
                ? ArtStylePresets.getByKey(project.getArtStyle().trim())
                : null;
        String styleDescription = firstNonBlank(
                project.getArtStyleDescription(),
                preset == null ? null : preset.description());
        String styleImagePrompt = firstNonBlank(
                project.getArtStyleImagePrompt(),
                preset == null ? null : preset.imagePrompt());
        return PromptProjectContext.builder()
                .name(project.getName())
                .description(project.getDescription())
                .genre(project.getGenre())
                .aspectRatio(project.getAspectRatio())
                .artStyle(project.getArtStyle())
                .artStyleDescription(styleDescription)
                .artStyleImagePrompt(styleImagePrompt)
                .build();
    }

    /** 构建资产图片类字段上下文，包含显式参考图与自动回填的同资产基准一致性锚点图。 */
    private PromptDraftContext imageContext(long projectId, PromptDraftRequest request, PromptProjectContext projectContext) {
        ProjectAsset asset = assets.findAsset(projectId, request.assetId())
                .orElseThrow(PromptDraftService::invalidTarget);
        AssetVisual stored = request.visualId() == null ? null : assets.findVisual(request.visualId())
                .filter(visual -> Objects.equals(visual.getProjectAssetId(), asset.getId()))
                .orElseThrow(PromptDraftService::invalidTarget);
        ImageDraft image = request.image() == null ? savedImage(Objects.requireNonNull(stored)) : request.image();
        if (image.visualKind().getAssetKind() != asset.getAssetKind()) {
            throw invalidTarget();
        }
        PromptAssetContext assetContext = new PromptAssetContext(asset.getAssetKind(), new ProjectAssetContracts.Fields(
                asset.getDisplayName(),
                asset.getOverview(),
                asset.getRoleLabel(),
                asset.getIdentityDescription(),
                asset.getAgeGroup(),
                asset.getAppearanceDescription(),
                asset.getCostumeDescription(),
                asset.getLocationDescription(),
                asset.getEnvironmentDescription(),
                asset.getLightingDescription(),
                asset.getMaterialDescription()));
        ProjectScriptChapter chapter = chapter(projectId, request.chapterId());
        List<PromptReferenceContext> selectedReferences = references(asset, request.visualId(), image.referenceVisualIds());
        List<PromptReferenceContext> anchorVisuals = selectedReferences.isEmpty()
                ? autoAnchorVisuals(asset, request.visualId())
                : List.of();
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .chapter(chapterContext(chapter, asset.getDisplayName()))
                .asset(assetContext)
                .references(selectedReferences)
                .anchorVisuals(anchorVisuals)
                .image(image)
                .shotAssets(List.of())
                .userInstruction(normalizeOptional(request.userInstruction()))
                .build();
    }

    /** 从已保存图片项还原图片草稿参数。 */
    private ImageDraft savedImage(AssetVisual visual) {
        List<Long> referenceIds = assets.findReferences(List.of(visual.getId())).stream()
                .map(AssetVisualReference::getReferenceVisualId)
                .toList();
        return new ImageDraft(
                visual.getVisualKind(),
                visual.getPrompt(),
                visual.getNegativePrompt(),
                referenceIds,
                visual.getImageWidth(),
                visual.getImageHeight());
    }

    /** 校验并收集用户显式选择的同资产参考图提示词上下文。 */
    private List<PromptReferenceContext> references(ProjectAsset asset, Long visualId, List<Long> selected) {
        if (selected == null || selected.isEmpty()) {
            return List.of();
        }
        List<Long> ids = selected.stream().distinct().toList();
        Map<Long, AssetVisual> byId = assets.findVisualIds(ids).stream()
                .filter(visual -> Objects.equals(visual.getProjectAssetId(), asset.getId()))
                .collect(Collectors.toMap(AssetVisual::getId, Function.identity()));
        if (byId.size() != ids.size() || ids.stream().anyMatch(id -> id.equals(visualId))) {
            throw invalidTarget();
        }
        return ids.stream()
                .map(byId::get)
                .map(PromptDraftService::toReferenceContext)
                .toList();
    }

    /**
     * 当用户未手动勾选参考图时，自动收集同一资产的基准图（优先主形象、正面设定图、三视图）作为一致性锚点。
     */
    private List<PromptReferenceContext> autoAnchorVisuals(ProjectAsset asset, Long currentVisualId) {
        List<AssetVisual> siblings = assets.findVisuals(List.of(asset.getId())).stream()
                .filter(visual -> !Objects.equals(visual.getId(), currentVisualId))
                .filter(visual -> StringUtils.hasText(visual.getPrompt()))
                .sorted(Comparator
                        .comparingInt((AssetVisual visual) -> anchorPriority(asset, visual))
                        .thenComparing(AssetVisual::getId))
                .limit(PromptDraftConstants.MAX_AUTO_ANCHOR_VISUALS)
                .toList();
        return siblings.stream().map(PromptDraftService::toReferenceContext).toList();
    }

    /** 计算同资产视觉项作为一致性基准锚点的优先级（数值越小越优先）。 */
    private static int anchorPriority(ProjectAsset asset, AssetVisual visual) {
        if (Objects.equals(asset.getPrimaryVisualId(), visual.getId())) {
            return 0;
        }
        return switch (visual.getVisualKind()) {
            case FRONT -> 1;
            case TURNAROUND -> 2;
            case SCENE_DESIGN, PROP_DESIGN -> 3;
            default -> 4;
        };
    }

    /** 将资产视觉实体转换为轻量级参考上下文。 */
    private static PromptReferenceContext toReferenceContext(AssetVisual visual) {
        return new PromptReferenceContext(
                visual.getVisualKind(),
                visual.getDisplayName(),
                visual.getPrompt(),
                visual.getNegativePrompt());
    }

    /** 构建分镜镜头类字段上下文（含画面、对白、音效、镜头生图与视频提示词）。 */
    private PromptDraftContext shotContext(long projectId, PromptDraftRequest request, PromptProjectContext projectContext) {
        StoryboardShot saved = request.shotId() == null ? null : shots.findByProjectAndId(projectId, request.shotId())
                .orElseThrow(PromptDraftService::invalidTarget);
        Long chapterId = request.chapterId();
        if (chapterId == null && request.shot() == null && saved != null) {
            chapterId = saved.getChapterId();
        }
        ShotDraft working = request.shot() == null ? savedShot(Objects.requireNonNull(saved)) : request.shot();
        String fallbackAspectRatio = StringUtils.hasText(projectContext.aspectRatio())
                ? projectContext.aspectRatio()
                : PromptDraftConstants.DEFAULT_VIDEO_ASPECT_RATIO;
        String notes = working.notes() != null
                ? working.notes()
                : (saved == null ? null : saved.getNotes());
        ShotDraft shot = new ShotDraft(
                working.title(),
                working.sceneName(),
                working.shotType(),
                working.cameraMovement(),
                working.durationSeconds(),
                working.content(),
                working.dialogue(),
                working.soundEffect(),
                working.videoPrompt(),
                Objects.requireNonNullElse(working.seconds(), PromptDraftConstants.DEFAULT_VIDEO_SECONDS),
                Objects.requireNonNullElse(working.aspectRatio(), fallbackAspectRatio),
                notes,
                working.videoMode(),
                working.videoReferences());
        ProjectScriptChapter chapter = chapter(projectId, chapterId);
        String cue = StringUtils.hasText(shot.sceneName()) ? shot.sceneName() : shot.title();
        Long neighborChapterId = chapterId != null ? chapterId : (saved == null ? null : saved.getChapterId());
        PromptShotNeighborContext previousShot = null;
        PromptShotNeighborContext nextShot = null;
        if (saved != null) {
            List<StoryboardShot> chapterShots = shots.findAllByProjectId(projectId, neighborChapterId);
            if (chapterShots != null) {
                for (int i = 0; i < chapterShots.size(); i++) {
                    if (Objects.equals(chapterShots.get(i).getId(), saved.getId())) {
                        if (i > 0) {
                            previousShot = toNeighborContext(chapterShots.get(i - 1));
                        }
                        if (i + 1 < chapterShots.size()) {
                            nextShot = toNeighborContext(chapterShots.get(i + 1));
                        }
                        break;
                    }
                }
            }
        }
        Integer recommendedSeconds = request.field() == PromptDraftRequest.Field.VIDEO_PROMPT
                ? VideoDurationAdvisor.recommendSeconds(shot.dialogue(), shot.durationSeconds(), shot.content())
                : null;
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .chapter(chapterContext(chapter, cue))
                .references(List.of())
                .anchorVisuals(List.of())
                .shot(shot)
                .shotAssets(relevantAssets(projectId, chapterId, shot))
                .previousShot(previousShot)
                .nextShot(nextShot)
                .recommendedSeconds(recommendedSeconds)
                .userInstruction(normalizeOptional(request.userInstruction()))
                .build();
    }

    /** 从已保存分镜镜头还原镜头表单草稿。 */
    private static ShotDraft savedShot(StoryboardShot shot) {
        return new ShotDraft(
                shot.getTitle(),
                shot.getSceneName(),
                shot.getShotType(),
                shot.getCameraMovement(),
                shot.getDurationSeconds(),
                shot.getContent(),
                shot.getDialogue(),
                shot.getSoundEffect(),
                shot.getVideoPrompt(),
                PromptDraftConstants.DEFAULT_VIDEO_SECONDS,
                PromptDraftConstants.DEFAULT_VIDEO_ASPECT_RATIO,
                shot.getNotes(),
                null,
                null);
    }

    /** 将相邻分镜实体转换为轻量连续性摘要，裁剪长文案以控制上下文体积。 */
    private static PromptShotNeighborContext toNeighborContext(StoryboardShot shot) {
        return PromptShotNeighborContext.builder()
                .shotNumber(shot.getShotNumber())
                .title(shot.getTitle())
                .sceneName(shot.getSceneName())
                .shotType(shot.getShotType())
                .cameraMovement(shot.getCameraMovement())
                .durationSeconds(shot.getDurationSeconds())
                .content(truncateOptional(shot.getContent(), PromptDraftConstants.MAX_NEIGHBOR_TEXT_CHARS))
                .dialogue(truncateOptional(shot.getDialogue(), PromptDraftConstants.MAX_NEIGHBOR_TEXT_CHARS))
                .build();
    }

    /** 提取当前镜头涉及的章节资产及其服饰、光照与基准设定图提示词锚点（优先精确命中，其余章节资产顺位补齐上限）。 */
    private List<PromptShotAssetContext> relevantAssets(long projectId, Long chapterId, ShotDraft shot) {
        if (chapterId == null) {
            return List.of();
        }
        List<ProjectAsset> chapterAssets = assets.findChapter(projectId, chapterId);
        if (chapterAssets == null || chapterAssets.isEmpty()) {
            return List.of();
        }
        String referenceLabels = shot.videoReferences() == null
                ? ""
                : shot.videoReferences().stream()
                        .map(PromptDraftRequest.VideoReferenceHint::label)
                        .filter(StringUtils::hasText)
                        .collect(Collectors.joining("\n"));
        String description = "%s\n%s\n%s\n%s\n%s\n%s\n%s".formatted(
                nullToEmpty(shot.title()),
                nullToEmpty(shot.sceneName()),
                nullToEmpty(shot.content()),
                nullToEmpty(shot.dialogue()),
                nullToEmpty(shot.notes()),
                nullToEmpty(shot.videoPrompt()),
                referenceLabels);
        List<ProjectAsset> matched = chapterAssets.stream()
                .filter(asset -> StringUtils.hasText(asset.getDisplayName()) && description.contains(asset.getDisplayName()))
                .toList();
        java.util.Set<Long> matchedIds = matched.stream()
                .map(ProjectAsset::getId)
                .collect(Collectors.toSet());
        List<ProjectAsset> selected = java.util.stream.Stream.concat(
                        matched.stream(),
                        chapterAssets.stream().filter(asset -> !matchedIds.contains(asset.getId())))
                .limit(PromptDraftConstants.MAX_SHOT_ASSETS)
                .toList();
        if (selected.isEmpty()) {
            return List.of();
        }
        Map<Long, List<AssetVisual>> visualsByAssetId = assets.findVisuals(
                        selected.stream().map(ProjectAsset::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(AssetVisual::getProjectAssetId));
        return selected.stream()
                .map(asset -> PromptShotAssetContext.builder()
                        .kind(asset.getAssetKind())
                        .name(asset.getDisplayName())
                        .appearance(asset.getAppearanceDescription())
                        .costume(asset.getCostumeDescription())
                        .environment(asset.getEnvironmentDescription())
                        .lighting(asset.getLightingDescription())
                        .material(asset.getMaterialDescription())
                        .primaryVisualPrompt(resolvePrimaryVisualPrompt(
                                asset, visualsByAssetId.getOrDefault(asset.getId(), List.of())))
                        .build())
                .toList();
    }

    /** 解析资产用于镜头生图/视频一致性锚定的核心基准图提示词。 */
    private static String resolvePrimaryVisualPrompt(ProjectAsset asset, List<AssetVisual> visuals) {
        return visuals.stream()
                .filter(visual -> StringUtils.hasText(visual.getPrompt()))
                .min(Comparator.comparingInt((AssetVisual visual) -> anchorPriority(asset, visual))
                        .thenComparing(AssetVisual::getId))
                .map(AssetVisual::getPrompt)
                .orElse(null);
    }

    /** 按可选章节主键读取所属项目章节。 */
    private ProjectScriptChapter chapter(long projectId, Long chapterId) {
        return chapterId == null ? null : revisions.chapter(projectId, chapterId);
    }

    /** 围绕命中线索截取有界章节原文摘录。 */
    private static PromptChapterContext chapterContext(ProjectScriptChapter chapter, String cue) {
        if (chapter == null) {
            return null;
        }
        String source = chapter.getRawContent();
        if (source != null && source.length() > PromptDraftConstants.CHAPTER_EXCERPT_CHARS) {
            int match = StringUtils.hasText(cue) ? source.indexOf(cue.strip()) : -1;
            int start = Math.max(0, match - PromptDraftConstants.CHAPTER_EXCERPT_BEFORE_MATCH);
            source = source.substring(start, Math.min(start + PromptDraftConstants.CHAPTER_EXCERPT_CHARS, source.length()));
        }
        return new PromptChapterContext(chapter.getTitle(), chapter.getSynopsis(), source);
    }

    /** 计算请求对象规范化后的稳定 UUID 指纹。 */
    private String requestFingerprint(Object request) {
        return UUID.nameUUIDFromBytes(codec.write(request).getBytes(StandardCharsets.UTF_8)).toString();
    }

    /** 返回首个非空白字符串。 */
    private static String firstNonBlank(String primary, String fallback) {
        return StringUtils.hasText(primary) ? primary.trim() : (StringUtils.hasText(fallback) ? fallback.trim() : null);
    }

    /** 规范化可选文本并去除首尾空白。 */
    private static String normalizeOptional(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }

    /** 截断可选摘要文本，保留紧凑上下文。 */
    private static String truncateOptional(String value, int maxChars) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String stripped = value.strip();
        return stripped.length() <= maxChars ? stripped : stripped.substring(0, maxChars).strip() + "…";
    }

    /** 空字符串安全兜底。 */
    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** 构造资源校验失败异常。 */
    private static BusinessException invalidTarget() {
        return new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
    }

    /**
     * 提示词草稿或互译任务的对外结果视图；空字符串表示成功生成无对白或无音效。
     */
    public record Result(
            /** 创作运行标识。 */
            String runId,
            /** 任务当前状态。 */
            CreativeRunStatus status,
            /** 已完成任务产出的单字段主文本结果（生图/生视频为纯英文原稿）。 */
            String value,
            /** 可选的配套中文译文（双语提示词起草时由模型同步返回，避免二次调用翻译）。 */
            @JsonInclude(JsonInclude.Include.NON_NULL)
            String valueZh,
            /** 任务失败时的错误说明。 */
            String errorMessage
    ) {
        /** 兼容未携带中文译文的旧构造调用。 */
        public Result(String runId, CreativeRunStatus status, String value, String errorMessage) {
            this(runId, status, value, null, errorMessage);
        }
    }
}
