package com.manga.service;

import com.manga.agent.application.CreativeIdentifierGenerator;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetStatus;
import com.manga.agent.config.CreativeRuntimeProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeRunTriggerSource;
import com.manga.agent.domain.CreativeStepStatus;
import com.manga.agent.domain.CreativeStepType;
import com.manga.agent.domain.CreativeWorkflowType;
import com.manga.agent.generation.GenerationConfigSnapshot;
import com.manga.agent.generation.GenerationJobSignal;
import com.manga.agent.generation.GenerationJobStatus;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.ImageGenerationConfigService;
import com.manga.agent.generation.ImageGenerationOption;
import com.manga.agent.generation.VideoGenerationChange;
import com.manga.agent.generation.VideoGenerationConfigService;
import com.manga.agent.generation.VideoGenerationMode;
import com.manga.agent.generation.VideoOutputOptions;
import com.manga.agent.generation.VideoOutputSettings;
import com.manga.agent.prompt.StoryboardVideoPromptCompiler;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.ShotFrameRole;
import com.manga.common.exception.BusinessException;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameCreateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileResponse;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeCreateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeView;
import com.manga.dto.directing.StoryboardDirectingModels.ReferenceAnchorItem;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.DispatchFrameGenerationRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.DispatchTakeGenerationRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.GenerationOptionsBundleResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.ShotReferencePlanResponse;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.CreativeChangeSet;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.entity.GenerationJob;
import com.manga.entity.MangaProject;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotFrame;
import com.manga.repository.CreativeChangeSetRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.GenerationJobRepository;
import com.manga.repository.StoryboardDirectingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Manga 2.0 导演工作台一键真实派发服务：
 * 直接复用平台既有的 {@code GenerationJobWorker}、并发限流、租约恢复与产物落盘回填链路，
 * 在派发前强制通过确定性参考图优先级门禁与 P3 熔断护栏，绝不静默降级为纯文生或丢弃首尾帧。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardDirectingDispatchService {

    private final StoryboardDirectingRepository directingRepository;
    private final StoryboardSceneService sceneService;
    private final StoryboardMediaLifecycleService mediaLifecycle;
    private final StoryboardRetryBudgetGuard budgetGuard;
    private final ImageGenerationConfigService imageConfigs;
    private final VideoGenerationConfigService videoConfigs;
    private final ProjectRevisionService revisionService;
    private final CreativeRunRepository runRepository;
    private final CreativeStepRepository stepRepository;
    private final CreativeChangeSetRepository changeSetRepository;
    private final GenerationJobRepository jobRepository;
    private final CreativeIdentifierGenerator idGenerator;
    private final CreativeRuntimeProperties runtimeProperties;
    private final ChangeSetCodec codec;
    private final ApplicationEventPublisher publisher;

    /**
     * 查询当前用户已启用的生图与生视频模型选项（含自定义视频能力覆盖），供 V2 工作台直接选型派发。
     *
     * @param userId 当前登录用户主键
     * @return 生图与生视频可用模型选项汇总
     */
    public GenerationOptionsBundleResponse listGenerationOptions(long userId) {
        List<ImageGenerationOption> images = imageConfigs.options(userId);
        List<ImageGenerationOption> videos = videoConfigs.options(userId);
        return new GenerationOptionsBundleResponse(images, videos);
    }

    /**
     * 在 V2 导演工作台一键派发真实首帧或尾帧异步生图作业：
     * 1) 执行参考图优先级与硬依赖检查（尾帧必须先有已采纳首帧）；
     * 2) 分模式编译静态关键帧提示词并规范化模型参数；
     * 3) 创建支撑 Run/Step/ChangeSet 与 {@code GenerationJob} 并唤醒 {@code GenerationJobWorker}；
     * 4) 立即登记绑定 {@code generation_job_id} 的新 {@code ShotFrame} 版本，作业转存完成后自动回填产物地址。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param userId 当前用户主键
     * @param actor 操作者标识
     * @param request 派发请求
     * @return 已绑定异步作业的关键帧视图
     */
    @Transactional
    public ShotFrameView dispatchFrame(
            long projectId, long shotId, long userId, String actor, DispatchFrameGenerationRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        ShotFrameRole role = Objects.requireNonNullElse(request.frameRole(), ShotFrameRole.FIRST);
        String target = role == ShotFrameRole.FIRST ? "FIRST_FRAME" : "LAST_FRAME";

        ShotReferencePlanResponse refPlan = mediaLifecycle.buildReferencePlan(projectId, shotId, target, userId);
        if (!refPlan.blockingErrors().isEmpty() && !Boolean.TRUE.equals(request.ignoreBlockingWarnings())) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                    String.join("；", refPlan.blockingErrors()), HttpStatus.BAD_REQUEST);
        }

        ShotPromptCompileResponse compiled = sceneService.compileShotPrompt(projectId, shotId, userId,
                new ShotPromptCompileRequest(target, shot.getDriveMode(), null, null, false,
                        !Boolean.FALSE.equals(request.chinese()), null));
        String effectivePrompt = StringUtils.hasText(request.promptOverride())
                ? request.promptOverride().strip() : compiled.finalProviderPrompt();

        ImageGenerationOption selectedOption = resolveImageOption(userId, request.provider(), request.configId());
        int[] dims = resolveImageDimensions(selectedOption, project.getAspectRatio(), request.width(), request.height());
        int width = dims[0];
        int height = dims[1];
        ImageGenerationChange canonical = imageConfigs.canonicalize(new ImageGenerationChange(
                shotId, selectedOption.provider(), selectedOption.configId(), selectedOption.model(),
                effectivePrompt, width, height, null), userId);

        GenerationJob job = enqueueDirectJob(
                project, shot, userId, actor,
                CreativeOperationType.GENERATE_SHOT_IMAGE,
                CreativeStepType.SHOT_IMAGE_PROPOSAL,
                ChangeSetKind.IMAGE_GENERATION,
                canonical.provider(),
                canonical.configId(),
                canonical.configSnapshot(),
                canonical,
                "V2 派发" + (role == ShotFrameRole.FIRST ? "首帧" : "尾帧") + "：" + shot.getShotNumber());

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("dispatchSource", "V2_WORKBENCH");
        snapshot.put("frameRole", role.name());
        snapshot.put("provider", canonical.provider().name());
        snapshot.put("model", canonical.model());
        snapshot.put("width", canonical.width());
        snapshot.put("height", canonical.height());
        snapshot.put("referencePlan", refPlan.references());
        snapshot.put("styleInjectionApplied", compiled.styleInjectionApplied());

        ShotFrameView created = mediaLifecycle.createFrame(projectId, shotId, userId, actor,
                new ShotFrameCreateRequest(
                        role,
                        job.getJobId(),
                        null,
                        null,
                        compiled.compiledDraft(),
                        effectivePrompt,
                        snapshot,
                        null,
                        Boolean.TRUE.equals(request.adoptImmediately())));
        publisher.publishEvent(new GenerationJobSignal(job.getJobId()));
        log.info("V2 frame generation dispatched projectId={} shotId={} role={} jobId={} frameId={}",
                projectId, shotId, role, job.getJobId(), created.id());
        return created;
    }

    /**
     * 在 V2 导演工作台一键派发真实异步视频生成作业：
     * 1) 强制校验 P3 预算/次数/同类缺陷熔断护栏（除非人工显式覆盖）；
     * 2) 严格检查参考图门禁，禁止静默丢弃尾帧或降级为文生；
     * 3) 分模式编译高信号动作提示词并装载已采纳首帧/尾帧/多图参考；
     * 4) 创建支撑运行与 {@code GenerationJob}，唤醒异步 Worker 并登记带独立裁切点的候选 Take。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param userId 当前用户主键
     * @param actor 操作者标识
     * @param request 派发请求
     * @return 已绑定异步作业的候选视频视图
     */
    @Transactional
    public ShotTakeView dispatchTake(
            long projectId, long shotId, long userId, String actor, DispatchTakeGenerationRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        var scene = shot.getSceneId() == null ? null
                : directingRepository.findScene(projectId, shot.getSceneId()).orElse(null);

        if (!Boolean.TRUE.equals(request.bypassBudgetGuard())) {
            budgetGuard.requireAllowed(projectId, shot, scene);
        }

        ShotDriveMode driveMode = request.driveMode() != null
                ? request.driveMode()
                : Objects.requireNonNullElse(shot.getDriveMode(), ShotDriveMode.I2V);
        ShotReferencePlanResponse refPlan = mediaLifecycle.buildReferencePlan(projectId, shotId, "VIDEO", userId);
        if (!refPlan.blockingErrors().isEmpty() && !Boolean.TRUE.equals(request.ignoreBlockingWarnings())) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                    String.join("；", refPlan.blockingErrors()), HttpStatus.BAD_REQUEST);
        }

        ImageGenerationOption selectedVideoOption = resolveVideoOption(userId, request.configId());
        VideoOutputOptions videoCaps = selectedVideoOption == null ? null : selectedVideoOption.videoOutput();
        int minSec = videoCaps != null ? videoCaps.minSeconds() : 4;
        int maxSec = videoCaps != null ? videoCaps.maxSeconds() : 15;
        int rawAutoSeconds = shot.getGenerationDurationMs() != null && shot.getGenerationDurationMs() > 0
                ? Math.round(shot.getGenerationDurationMs() / 1000.0f)
                : Objects.requireNonNullElse(shot.getDurationSeconds(), 5);
        int seconds = request.seconds() != null
                ? request.seconds()
                : Math.max(minSec, Math.min(maxSec, rawAutoSeconds));
        Boolean effectiveAudio = (videoCaps != null && !videoCaps.supportsAudio()) ? null : request.nativeAudio();
        Integer effectiveSeed = (videoCaps != null && !videoCaps.supportsSeed()) ? null : request.seed();
        boolean nativeAudio = Boolean.TRUE.equals(effectiveAudio);

        ShotPromptCompileResponse compiled = sceneService.compileShotPrompt(projectId, shotId, userId,
                new ShotPromptCompileRequest("VIDEO", driveMode, seconds, request.configId(),
                        nativeAudio, !Boolean.FALSE.equals(request.chinese()), null));
        String effectivePrompt = StringUtils.hasText(request.promptOverride())
                ? request.promptOverride().strip() : compiled.finalProviderPrompt();

        VideoGenerationMode providerMode = StoryboardVideoPromptCompiler.toProviderMode(driveMode);
        String firstFrameRef = null;
        String lastFrameRef = null;
        List<String> referenceImages = null;

        if (providerMode == VideoGenerationMode.KEYFRAME) {
            firstFrameRef = resolveStoredFrameUrl(projectId, shot.getAdoptedFirstFrameId());
            if (driveMode == ShotDriveMode.FLF2V) {
                lastFrameRef = resolveStoredFrameUrl(projectId, shot.getAdoptedLastFrameId());
            }
            if (!StringUtils.hasText(firstFrameRef)) {
                throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                        "I2V/FLF2V 模式缺少已采纳首帧地址，请先生成并采纳首帧", HttpStatus.BAD_REQUEST);
            }
            if (driveMode == ShotDriveMode.FLF2V && !StringUtils.hasText(lastFrameRef)) {
                throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                        "FLF2V 模式缺少已采纳尾帧地址，请补生成尾帧或改切 I2V", HttpStatus.BAD_REQUEST);
            }
        } else if (providerMode == VideoGenerationMode.REFERENCE) {
            referenceImages = collectStoredReferenceUrls(projectId, refPlan.references());
            if (referenceImages.isEmpty()) {
                throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                        "参考图驱动模式缺少可用场景或角色设定图，请先补齐资产参考图", HttpStatus.BAD_REQUEST);
            }
        }

        String aspectRatio = StringUtils.hasText(request.aspectRatio())
                ? request.aspectRatio().strip()
                : (StringUtils.hasText(project.getAspectRatio()) ? project.getAspectRatio().strip() : "16:9");
        String defaultResolution = (videoCaps != null && videoCaps.resolutions() != null && !videoCaps.resolutions().isEmpty())
                ? videoCaps.resolutions().get(0)
                : "720P";
        VideoOutputSettings outputSettings = (StringUtils.hasText(request.resolution()) || effectiveAudio != null || effectiveSeed != null)
                ? new VideoOutputSettings(
                        StringUtils.hasText(request.resolution()) ? request.resolution().strip() : defaultResolution,
                        effectiveAudio,
                        effectiveSeed,
                        null)
                : null;

        VideoGenerationChange canonical = videoConfigs.canonicalize(new VideoGenerationChange(
                shotId,
                request.configId(),
                effectivePrompt,
                seconds,
                aspectRatio,
                null,
                null,
                providerMode,
                firstFrameRef,
                lastFrameRef,
                referenceImages,
                null,
                outputSettings), userId);

        GenerationProviderKey providerKey = switch (canonical.configSnapshot().providerType()) {
            case AGNES -> GenerationProviderKey.AGNES;
            case MINIMAX -> GenerationProviderKey.MINIMAX;
            case VECTRON_MINIMAX -> GenerationProviderKey.VECTRON_MINIMAX;
            case APIMART -> GenerationProviderKey.APIMART;
            default -> throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
        };

        GenerationJob job = enqueueDirectJob(
                project, shot, userId, actor,
                CreativeOperationType.GENERATE_SHOT_VIDEO,
                CreativeStepType.VIDEO_PROPOSAL,
                ChangeSetKind.VIDEO_GENERATION,
                providerKey,
                canonical.configId(),
                canonical.configSnapshot(),
                canonical,
                "V2 派发视频(" + driveMode + ")：" + shot.getShotNumber());

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("dispatchSource", "V2_WORKBENCH");
        snapshot.put("driveMode", driveMode.name());
        snapshot.put("providerMode", providerMode.name());
        snapshot.put("provider", providerKey.name());
        snapshot.put("model", canonical.model());
        snapshot.put("seconds", canonical.seconds());
        snapshot.put("aspectRatio", canonical.aspectRatio());
        snapshot.put("nativeAudio", nativeAudio);
        snapshot.put("firstFrameRef", firstFrameRef);
        snapshot.put("lastFrameRef", lastFrameRef);
        snapshot.put("referenceCount", referenceImages == null ? 0 : referenceImages.size());
        snapshot.put("styleInjectionApplied", compiled.styleInjectionApplied());

        int trimStartMs = Objects.requireNonNullElse(request.trimStartMs(), 0);
        Integer trimEndMs = request.trimEndMs() != null
                ? request.trimEndMs()
                : (shot.getEditDurationMs() != null && shot.getEditDurationMs() > trimStartMs
                        ? shot.getEditDurationMs() : seconds * 1000);

        ShotTakeView created = mediaLifecycle.createTake(projectId, shotId, userId, actor,
                new ShotTakeCreateRequest(
                        StringUtils.hasText(request.experimentGroup()) ? request.experimentGroup().strip() : "PROD",
                        driveMode,
                        job.getJobId(),
                        null,
                        null,
                        providerKey.name(),
                        canonical.model(),
                        seconds,
                        trimStartMs,
                        trimEndMs,
                        compiled.compiledDraft(),
                        effectivePrompt,
                        snapshot,
                        null,
                        Boolean.TRUE.equals(request.adoptImmediately()),
                        Boolean.TRUE.equals(request.bypassBudgetGuard())));
        publisher.publishEvent(new GenerationJobSignal(job.getJobId()));
        log.info("V2 video generation dispatched projectId={} shotId={} driveMode={} jobId={} takeId={}",
                projectId, shotId, driveMode, job.getJobId(), created.id());
        return created;
    }

    /** 统一创建支撑 Run/Step/ChangeSet 与 GenerationJob（完全复用现有 Worker 调度与并发控制）。 */
    private GenerationJob enqueueDirectJob(
            MangaProject project,
            StoryboardShot shot,
            long userId,
            String actor,
            CreativeOperationType operationType,
            CreativeStepType stepType,
            ChangeSetKind changeSetKind,
            GenerationProviderKey provider,
            Long configId,
            GenerationConfigSnapshot configSnapshot,
            Object canonicalPayload,
            String targetLabel) {
        LocalDateTime now = LocalDateTime.now();
        String runId = idGenerator.nextRunId();
        String stepId = idGenerator.nextStepId();
        String changeSetId = "cs-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        String jobId = UUID.randomUUID().toString();
        String payloadJson = codec.write(canonicalPayload);

        CreativeRun run = CreativeRun.builder()
                .runId(runId)
                .requestId("v2-" + UUID.randomUUID())
                .requestFingerprint(UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""))
                .userId(userId)
                .projectId(project.getId())
                .autoApplyChanges(true)
                .autoApproveRiskyChanges(true)
                .engineVersion(runtimeProperties.engineVersion())
                .workflowType(CreativeWorkflowType.fromOperation(operationType))
                .workflowVersion(runtimeProperties.workflowVersion())
                .permissionPolicy(AgentPermissionPolicy.CONFIRM_SIDE_EFFECTS)
                .triggerSource(CreativeRunTriggerSource.MANUAL)
                .operationType(operationType)
                .targetType(CreativeResourceType.STORYBOARD_SHOT)
                .targetId(shot.getId())
                .targetLabel(targetLabel)
                .status(CreativeRunStatus.WAITING)
                .ownerEpoch(0L)
                .deadlineAt(now.plus(runtimeProperties.executionTimeout(operationType)))
                .nextSequence(1L)
                .projectedThroughSequence(0L)
                .stateGeneration(1L)
                .startedAt(now)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        runRepository.create(run);

        CreativeStep step = CreativeStep.builder()
                .stepId(stepId)
                .runId(runId)
                .stepType(stepType)
                .status(CreativeStepStatus.WAITING_JOB)
                .scheduleVersion(1L)
                .ownerEpoch(0L)
                .attemptNo(1)
                .maxAttempts(1)
                .inputJson(payloadJson)
                .baseProjectRevision(project.getRevision())
                .delegationDepth(0)
                .delegationRound(0)
                .reservedEpoch(-1L)
                .startedAt(now)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        stepRepository.create(step);

        CreativeChangeSet changeSet = CreativeChangeSet.builder()
                .changeSetId(changeSetId)
                .runId(runId)
                .stepId(stepId)
                .userId(userId)
                .projectId(project.getId())
                .chapterId(shot.getChapterId())
                .kind(changeSetKind)
                .schemaVersion(1)
                .instruction(targetLabel)
                .status(ChangeSetStatus.APPLIED)
                .baseProjectRevision(project.getRevision())
                .beforeJson(codec.write(shot))
                .payloadJson(payloadJson)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        changeSetRepository.create(changeSet);

        GenerationJob job = GenerationJob.builder()
                .jobId(jobId)
                .runId(runId)
                .stepId(stepId)
                .changeSetId(changeSetId)
                .userId(userId)
                .projectId(project.getId())
                .shotId(shot.getId())
                .provider(provider)
                .configId(configId)
                .configSnapshotJson(configSnapshot == null ? null : codec.write(configSnapshot))
                .requestJson(payloadJson)
                .status(GenerationJobStatus.PENDING_SUBMISSION)
                .ownerEpoch(0L)
                .cancelRequested(false)
                .attempts(0)
                .nextActionAt(now)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        jobRepository.create(job);
        return jobRepository.find(jobId).orElse(job);
    }

    private ImageGenerationOption resolveImageOption(long userId, GenerationProviderKey provider, Long configId) {
        List<ImageGenerationOption> options = imageConfigs.options(userId);
        if (configId != null) {
            return options.stream()
                    .filter(opt -> Objects.equals(opt.configId(), configId))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                            "所选生图模型配置不可用", HttpStatus.BAD_REQUEST));
        }
        if (provider != null) {
            return options.stream()
                    .filter(opt -> opt.provider() == provider)
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                            "未找到对应的生图供应商配置", HttpStatus.BAD_REQUEST));
        }
        return options.stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                        "尚未配置可用的生图模型", HttpStatus.BAD_REQUEST));
    }

    /** 查找目标视频配置对应的能力选项，未指定 configId 时取用户默认首项。 */
    private ImageGenerationOption resolveVideoOption(long userId, Long configId) {
        List<ImageGenerationOption> options = videoConfigs.options(userId);
        if (configId != null) {
            return options.stream()
                    .filter(opt -> Objects.equals(opt.configId(), configId))
                    .findFirst()
                    .orElse(null);
        }
        return options.stream().findFirst().orElse(null);
    }

    /**
     * 按所选生图供应商原生支持的尺寸清单与项目画幅自动选取合法宽高，避免传入供应商不支持的默认像素尺寸。
     */
    static int[] resolveImageDimensions(
            ImageGenerationOption option, String projectAspectRatio, Integer requestedWidth, Integer requestedHeight) {
        if (requestedWidth != null && requestedWidth >= 512 && requestedHeight != null && requestedHeight >= 512) {
            return new int[]{requestedWidth, requestedHeight};
        }
        double targetRatio = parseAspectRatio(projectAspectRatio);
        int bestW = 1536;
        int bestH = 1024;
        double bestDiff = Double.MAX_VALUE;
        long bestArea = -1L;
        if (option != null && option.sizes() != null) {
            for (String token : option.sizes()) {
                int[] parsed = parseDimensionToken(token);
                if (parsed == null) continue;
                double diff = Math.abs((double) parsed[0] / parsed[1] - targetRatio);
                long area = (long) parsed[0] * parsed[1];
                if (diff < bestDiff - 1e-6 || (Math.abs(diff - bestDiff) <= 1e-6 && area > bestArea)) {
                    bestDiff = diff;
                    bestArea = area;
                    bestW = parsed[0];
                    bestH = parsed[1];
                }
            }
        }
        return new int[]{bestW, bestH};
    }

    private static double parseAspectRatio(String raw) {
        if (StringUtils.hasText(raw) && raw.contains(":")) {
            String[] parts = raw.strip().split(":");
            if (parts.length == 2) {
                try {
                    double w = Double.parseDouble(parts[0].strip());
                    double h = Double.parseDouble(parts[1].strip());
                    if (w > 0 && h > 0) return w / h;
                } catch (NumberFormatException ignored) {
                    // 回退默认 16:9
                }
            }
        }
        return 16.0 / 9.0;
    }

    private static int[] parseDimensionToken(String token) {
        if (!StringUtils.hasText(token)) return null;
        String[] parts = token.strip().toLowerCase().split("x");
        if (parts.length != 2) return null;
        try {
            int w = Integer.parseInt(parts[0].strip());
            int h = Integer.parseInt(parts[1].strip());
            return (w >= 512 && h >= 512) ? new int[]{w, h} : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String resolveStoredFrameUrl(long projectId, Long frameId) {
        if (frameId == null) return null;
        StoryboardShotFrame frame = directingRepository.findFrame(projectId, frameId).orElse(null);
        if (frame == null) return null;
        if (frame.getArtifactId() != null) {
            CreativeArtifact art = directingRepository.findArtifactsByIds(List.of(frame.getArtifactId()))
                    .get(frame.getArtifactId());
            if (art != null && StringUtils.hasText(art.getUrl())) {
                return art.getUrl();
            }
        }
        return frame.getMediaUrl();
    }

    private List<String> collectStoredReferenceUrls(long projectId, List<ReferenceAnchorItem> anchors) {
        if (anchors == null || anchors.isEmpty()) return List.of();
        List<Long> artifactIds = anchors.stream()
                .map(ReferenceAnchorItem::artifactId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, CreativeArtifact> arts = directingRepository.findArtifactsByIds(artifactIds);
        List<String> urls = new ArrayList<>();
        for (ReferenceAnchorItem item : anchors) {
            if (item.artifactId() != null && arts.containsKey(item.artifactId())) {
                String url = arts.get(item.artifactId()).getUrl();
                if (StringUtils.hasText(url) && !urls.contains(url)) {
                    urls.add(url);
                }
            }
        }
        return urls;
    }

    private StoryboardShot requireShot(long projectId, long shotId) {
        return directingRepository.findShot(projectId, shotId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND));
    }
}
