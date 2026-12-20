package com.manga.agent.prompt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.application.RunAdmissionService;
import com.manga.agent.application.StartCreativeRunCommand;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.execution.AgentStepResult;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.agent.prompt.PromptDraftRequest.ShotDraft;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AssetVisualReferenceItem;
import com.manga.dto.ProjectAssetContracts;
import com.manga.dto.WorldVisualBible;
import com.manga.entity.AssetVisual;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScript;
import com.manga.entity.ProjectScriptChapter;
import com.manga.entity.StoryboardShot;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.ProjectScriptChapterRepository;
import com.manga.repository.ProjectScriptRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectRevisionService;
import com.manga.service.WorldVisualBibleCodec;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.manga.agent.domain.CreativeOperationType.ENHANCE_ASSET_CONCEPT;
import static com.manga.agent.domain.CreativeOperationType.GENERATE_PROMPT_DRAFT;
import static com.manga.agent.domain.CreativeOperationType.GENERATE_SHOT_STAGING;
import static com.manga.agent.domain.CreativeOperationType.GENERATE_WORLD_BIBLE;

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
    /** 项目级世界美术圣经 JSON 编解码器。 */
    private final WorldVisualBibleCodec worldVisualBibleCodec;
    /** 项目剧本仓储（用于起草世界美术圣经时读取章节目录）。 */
    private final ProjectScriptRepository scripts;
    /** 剧本章节仓储（用于起草世界美术圣经时读取章节摘要与原文摘录）。 */
    private final ProjectScriptChapterRepository chapters;

    /** 构造包含世界美术圣经、跨场景上下文与表内译文复用能力的提示词草稿服务。 */
    @Autowired
    public PromptDraftService(
            ProjectRevisionService revisions,
            ProjectAssetRepository assets,
            StoryboardShotRepository shots,
            CreativeRunRepository runs,
            CreativeStepRepository steps,
            ChangeSetCodec codec,
            ObjectProvider<RunAdmissionService> admission,
            PromptTranslationPersistenceService translationPersistence,
            WorldVisualBibleCodec worldVisualBibleCodec,
            ProjectScriptRepository scripts,
            ProjectScriptChapterRepository chapters) {
        this.revisions = revisions;
        this.assets = assets;
        this.shots = shots;
        this.runs = runs;
        this.steps = steps;
        this.codec = codec;
        this.admission = admission;
        this.translationPersistence = translationPersistence;
        this.worldVisualBibleCodec = worldVisualBibleCodec;
        this.scripts = scripts;
        this.chapters = chapters;
    }

    /** 兼容未注入世界美术圣经与章节仓储的既有单元测试构造。 */
    public PromptDraftService(
            ProjectRevisionService revisions,
            ProjectAssetRepository assets,
            StoryboardShotRepository shots,
            CreativeRunRepository runs,
            CreativeStepRepository steps,
            ChangeSetCodec codec,
            ObjectProvider<RunAdmissionService> admission,
            PromptTranslationPersistenceService translationPersistence) {
        this(revisions, assets, shots, runs, steps, codec, admission, translationPersistence,
                new WorldVisualBibleCodec(codec), null, null);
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
        boolean autoApply = (request.field() == PromptDraftRequest.Field.ASSET_PROFILE
                || request.field() == PromptDraftRequest.Field.WORLD_VISUAL_BIBLE)
                && Boolean.TRUE.equals(request.autoApply());
        return startInternal(projectId, userId, request, autoApply, null);
    }

    /**
     * 提交挂在父任务下的《世界美术圣经》自动生成或增量更新子任务（标记 {@code autoApply=true}）。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param chapterId 触发更新的章节主键（可为空）
     * @param parentRunId 可选父运行标识（如章节资产识别任务 runId）
     * @return 已受理任务状态
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result startAutoWorldVisualBible(long projectId, long userId, Long chapterId, String parentRunId) {
        PromptDraftRequest request = new PromptDraftRequest(
                "auto-world-bible-" + UUID.randomUUID(),
                PromptDraftRequest.Field.WORLD_VISUAL_BIBLE,
                chapterId,
                null,
                null,
                null,
                null,
                null,
                null,
                Boolean.TRUE);
        return startInternal(projectId, userId, request, true, parentRunId);
    }

    /**
     * 提交章节提取自动触发的资产美术概念深化任务（标记 {@code autoApply=true}，步骤完成后自动安全写回资产表）。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param chapterId 触发提取的章节主键
     * @param assetId 本章首次新建的资产主键
     * @return 已受理任务状态
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result startAutoAssetConcept(long projectId, long userId, long chapterId, long assetId) {
        return startAutoAssetConcept(projectId, userId, chapterId, assetId, null);
    }

    /**
     * 提交挂在父任务下的章节自动资产概念深化子任务（标记 {@code autoApply=true} 与 {@code parentRunId}）。
     *
     * @param projectId 所属项目主键
     * @param userId 发起用户主键
     * @param chapterId 触发提取的章节主键
     * @param assetId 本章首次新建的资产主键
     * @param parentRunId 可选父运行标识（如章节资产识别任务 runId）
     * @return 已受理任务状态
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result startAutoAssetConcept(long projectId, long userId, long chapterId, long assetId, String parentRunId) {
        PromptDraftRequest request = new PromptDraftRequest(
                "auto-concept-" + UUID.randomUUID(),
                PromptDraftRequest.Field.ASSET_PROFILE,
                chapterId,
                assetId,
                null,
                null,
                null,
                null,
                null,
                Boolean.TRUE);
        return startInternal(projectId, userId, request, true, parentRunId);
    }

    private Result startInternal(
            long projectId,
            long userId,
            PromptDraftRequest request,
            boolean autoApplyAssetConcept,
            String parentRunId) {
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
        PromptDraftContext context;
        CreativeOperationType operationType;
        if (request.field() == PromptDraftRequest.Field.WORLD_VISUAL_BIBLE) {
            context = worldVisualBibleContext(projectId, request, projectContext, autoApplyAssetConcept);
            operationType = GENERATE_WORLD_BIBLE;
        } else if (request.field() == PromptDraftRequest.Field.ASSET_PROFILE) {
            context = assetConceptContext(projectId, request, projectContext, autoApplyAssetConcept);
            operationType = ENHANCE_ASSET_CONCEPT;
        } else if (request.field().isImage()) {
            context = imageContext(projectId, project, request, projectContext);
            operationType = GENERATE_PROMPT_DRAFT;
        } else {
            context = shotContext(projectId, request, projectContext);
            operationType = request.field() == PromptDraftRequest.Field.SHOT_STAGING
                    ? GENERATE_SHOT_STAGING
                    : GENERATE_PROMPT_DRAFT;
        }
        String targetLabel = resolveDraftTargetLabel(context);
        var command = StartCreativeRunCommand.manual(
                userId,
                request.requestId(),
                projectId,
                operationType,
                new CreativeResourceReference(CreativeResourceType.PROJECT, projectId),
                AgentPermissionPolicy.READ_ONLY,
                codec.write(PromptDraftSnapshot.generate(fingerprint, context)))
                .withParentAndLabel(parentRunId, targetLabel);
        var started = admission.getObject().admit(command);
        return new Result(started.runId(), started.status(), null, started.errorMessage());
    }

    /** 提取供项目任务列表与子任务面板展示的可读目标名称（世界圣经、资产名或镜头标题）。 */
    private static String resolveDraftTargetLabel(PromptDraftContext context) {
        if (context == null) {
            return null;
        }
        if (context.field() == PromptDraftRequest.Field.WORLD_VISUAL_BIBLE) {
            return WorldVisualBibleConstants.TARGET_LABEL_WORLD_BIBLE;
        }
        if (context.asset() != null && context.asset().fields() != null
                && StringUtils.hasText(context.asset().fields().displayName())) {
            return context.asset().fields().displayName().strip();
        }
        if (context.shot() != null) {
            return firstNonBlank(context.shot().title(), context.shot().sceneName());
        }
        return null;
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

    /** 判断运行记录是否属于当前项目的提示词草稿或视觉演出任务。 */
    private static boolean matches(CreativeRun run, long projectId) {
        return Objects.equals(run.getProjectId(), projectId)
                && run.getOperationType() != null
                && run.getOperationType().isFieldDraft();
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

    /** 构建项目级上下文，统一解析全项目锁定的双语画风专属词、防漂移排斥词与《世界美术圣经》。 */
    private PromptProjectContext buildProjectContext(MangaProject project) {
        ProjectArtStyleResolver.ResolvedArtStyle resolvedStyle = ProjectArtStyleResolver.resolve(project);
        WorldVisualBible worldBible = worldVisualBibleCodec == null
                ? null
                : worldVisualBibleCodec.parseOrNull(project.getWorldVisualBibleJson());
        return PromptProjectContext.builder()
                .name(project.getName())
                .description(project.getDescription())
                .genre(project.getGenre())
                .aspectRatio(project.getAspectRatio())
                .artStyle(project.getArtStyle())
                .artStyleName(resolvedStyle == null ? null : resolvedStyle.name())
                .artStyleDescription(resolvedStyle == null ? project.getArtStyleDescription() : resolvedStyle.description())
                .artStyleImagePrompt(resolvedStyle == null ? project.getArtStyleImagePrompt() : resolvedStyle.scenePromptEn())
                .artStyleImagePromptZh(resolvedStyle == null ? null : resolvedStyle.scenePromptZh())
                .artStyleSheetPrompt(resolvedStyle == null ? null : resolvedStyle.sheetPromptEn())
                .artStyleSheetPromptZh(resolvedStyle == null ? null : resolvedStyle.sheetPromptZh())
                .artStyleNegativePrompt(resolvedStyle == null ? null : resolvedStyle.negativePromptEn())
                .artStyleNegativePromptZh(resolvedStyle == null ? null : resolvedStyle.negativePromptZh())
                .worldVisualBible(worldBible)
                .build();
    }

    /**
     * 构建项目级《世界美术圣经》生成或增量更新上下文：
     * 聚合项目基础信息、已有圣经、章节摘要与原文摘录以及全项目资产目录（场景优先），支撑圣经提炼与场景母子拓扑识别。
     */
    private PromptDraftContext worldVisualBibleContext(
            long projectId,
            PromptDraftRequest request,
            PromptProjectContext projectContext,
            boolean autoApply) {
        List<ProjectAsset> projectAssets = assets.findProject(projectId);
        List<PromptAssetContext> compactAssets = projectAssets == null
                ? List.of()
                : projectAssets.stream()
                        .sorted(Comparator
                                .comparingInt((ProjectAsset candidate) -> candidate.getAssetKind() == ProjectAssetKind.SCENE ? 0 : 1)
                                .thenComparing(ProjectAsset::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                        .limit(WorldVisualBibleConstants.MAX_BIBLE_ASSETS)
                        .map(PromptDraftService::toCompactSiblingAssetContext)
                        .toList();
        List<PromptWorldBibleChapterContext> worldChapters = loadWorldBibleChapters(projectId, request.chapterId());
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .autoApply(autoApply ? Boolean.TRUE : null)
                .siblingAssets(compactAssets)
                .worldChapters(worldChapters)
                .references(List.of())
                .anchorVisuals(List.of())
                .shotAssets(List.of())
                .userInstruction(normalizeOptional(request.userInstruction()))
                .build();
    }

    /** 读取项目已导入章节的紧凑摘要与片段摘录（优先包含本次触发章节及前序章节），单表查询无多余连表。 */
    private List<PromptWorldBibleChapterContext> loadWorldBibleChapters(long projectId, Long focusChapterId) {
        if (scripts == null || chapters == null) {
            return List.of();
        }
        ProjectScript script = scripts.findByProjectId(projectId).orElse(null);
        if (script == null) {
            return List.of();
        }
        List<ProjectScriptChapter> summaries = chapters.findSummaries(script.getId());
        if (summaries == null || summaries.isEmpty()) {
            return List.of();
        }
        List<ProjectScriptChapter> ordered = new ArrayList<>(summaries.size());
        if (focusChapterId != null) {
            summaries.stream()
                    .filter(ch -> Objects.equals(ch.getId(), focusChapterId))
                    .findFirst()
                    .ifPresent(ordered::add);
        }
        for (ProjectScriptChapter summary : summaries) {
            if (ordered.size() >= WorldVisualBibleConstants.MAX_BIBLE_CHAPTERS) {
                break;
            }
            boolean alreadyIncluded = ordered.stream().anyMatch(item -> Objects.equals(item.getId(), summary.getId()));
            if (!alreadyIncluded) {
                ordered.add(summary);
            }
        }
        List<PromptWorldBibleChapterContext> result = new ArrayList<>(ordered.size());
        for (ProjectScriptChapter summary : ordered) {
            ProjectScriptChapter full = chapters.findByIdAndScript(summary.getId(), script.getId()).orElse(summary);
            String excerpt = truncateOptional(full.getRawContent(), WorldVisualBibleConstants.MAX_BIBLE_CHAPTER_EXCERPT_CHARS);
            result.add(new PromptWorldBibleChapterContext(
                    full.getSortOrder(),
                    normalizeOptional(full.getTitle()),
                    truncateOptional(full.getSynopsis(), 300),
                    excerpt));
        }
        return List.copyOf(result);
    }

    /** 构建资产美术概念深化上下文：注入目标资产档案、章节原文摘录与同项目其他资产清单（用于防撞脸）。 */
    private PromptDraftContext assetConceptContext(
            long projectId,
            PromptDraftRequest request,
            PromptProjectContext projectContext,
            boolean autoApply) {
        ProjectAsset asset = assets.findAsset(projectId, request.assetId())
                .orElseThrow(PromptDraftService::invalidTarget);
        ProjectScriptChapter chapter = chapter(projectId, request.chapterId());
        List<ProjectAsset> projectAssets = assets.findProject(projectId);
        List<PromptAssetContext> siblingAssets = projectAssets == null
                ? List.of()
                : projectAssets.stream()
                        .filter(candidate -> !Objects.equals(candidate.getId(), asset.getId()))
                        .sorted(Comparator
                                .comparingInt((ProjectAsset candidate) -> candidate.getAssetKind() == asset.getAssetKind() ? 0 : 1)
                                .thenComparing(ProjectAsset::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                        .limit(PromptDraftConstants.MAX_SIBLING_ASSETS)
                        .map(PromptDraftService::toCompactSiblingAssetContext)
                        .toList();
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .chapter(chapterContext(chapter, asset.getDisplayName()))
                .asset(toAssetContext(asset))
                .targetAssetId(autoApply ? asset.getId() : null)
                .autoApply(autoApply ? Boolean.TRUE : null)
                .siblingAssets(siblingAssets)
                .references(List.of())
                .anchorVisuals(List.of())
                .shotAssets(List.of())
                .userInstruction(normalizeOptional(request.userInstruction()))
                .build();
    }

    /** 将项目资产转换为完整上下文投影（包含场景母子归属与空间方位）。 */
    private static PromptAssetContext toAssetContext(ProjectAsset asset) {
        return new PromptAssetContext(asset.getAssetKind(), new ProjectAssetContracts.Fields(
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
                asset.getMaterialDescription(),
                asset.getParentAssetId(),
                asset.getSpatialRelation()));
    }

    /** 将同项目其他资产裁剪为紧凑摘要投影，供概念设计师进行世界观协同或角色差异化对照。 */
    private static PromptAssetContext toCompactSiblingAssetContext(ProjectAsset asset) {
        return new PromptAssetContext(asset.getAssetKind(), new ProjectAssetContracts.Fields(
                asset.getDisplayName(),
                truncateOptional(asset.getOverview(), 180),
                normalizeOptional(asset.getRoleLabel()),
                truncateOptional(asset.getIdentityDescription(), 140),
                normalizeOptional(asset.getAgeGroup()),
                truncateOptional(asset.getAppearanceDescription(), 260),
                truncateOptional(asset.getCostumeDescription(), 260),
                truncateOptional(asset.getLocationDescription(), 140),
                truncateOptional(asset.getEnvironmentDescription(), 260),
                truncateOptional(asset.getLightingDescription(), 140),
                truncateOptional(asset.getMaterialDescription(), 160),
                asset.getParentAssetId(),
                truncateOptional(asset.getSpatialRelation(), 160)));
    }

    /** 构建资产图片类字段上下文：包含跨资产参考图与角色说明、关联场景拓扑上下文以及同资产一致性锚点图。 */
    private PromptDraftContext imageContext(
            long projectId,
            MangaProject project,
            PromptDraftRequest request,
            PromptProjectContext projectContext) {
        ProjectAsset asset = assets.findAsset(projectId, request.assetId())
                .orElseThrow(PromptDraftService::invalidTarget);
        AssetVisual stored = request.visualId() == null ? null : assets.findVisual(request.visualId())
                .filter(visual -> Objects.equals(visual.getProjectAssetId(), asset.getId()))
                .orElseThrow(PromptDraftService::invalidTarget);
        ImageDraft image = request.image() == null ? savedImage(Objects.requireNonNull(stored)) : request.image();
        if (image.visualKind().getAssetKind() != asset.getAssetKind()) {
            throw invalidTarget();
        }
        PromptAssetContext assetContext = toAssetContext(asset);
        ProjectScriptChapter chapter = chapter(projectId, request.chapterId());
        List<PromptReferenceContext> selectedReferences = references(projectId, project, asset, request.visualId(), image);
        List<PromptReferenceContext> anchorVisuals = selectedReferences.isEmpty()
                ? autoAnchorVisuals(asset, request.visualId())
                : List.of();
        List<PromptRelatedSceneContext> relatedScenes = resolveRelatedScenes(projectId, asset, image.visualKind());
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .chapter(chapterContext(chapter, asset.getDisplayName()))
                .asset(assetContext)
                .relatedScenes(relatedScenes)
                .references(selectedReferences)
                .anchorVisuals(anchorVisuals)
                .image(image)
                .shotAssets(List.of())
                .userInstruction(normalizeOptional(request.userInstruction()))
                .build();
    }

    /** 从已保存图片项还原包含参考角色的图片草稿参数。 */
    private ImageDraft savedImage(AssetVisual visual) {
        List<AssetVisualReference> savedRefs = assets.findReferences(List.of(visual.getId()));
        List<Long> referenceIds = savedRefs.stream()
                .map(AssetVisualReference::getReferenceVisualId)
                .toList();
        List<AssetVisualReferenceItem> referenceItems = savedRefs.stream()
                .map(ref -> new AssetVisualReferenceItem(ref.getReferenceVisualId(), ref.getReferenceRole()))
                .toList();
        return new ImageDraft(
                visual.getVisualKind(),
                visual.getPrompt(),
                visual.getNegativePrompt(),
                referenceIds,
                referenceItems,
                visual.getImageWidth(),
                visual.getImageHeight());
    }

    /** 校验并收集用户显式选择的同项目参考图提示词上下文（放开同资产限制并保留参考角色语义）。 */
    private List<PromptReferenceContext> references(
            long projectId,
            MangaProject project,
            ProjectAsset targetAsset,
            Long currentVisualId,
            ImageDraft image) {
        List<AssetVisualReferenceItem> requested = resolveRequestedReferenceItems(image);
        if (requested.isEmpty()) {
            return List.of();
        }
        List<Long> ids = requested.stream().map(AssetVisualReferenceItem::referenceVisualId).toList();
        if (ids.stream().distinct().count() != ids.size() || ids.stream().anyMatch(id -> id.equals(currentVisualId))) {
            throw invalidTarget();
        }
        List<AssetVisual> foundVisuals = assets.findVisualIds(ids);
        Set<Long> refAssetIds = foundVisuals.stream()
                .map(AssetVisual::getProjectAssetId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ProjectAsset> refAssetsById = assets.findProjectAssetsByIds(projectId, refAssetIds).stream()
                .collect(Collectors.toMap(ProjectAsset::getId, Function.identity()));
        Map<Long, AssetVisual> byId = foundVisuals.stream()
                .filter(visual -> refAssetsById.containsKey(visual.getProjectAssetId()))
                .collect(Collectors.toMap(AssetVisual::getId, Function.identity()));
        if (byId.size() != ids.size()) {
            throw invalidTarget();
        }
        Long styleAnchorVisualId = project == null ? null : project.getStyleAnchorVisualId();
        List<PromptReferenceContext> result = new ArrayList<>(requested.size());
        for (AssetVisualReferenceItem item : requested) {
            AssetVisual refVisual = byId.get(item.referenceVisualId());
            ProjectAsset refAsset = refAssetsById.get(refVisual.getProjectAssetId());
            boolean sameAsset = Objects.equals(refAsset.getId(), targetAsset.getId());
            boolean isStyleAnchor = Objects.equals(refVisual.getId(), styleAnchorVisualId);
            AssetReferenceRole role = AssetReferenceRole.resolveDefault(
                    item.role(), sameAsset, targetAsset.getAssetKind(), refAsset.getAssetKind(), isStyleAnchor);
            String promptSummary = sameAsset
                    ? refVisual.getPrompt()
                    : truncateOptional(stripStudioSheetBoilerplate(refVisual.getPrompt()),
                            WorldVisualBibleConstants.MAX_REFERENCE_PROMPT_SUMMARY_CHARS);
            result.add(new PromptReferenceContext(
                    refVisual.getVisualKind(),
                    refVisual.getDisplayName(),
                    promptSummary,
                    sameAsset ? refVisual.getNegativePrompt() : null,
                    refAsset.getAssetKind(),
                    refAsset.getDisplayName(),
                    role));
        }
        return List.copyOf(result);
    }

    /** 从图片草稿中提取带角色的参考列表，未传 references 时自动兼容 referenceVisualIds。 */
    private static List<AssetVisualReferenceItem> resolveRequestedReferenceItems(ImageDraft image) {
        if (image.references() != null && !image.references().isEmpty()) {
            return image.references();
        }
        if (image.referenceVisualIds() == null || image.referenceVisualIds().isEmpty()) {
            return List.of();
        }
        return image.referenceVisualIds().stream()
                .distinct()
                .map(id -> new AssetVisualReferenceItem(id, null))
                .toList();
    }

    /**
     * 为场景资产（或角色实景定妆图）收集关联场景上下文：
     * 优先按「归属母场景 → 同母场景兄弟场景 → 下属子场景 → 项目其他已建场景」排序并裁剪至安全上下文预算。
     */
    private List<PromptRelatedSceneContext> resolveRelatedScenes(
            long projectId,
            ProjectAsset targetAsset,
            AssetVisualKind visualKind) {
        boolean needsSceneContext = targetAsset.getAssetKind() == ProjectAssetKind.SCENE
                || visualKind == AssetVisualKind.CONTEXT;
        if (!needsSceneContext) {
            return List.of();
        }
        List<ProjectAsset> allScenes = assets.findProjectByKind(projectId, ProjectAssetKind.SCENE);
        if (allScenes == null || allScenes.isEmpty()) {
            return List.of();
        }
        Map<Long, ProjectAsset> scenesById = allScenes.stream()
                .collect(Collectors.toMap(ProjectAsset::getId, Function.identity()));
        List<ProjectAsset> prioritized = new ArrayList<>();
        List<String> relationTypes = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        if (targetAsset.getId() != null) {
            seen.add(targetAsset.getId());
        }
        Long parentId = targetAsset.getParentAssetId();
        if (parentId != null && scenesById.containsKey(parentId) && seen.add(parentId)) {
            prioritized.add(scenesById.get(parentId));
            relationTypes.add(WorldVisualBibleConstants.RELATION_PARENT_MASTER);
        }
        if (parentId != null) {
            for (ProjectAsset candidate : allScenes) {
                if (prioritized.size() >= WorldVisualBibleConstants.MAX_RELATED_SCENES) {
                    break;
                }
                if (Objects.equals(candidate.getParentAssetId(), parentId) && seen.add(candidate.getId())) {
                    prioritized.add(candidate);
                    relationTypes.add(WorldVisualBibleConstants.RELATION_SIBLING_SAME_AREA);
                }
            }
        }
        for (ProjectAsset candidate : allScenes) {
            if (prioritized.size() >= WorldVisualBibleConstants.MAX_RELATED_SCENES) {
                break;
            }
            if (targetAsset.getId() != null
                    && Objects.equals(candidate.getParentAssetId(), targetAsset.getId())
                    && seen.add(candidate.getId())) {
                prioritized.add(candidate);
                relationTypes.add(WorldVisualBibleConstants.RELATION_CHILD_LOCATION);
            }
        }
        for (ProjectAsset candidate : allScenes) {
            if (prioritized.size() >= WorldVisualBibleConstants.MAX_RELATED_SCENES) {
                break;
            }
            if (seen.add(candidate.getId())) {
                prioritized.add(candidate);
                relationTypes.add(WorldVisualBibleConstants.RELATION_PROJECT_SCENE);
            }
        }
        if (prioritized.isEmpty()) {
            return List.of();
        }
        Map<Long, List<AssetVisual>> visualsByScene = assets.findVisuals(
                        prioritized.stream().map(ProjectAsset::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(AssetVisual::getProjectAssetId));
        List<PromptRelatedSceneContext> related = new ArrayList<>(prioritized.size());
        for (int i = 0; i < prioritized.size(); i++) {
            ProjectAsset scene = prioritized.get(i);
            List<AssetVisual> sceneVisuals = visualsByScene.getOrDefault(scene.getId(), List.of());
            boolean hasGeneratedVisual = sceneVisuals.stream().anyMatch(v -> v.getCurrentArtifactId() != null);
            String visualAnchor = truncateOptional(
                    resolvePrimaryVisualPrompt(scene, sceneVisuals),
                    WorldVisualBibleConstants.MAX_RELATED_SCENE_VISUAL_CHARS);
            related.add(new PromptRelatedSceneContext(
                    relationTypes.get(i),
                    scene.getDisplayName(),
                    normalizeOptional(scene.getSpatialRelation()),
                    truncateOptional(scene.getLocationDescription(), 180),
                    truncateOptional(scene.getEnvironmentDescription(), 260),
                    truncateOptional(scene.getLightingDescription(), 140),
                    visualAnchor,
                    hasGeneratedVisual));
        }
        return List.copyOf(related);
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
        Integer recommendedSeconds = (request.field() == PromptDraftRequest.Field.VIDEO_PROMPT
                || request.field() == PromptDraftRequest.Field.SHOT_STAGING)
                ? VideoDurationAdvisor.recommendSeconds(shot.dialogue(), shot.durationSeconds(), shot.content())
                : null;
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .chapter(chapterContext(
                        chapter,
                        extractExcerptCue(shot.dialogue()),
                        extractExcerptCue(shot.content()),
                        shot.sceneName(),
                        shot.title()))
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
                .map(asset -> {
                    List<AssetVisual> assetVisuals = visualsByAssetId.getOrDefault(asset.getId(), List.of());
                    List<String> availableVisuals = summarizeAvailableVisuals(assetVisuals);
                    return PromptShotAssetContext.builder()
                            .kind(asset.getAssetKind())
                            .name(asset.getDisplayName())
                            .roleLabel(normalizeOptional(asset.getRoleLabel()))
                            .overview(truncateOptional(asset.getOverview(), 300))
                            .identity(truncateOptional(asset.getIdentityDescription(), 240))
                            .appearance(asset.getAppearanceDescription())
                            .costume(asset.getCostumeDescription())
                            .environment(asset.getEnvironmentDescription())
                            .lighting(asset.getLightingDescription())
                            .material(asset.getMaterialDescription())
                            .availableVisuals(availableVisuals.isEmpty() ? null : availableVisuals)
                            .primaryVisualPrompt(resolvePrimaryVisualPrompt(asset, assetVisuals))
                            .build();
                })
                .toList();
    }

    /** 汇总单个资产当前已创建的视觉设定图清单（包含名称、视觉类型与是否已有成图），供演出导演推荐挂载参考图。 */
    private static List<String> summarizeAvailableVisuals(List<AssetVisual> visuals) {
        if (visuals == null || visuals.isEmpty()) {
            return List.of();
        }
        return visuals.stream()
                .sorted(Comparator.comparing(AssetVisual::getId))
                .limit(6)
                .map(visual -> {
                    String title = StringUtils.hasText(visual.getDisplayName())
                            ? visual.getDisplayName().strip()
                            : (visual.getVisualKind() == null ? "视觉图" : visual.getVisualKind().getDisplayName());
                    String kind = visual.getVisualKind() == null ? "" : visual.getVisualKind().getDisplayName();
                    boolean generated = visual.getCurrentArtifactId() != null;
                    String suffix = generated ? "已生图" : "未生图";
                    return StringUtils.hasText(kind) && !title.equals(kind)
                            ? "%s（%s·%s）".formatted(title, kind, suffix)
                            : "%s（%s）".formatted(title, suffix);
                })
                .toList();
    }

    /** 解析资产用于镜头生图/视频一致性锚定的核心基准图精简摘要（剥离纯白棚拍/正交三视图等设定表样板，避免撑爆视频提示词）。 */
    private static String resolvePrimaryVisualPrompt(ProjectAsset asset, List<AssetVisual> visuals) {
        return visuals.stream()
                .filter(visual -> StringUtils.hasText(visual.getPrompt()) || StringUtils.hasText(visual.getPromptZh()))
                .min(Comparator.comparingInt((AssetVisual visual) -> anchorPriority(asset, visual))
                        .thenComparing(AssetVisual::getId))
                .map(visual -> StringUtils.hasText(visual.getPrompt()) ? visual.getPrompt() : visual.getPromptZh())
                .map(PromptDraftService::stripStudioSheetBoilerplate)
                .map(summary -> truncateOptional(summary, PromptDraftConstants.MAX_SHOT_ASSET_VISUAL_PROMPT_CHARS))
                .orElse(null);
    }

    /** 过滤资产设定表中与动态镜头无关的纯白底/正交布局/A字站姿模块，保留相貌、发型、服饰与材质核心锚点。 */
    private static String stripStudioSheetBoilerplate(String rawPrompt) {
        if (!StringUtils.hasText(rawPrompt)) {
            return null;
        }
        String[] lines = rawPrompt.strip().split("\\r?\\n");
        if (lines.length <= 1) {
            return rawPrompt.strip();
        }
        List<String> kept = new java.util.ArrayList<>(lines.length);
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.startsWith("[Framing & View]")
                    || trimmed.startsWith("[Background & Lighting]")
                    || trimmed.startsWith("[Pose & Action]")
                    || trimmed.startsWith("[Scene Purity]")
                    || trimmed.startsWith("【视图与构图】")
                    || trimmed.startsWith("【背景与打光】")
                    || trimmed.startsWith("【姿势与动作】")
                    || trimmed.startsWith("【空镜纯净约束】")) {
                continue;
            }
            kept.add(trimmed);
        }
        return kept.isEmpty() ? rawPrompt.strip() : String.join(" ", kept);
    }

    /** 按可选章节主键读取所属项目章节。 */
    private ProjectScriptChapter chapter(long projectId, Long chapterId) {
        return chapterId == null ? null : revisions.chapter(projectId, chapterId);
    }

    /** 围绕首个命中的原文线索截取有界章节原文摘录，优先定位到当前镜头对应的小说段落。 */
    private static PromptChapterContext chapterContext(ProjectScriptChapter chapter, String... cues) {
        if (chapter == null) {
            return null;
        }
        String source = chapter.getRawContent();
        if (source != null && source.length() > PromptDraftConstants.CHAPTER_EXCERPT_CHARS) {
            int match = -1;
            if (cues != null) {
                for (String cue : cues) {
                    if (StringUtils.hasText(cue)) {
                        int found = source.indexOf(cue.strip());
                        if (found >= 0) {
                            match = found;
                            break;
                        }
                    }
                }
            }
            int start = Math.max(0, match - PromptDraftConstants.CHAPTER_EXCERPT_BEFORE_MATCH);
            source = source.substring(start, Math.min(start + PromptDraftConstants.CHAPTER_EXCERPT_CHARS, source.length()));
        }
        return new PromptChapterContext(chapter.getTitle(), chapter.getSynopsis(), source);
    }

    /** 从对白或画面内容提取去标点后的短片段，用于精准定位章节原文对应段落。 */
    private static String extractExcerptCue(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        String cleaned = text.replaceAll("[「」『』“”\"'‘’《》【】（）()\\s]+", "");
        String[] segments = cleaned.split("[，。！？、；：:,.!?;]+");
        for (String segment : segments) {
            if (segment.length() >= 4) {
                return segment.substring(0, Math.min(segment.length(), 10));
            }
        }
        return cleaned.length() >= 4 ? cleaned.substring(0, Math.min(cleaned.length(), 10)) : null;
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
