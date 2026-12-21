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
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.exception.BusinessException;
import com.manga.dto.WorldVisualBible;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.entity.MangaProject;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.service.ProjectRevisionService;
import com.manga.service.WorldVisualBibleCodec;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.manga.agent.domain.CreativeOperationType.ENHANCE_ASSET_CONCEPT;
import static com.manga.agent.domain.CreativeOperationType.GENERATE_PROMPT_DRAFT;
import static com.manga.agent.domain.CreativeOperationType.GENERATE_SHOT_STAGING;
import static com.manga.agent.domain.CreativeOperationType.GENERATE_WORLD_BIBLE;

/**
 * 统一受理单字段提示词起草、概念深化、世界美术圣经更新与中英互译任务。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PromptDraftService {

    private final ProjectRevisionService revisions;
    private final CreativeRunRepository runs;
    private final CreativeStepRepository steps;
    private final ChangeSetCodec codec;
    /** Blueprint 编译依赖工具注册，受理服务按需延迟解析以避免循环依赖。 */
    private final ObjectProvider<RunAdmissionService> admission;
    private final PromptTranslationPersistenceService translationPersistence;
    private final WorldVisualBibleCodec worldVisualBibleCodec;
    private final AssetPromptContextBuilder assetContextBuilder;
    private final StoryboardPromptContextBuilder storyboardContextBuilder;
    private final WorldBiblePromptContextBuilder worldBibleContextBuilder;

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
            throw PromptContextSupport.invalidTarget();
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

    /** 按字段类型委派给对应的上下文构建器并受理创作 Run。 */
    private Result startInternal(
            long projectId,
            long userId,
            PromptDraftRequest request,
            boolean autoApply,
            String parentRunId) {
        if (!request.isTargetValid()) {
            throw PromptContextSupport.invalidTarget();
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
            context = worldBibleContextBuilder.buildWorldVisualBibleContext(projectId, request, projectContext, autoApply);
            operationType = GENERATE_WORLD_BIBLE;
        } else if (request.field() == PromptDraftRequest.Field.ASSET_PROFILE) {
            context = assetContextBuilder.buildAssetConceptContext(projectId, request, projectContext, autoApply);
            operationType = ENHANCE_ASSET_CONCEPT;
        } else if (request.field().isImage()) {
            context = assetContextBuilder.buildImageContext(projectId, project, request, projectContext);
            operationType = GENERATE_PROMPT_DRAFT;
        } else {
            context = storyboardContextBuilder.buildShotContext(projectId, request, projectContext);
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
            return PromptContextSupport.firstNonBlank(context.shot().title(), context.shot().sceneName());
        }
        return null;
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

    /** 构造对调用方公开的任务结果投影（双语字段起草与自动落库任务同步返回译文及持久化结果）。 */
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
                stepResult == null ? null : stepResult.persisted(),
                stepResult == null ? null : stepResult.persistError(),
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

    /** 计算请求对象规范化后的稳定 UUID 指纹。 */
    private String requestFingerprint(Object request) {
        return UUID.nameUUIDFromBytes(codec.write(request).getBytes(StandardCharsets.UTF_8)).toString();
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
            /** 自动保存任务（autoApply=true）是否已明确完成持久化（普通草稿任务为空）。 */
            @JsonInclude(JsonInclude.Include.NON_NULL)
            Boolean persisted,
            /** 自动保存未生效时的可读原因说明（成功或非自动保存任务为空）。 */
            @JsonInclude(JsonInclude.Include.NON_NULL)
            String persistError,
            /** 任务失败时的错误说明。 */
            String errorMessage
    ) {
        /** 兼容未携带中文译文与持久化状态的旧构造调用。 */
        public Result(String runId, CreativeRunStatus status, String value, String errorMessage) {
            this(runId, status, value, null, null, null, errorMessage);
        }

        /** 兼容未携带持久化状态的旧构造调用。 */
        public Result(String runId, CreativeRunStatus status, String value, String valueZh, String errorMessage) {
            this(runId, status, value, valueZh, null, null, errorMessage);
        }
    }
}
