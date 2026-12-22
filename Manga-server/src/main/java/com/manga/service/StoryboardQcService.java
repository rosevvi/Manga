package com.manga.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.QcDimension;
import com.manga.common.enums.QcReviewerType;
import com.manga.common.enums.QcRollbackStage;
import com.manga.common.enums.QcTargetType;
import com.manga.common.enums.QcVerdict;
import com.manga.common.enums.ShotMediaReviewStatus;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.dto.directing.StoryboardDirectingModels.QcBudgetPolicy;
import com.manga.dto.directing.StoryboardDirectingModels.QcEventCheckItem;
import com.manga.dto.directing.StoryboardDirectingModels.QcIssueItem;
import com.manga.dto.directing.StoryboardDirectingModels.SampledFramePoint;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTakeEvaluation;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.FrameSamplingPlanResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.QcHumanReviewRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.QcReviewView;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.QcVlmReviewRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.ShotBudgetGuardResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.VlmCalibrationReportResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.VlmDimensionCalibration;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.StoryboardQcReview;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotFrame;
import com.manga.entity.StoryboardShotTake;
import com.manga.repository.StoryboardDirectingRepository;
import com.manga.repository.StoryboardQcRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Manga 2.0（P3）事件驱动质量门禁、触发区间加密抽帧、熔断护栏与 VLM 辅助校准服务：
 * <ul>
 *   <li>强制执行 {@code hardGate=true} 关键事件一票否决（高美术分不可抵消叙事/动作硬伤）；</li>
 *   <li>根据检查维度自动路由回退返工阶段（S0–S5）；</li>
 *   <li>VLM 低置信度（&lt; 0.75）或未达校准门槛时自动转交人工复核，永不私自篡改已采纳媒体；</li>
 *   <li>持续基于人工盲审真值计算 VLM 整体与分维度误判率（FPR）、漏判率（FNR）与自动预警准入资格。</li>
 * </ul>
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardQcService {

    /** VLM 自动给出确定性 PASS/REJECT 的最低置信度门槛，低于此值一律转入人工复核。 */
    private static final double VLM_CONFIDENCE_FLOOR = 0.75;
    /** 供 VLM 读取本地单张关键帧的最大字节上限（8MB）。 */
    private static final int MAX_VLM_IMAGE_BYTES = 8 * 1024 * 1024;

    private final StoryboardDirectingRepository directingRepository;
    private final StoryboardQcRepository qcRepository;
    private final ProjectService projectService;
    private final ProjectRevisionService revisionService;
    private final MediaStorageService mediaStorageService;
    private final AiProviderConfigService aiConfigService;
    private final StoryboardFrameSamplingPlanner samplingPlanner;
    private final StoryboardRetryBudgetGuard budgetGuard;
    private final StoryboardVlmQcClient vlmClient;
    private final ChangeSetCodec codec;
    private final ObjectMapper objectMapper;

    /**
     * 为指定镜头（及可选候选视频）生成稀疏全片 + 触发区间加密抽帧计划。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param takeId 可选候选视频主键
     * @param userId 当前登录用户主键
     * @return 加密抽帧采样计划
     */
    @Transactional(readOnly = true)
    public FrameSamplingPlanResponse planFrameSampling(long projectId, long shotId, Long takeId, long userId) {
        projectService.requireAccessibleProject(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        StoryboardShotTake take = takeId == null ? null : requireShotTake(projectId, shotId, takeId);
        ShotContinuityState state = parseJson(shot.getContinuityStateJson(), ShotContinuityState.class, ShotContinuityState.empty());
        return samplingPlanner.plan(shot, take, state);
    }

    /**
     * 评估指定镜头当前是否允许继续生成候选重试（检测单镜次上限、整场费用上限与连续同类缺陷熔断）。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param userId 当前登录用户主键
     * @return 预算与熔断状态报告
     */
    @Transactional(readOnly = true)
    public ShotBudgetGuardResponse evaluateBudgetGuard(long projectId, long shotId, long userId) {
        projectService.requireAccessibleProject(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        StoryboardScene scene = shot.getSceneId() == null ? null
                : directingRepository.findScene(projectId, shot.getSceneId()).orElse(null);
        return budgetGuard.evaluate(projectId, shot, scene);
    }

    /**
     * 查询指定镜头（可选指定目标关键帧或候选视频）下的全部人工与 VLM 质检记录。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param targetType 可选审核对象类型
     * @param targetId 可选审核对象主键
     * @param userId 当前登录用户主键
     * @return 按时间倒序排列的审核记录视图列表
     */
    @Transactional(readOnly = true)
    public List<QcReviewView> listReviews(
            long projectId, long shotId, QcTargetType targetType, Long targetId, long userId) {
        projectService.requireAccessibleProject(projectId, userId);
        requireShot(projectId, shotId);
        return qcRepository.findByShot(projectId, shotId, targetType, targetId).stream()
                .map(this::toReviewView)
                .toList();
    }

    /**
     * 提交结构化人工质量门禁审核单：
     * 强制校验 {@code hardGate=true} 一票否决，自动推导回退阶段，并可选同步回写 Frame/Take 的审核状态与复盘统计。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 人工审核单请求
     * @return 持久化后的审核视图
     */
    @Transactional
    public QcReviewView submitHumanReview(
            long projectId, long shotId, long userId, String actor, QcHumanReviewRequest request) {
        revisionService.lock(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        verifyTargetExists(projectId, shotId, request.targetType(), request.targetId());

        List<QcEventCheckItem> checks = request.eventChecks() == null ? List.of() : request.eventChecks();
        List<QcIssueItem> issues = normalizeIssues(request.issues());
        List<SampledFramePoint> sampledFrames = request.sampledFrames() == null ? List.of() : request.sampledFrames();

        // 确定性硬规则：任意 hardGate=true 的必需事件未通过即一票否决，禁止放行 PASS。
        boolean hardGateFailed = checks.stream()
                .anyMatch(item -> Boolean.TRUE.equals(item.hardGate()) && Boolean.FALSE.equals(item.passed()));
        QcVerdict effectiveVerdict = hardGateFailed ? QcVerdict.REJECT : request.verdict();
        Integer firstFailureMs = resolveFirstFailureMs(request.firstFailureMs(), checks, issues);
        QcRollbackStage rollbackStage = resolveRollbackStage(request.recommendedRollbackStage(), issues,
                effectiveVerdict == QcVerdict.REJECT, request.targetType());

        StoryboardQcReview record = StoryboardQcReview.builder()
                .projectId(projectId)
                .sceneId(shot.getSceneId())
                .shotId(shotId)
                .targetType(request.targetType())
                .targetId(request.targetId())
                .reviewerType(QcReviewerType.HUMAN)
                .verdict(effectiveVerdict)
                .hardGateFailed(hardGateFailed)
                .firstFailureMs(firstFailureMs)
                .recommendedRollbackStage(rollbackStage)
                .eventChecksJson(codec.write(checks))
                .issuesJson(codec.write(issues))
                .sampledFramesJson(codec.write(sampledFrames))
                .summary(normalizeOptional(request.summary()))
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        qcRepository.insert(record);

        if (!Boolean.FALSE.equals(request.syncMediaReviewStatus())) {
            syncTargetMediaStatus(projectId, shotId, request.targetType(), request.targetId(),
                    effectiveVerdict, firstFailureMs, rollbackStage, checks, request.summary(), actor);
        }
        log.info("Human QC review saved projectId={} shotId={} target={}:{} verdict={} hardGateFailed={} rollback={}",
                projectId, shotId, request.targetType(), request.targetId(), effectiveVerdict, hardGateFailed, rollbackStage);
        return toReviewView(record);
    }

    /**
     * 触发多模态 VLM 辅助质检：
     * 自动解析关键帧图片或前端按触发区间截取的真实采样帧，调用已配置的多模态模型初筛；
     * 若触发硬门禁失败、低置信度或维度尚未通过校准，自动转为 {@code NEEDS_HUMAN_REVIEW} 提醒人工复核，不篡改已采用产物。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request VLM 质检请求
     * @return 持久化后的 VLM 审核记录视图
     */
    @Transactional
    public QcReviewView runVlmAssistedReview(
            long projectId, long shotId, long userId, String actor, QcVlmReviewRequest request) {
        var project = projectService.requireAccessibleProject(projectId, userId);
        StoryboardShot shot = requireShot(projectId, shotId);
        verifyTargetExists(projectId, shotId, request.targetType(), request.targetId());
        StoryboardScene scene = shot.getSceneId() == null ? null
                : directingRepository.findScene(projectId, shot.getSceneId()).orElse(null);
        ShotContinuityState state = parseJson(shot.getContinuityStateJson(), ShotContinuityState.class, ShotContinuityState.empty());

        ResolvedAiProviderConfig modelConfig = resolveVlmConfig(userId, request.configId());
        List<SampledFramePoint> resolvedFrames = resolveFramesForVlm(
                projectId, shotId, request.targetType(), request.targetId(), request.sampledFrames(), project.getOwnerUserId());
        if (resolvedFrames.isEmpty()) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID,
                    "缺少可供 VLM 审查的关键帧或视频采样帧，请先生成关键帧或在前端执行加密抽帧预览", HttpStatus.BAD_REQUEST);
        }

        StoryboardVlmQcClient.VlmInspectionResult raw = vlmClient.inspect(
                modelConfig, scene, shot, state, request.targetType(), resolvedFrames);
        List<QcEventCheckItem> checks = raw.eventChecks() == null ? List.of() : raw.eventChecks();
        List<QcIssueItem> issues = normalizeIssues(raw.issues());
        boolean hardGateFailed = checks.stream()
                .anyMatch(item -> Boolean.TRUE.equals(item.hardGate()) && Boolean.FALSE.equals(item.passed()));

        QcVerdict finalVerdict = raw.verdict();
        if (hardGateFailed) {
            finalVerdict = raw.confidence() >= VLM_CONFIDENCE_FLOOR ? QcVerdict.REJECT : QcVerdict.NEEDS_HUMAN_REVIEW;
        } else if (raw.confidence() < VLM_CONFIDENCE_FLOOR) {
            finalVerdict = QcVerdict.NEEDS_HUMAN_REVIEW;
        }

        Integer firstFailureMs = resolveFirstFailureMs(raw.firstFailureMs(), checks, issues);
        QcRollbackStage rollbackStage = resolveRollbackStage(raw.recommendedRollbackStage(), issues,
                finalVerdict != QcVerdict.PASS, request.targetType());

        // 标注各检出维度当前是否已通过人工标注校准，避免未校准 VLM 误导创作者。
        VlmCalibrationReportResponse calibration = computeCalibrationReport(projectId, shot.getSceneId(), userId);
        String summary = annotateCalibrationStatus(raw.summary(), issues, calibration, raw.confidence());

        // 持久化采样元数据（剥离超大 Base64 Data URI，只保留时间戳与原因避免数据库膨胀）。
        List<SampledFramePoint> storedFrames = resolvedFrames.stream()
                .map(f -> new SampledFramePoint(f.timestampMs(), f.reason(), f.relatedEvent(), f.hardGate(),
                        isDataUri(f.imageUrl()) ? null : f.imageUrl()))
                .toList();

        StoryboardQcReview record = StoryboardQcReview.builder()
                .projectId(projectId)
                .sceneId(shot.getSceneId())
                .shotId(shotId)
                .targetType(request.targetType())
                .targetId(request.targetId())
                .reviewerType(QcReviewerType.VLM)
                .verdict(finalVerdict)
                .hardGateFailed(hardGateFailed)
                .firstFailureMs(firstFailureMs)
                .recommendedRollbackStage(rollbackStage)
                .vlmModelName(raw.modelName())
                .confidence(BigDecimal.valueOf(raw.confidence()))
                .eventChecksJson(codec.write(checks))
                .issuesJson(codec.write(issues))
                .sampledFramesJson(codec.write(storedFrames))
                .summary(summary)
                .createdBy(actor)
                .updatedBy(actor)
                .build();
        qcRepository.insert(record);

        log.info("VLM QC review saved projectId={} shotId={} target={}:{} model={} verdict={} confidence={}",
                projectId, shotId, request.targetType(), request.targetId(), raw.modelName(), finalVerdict, raw.confidence());
        return toReviewView(record);
    }

    /**
     * 基于人工盲审真值与 VLM 辅助预测配对统计整体及分维度混淆矩阵（准确率、误判率 FPR、漏判率 FNR），
     * 并依据校准门槛判定哪些维度已达标允许自动预警。
     *
     * @param projectId 项目主键
     * @param sceneId 可选导演场次主键（为空时统计项目全局标注集）
     * @param userId 当前登录用户主键
     * @return VLM 校准统计报表
     */
    @Transactional(readOnly = true)
    public VlmCalibrationReportResponse computeCalibrationReport(long projectId, Long sceneId, long userId) {
        projectService.requireAccessibleProject(projectId, userId);
        StoryboardScene scene = sceneId == null ? null
                : directingRepository.findScene(projectId, sceneId).orElse(null);
        QcBudgetPolicy policy = budgetGuard.resolvePolicy(scene);

        List<StoryboardQcReview> allReviews = qcRepository.findByProjectAndScene(projectId, sceneId, null);
        // 每个目标产物取最新一条 HUMAN 与最新一条 VLM（查询已按 created_at DESC 排序）。
        Map<TargetKey, StoryboardQcReview> latestHuman = new LinkedHashMap<>();
        Map<TargetKey, StoryboardQcReview> latestVlm = new LinkedHashMap<>();
        int totalHuman = 0;
        int totalVlm = 0;
        for (StoryboardQcReview review : allReviews) {
            TargetKey key = new TargetKey(review.getTargetType(), review.getTargetId());
            if (review.getReviewerType() == QcReviewerType.HUMAN) {
                totalHuman++;
                latestHuman.putIfAbsent(key, review);
            } else if (review.getReviewerType() == QcReviewerType.VLM) {
                totalVlm++;
                latestVlm.putIfAbsent(key, review);
            }
        }

        Counters overall = new Counters();
        Map<QcDimension, Counters> byDimension = new EnumMap<>(QcDimension.class);
        for (QcDimension dim : QcDimension.values()) {
            byDimension.put(dim, new Counters());
        }

        for (Map.Entry<TargetKey, StoryboardQcReview> entry : latestHuman.entrySet()) {
            StoryboardQcReview human = entry.getValue();
            StoryboardQcReview vlm = latestVlm.get(entry.getKey());
            if (vlm == null || human.getVerdict() == QcVerdict.NEEDS_HUMAN_REVIEW) {
                continue;
            }
            boolean humanDefect = human.getVerdict() == QcVerdict.REJECT;
            overall.record(humanDefect, vlm.getVerdict());

            List<QcIssueItem> humanIssues = parseList(human.getIssuesJson(), new TypeReference<>() {});
            List<QcIssueItem> vlmIssues = parseList(vlm.getIssuesJson(), new TypeReference<>() {});
            for (QcDimension dim : QcDimension.values()) {
                boolean humanHasDim = humanDefect && humanIssues.stream().anyMatch(i -> i.dimension() == dim);
                boolean vlmHasDim = vlm.getVerdict() != QcVerdict.PASS && vlmIssues.stream().anyMatch(i -> i.dimension() == dim);
                if (vlm.getVerdict() == QcVerdict.NEEDS_HUMAN_REVIEW && (humanHasDim || vlmHasDim)) {
                    byDimension.get(dim).record(humanHasDim, QcVerdict.NEEDS_HUMAN_REVIEW);
                } else {
                    byDimension.get(dim).record(humanHasDim, vlmHasDim ? QcVerdict.REJECT : QcVerdict.PASS);
                }
            }
        }

        List<VlmDimensionCalibration> dimViews = new ArrayList<>();
        for (QcDimension dim : QcDimension.values()) {
            Counters c = byDimension.get(dim);
            Double acc = c.accuracy();
            Double fpr = c.falsePositiveRate();
            Double fnr = c.falseNegativeRate();
            boolean eligible = c.decidedSamples() >= policy.vlmMinSamplesPerDimension()
                    && acc != null && acc >= policy.vlmMinAccuracy()
                    && (fnr == null || fnr <= policy.vlmMaxFalseNegativeRate());
            String gateReason = buildGateReason(c, acc, fnr, policy, eligible);
            dimViews.add(new VlmDimensionCalibration(
                    dim, dim.getLabel(), c.paired, c.tp, c.tn, c.fp, c.fn, c.escalated,
                    acc, fpr, fnr, eligible, gateReason));
        }

        return new VlmCalibrationReportResponse(
                projectId,
                sceneId,
                totalHuman,
                totalVlm,
                overall.paired,
                overall.tp,
                overall.tn,
                overall.fp,
                overall.fn,
                overall.escalated,
                overall.accuracy(),
                overall.falsePositiveRate(),
                overall.falseNegativeRate(),
                policy,
                dimViews);
    }

    /** 同步将人工审核单结果回写至目标关键帧或候选视频（保留历史产物和裁切点）。 */
    private void syncTargetMediaStatus(
            long projectId,
            long shotId,
            QcTargetType targetType,
            long targetId,
            QcVerdict verdict,
            Integer firstFailureMs,
            QcRollbackStage rollbackStage,
            List<QcEventCheckItem> checks,
            String summary,
            String actor) {
        ShotMediaReviewStatus mediaStatus = verdict == QcVerdict.PASS
                ? ShotMediaReviewStatus.APPROVED
                : (verdict == QcVerdict.REJECT ? ShotMediaReviewStatus.REJECTED : ShotMediaReviewStatus.PENDING);
        if (targetType == QcTargetType.FRAME) {
            directingRepository.updateFrameReview(projectId, targetId, mediaStatus,
                    normalizeOptional(summary), verdict == QcVerdict.PASS, actor);
        } else {
            StoryboardShotTake take = requireShotTake(projectId, shotId, targetId);
            ShotTakeEvaluation prev = parseJson(take.getEvaluationJson(), ShotTakeEvaluation.class, null);
            int requiredCount = checks.size();
            int completedCount = (int) checks.stream().filter(c -> Boolean.TRUE.equals(c.passed())).count();
            ShotTakeEvaluation merged = new ShotTakeEvaluation(
                    prev != null ? prev.silentReadable() : (verdict == QcVerdict.PASS),
                    prev != null && StringUtils.hasText(prev.silentSummary()) ? prev.silentSummary() : normalizeOptional(summary),
                    prev != null ? prev.audioEvaluation() : null,
                    requiredCount > 0 ? Integer.valueOf(completedCount) : (prev != null ? prev.actionCompletedCount() : null),
                    requiredCount > 0 ? Integer.valueOf(requiredCount) : (prev != null ? prev.actionRequiredCount() : null),
                    firstFailureMs != null ? firstFailureMs : (prev != null ? prev.firstFailureMs() : null),
                    rollbackStage != null ? rollbackStage.name() : (prev != null ? prev.rollbackStage() : null),
                    prev != null ? prev.costCents() : null,
                    prev != null ? prev.machineDurationMs() : null,
                    prev != null ? prev.manualDurationMs() : null,
                    prev != null ? prev.note() : null);
            directingRepository.updateTakeReviewAndTrim(
                    projectId,
                    targetId,
                    Objects.requireNonNullElse(take.getTrimStartMs(), 0),
                    take.getTrimEndMs(),
                    take.getExperimentGroup(),
                    mediaStatus,
                    codec.write(merged),
                    verdict == QcVerdict.PASS,
                    actor);
        }
    }

    /** 解析 VLM 审查所需图片：关键帧直接读取存储产物，视频优先使用前端加密采样帧并支持回退首尾帧。 */
    private List<SampledFramePoint> resolveFramesForVlm(
            long projectId,
            long shotId,
            QcTargetType targetType,
            long targetId,
            List<SampledFramePoint> suppliedFrames,
            long ownerUserId) {
        List<SampledFramePoint> result = new ArrayList<>();
        if (suppliedFrames != null && !suppliedFrames.isEmpty()) {
            for (SampledFramePoint point : suppliedFrames) {
                if (!StringUtils.hasText(point.imageUrl())) continue;
                String resolved = resolveImageInputForVlm(point.imageUrl(), ownerUserId);
                if (StringUtils.hasText(resolved)) {
                    result.add(new SampledFramePoint(point.timestampMs(), point.reason(),
                            point.relatedEvent(), point.hardGate(), resolved));
                }
            }
            if (!result.isEmpty()) {
                return result;
            }
        }
        if (targetType == QcTargetType.FRAME) {
            StoryboardShotFrame frame = requireShotFrame(projectId, shotId, targetId);
            String url = resolveFrameUrl(frame);
            if (StringUtils.hasText(url)) {
                result.add(new SampledFramePoint(0, frame.getFrameRole().name(), "关键帧静态核查", true,
                        resolveImageInputForVlm(url, ownerUserId)));
            }
            return result;
        }
        // 视频未随请求附带采样帧时，回退取当前镜头已采纳首/尾帧做构图核查。
        StoryboardShot shot = requireShot(projectId, shotId);
        if (shot.getAdoptedFirstFrameId() != null) {
            directingRepository.findFrame(projectId, shot.getAdoptedFirstFrameId()).ifPresent(frame -> {
                String url = resolveFrameUrl(frame);
                if (StringUtils.hasText(url)) {
                    result.add(new SampledFramePoint(0, "FIRST_FRAME_FALLBACK", "已采纳首帧基线", true,
                            resolveImageInputForVlm(url, ownerUserId)));
                }
            });
        }
        if (shot.getAdoptedLastFrameId() != null) {
            directingRepository.findFrame(projectId, shot.getAdoptedLastFrameId()).ifPresent(frame -> {
                String url = resolveFrameUrl(frame);
                if (StringUtils.hasText(url)) {
                    result.add(new SampledFramePoint(4000, "LAST_FRAME_FALLBACK", "已采纳尾帧基线", false,
                            resolveImageInputForVlm(url, ownerUserId)));
                }
            });
        }
        return result;
    }

    private String resolveImageInputForVlm(String rawUrl, long ownerUserId) {
        String trimmed = rawUrl.strip();
        if (isDataUri(trimmed)) {
            return trimmed;
        }
        try {
            return mediaStorageService.resolveExternalMediaForProvider(trimmed, ownerUserId, false, MAX_VLM_IMAGE_BYTES).value();
        } catch (RuntimeException exception) {
            return trimmed;
        }
    }

    private String resolveFrameUrl(StoryboardShotFrame frame) {
        if (frame.getArtifactId() != null) {
            CreativeArtifact art = directingRepository.findArtifactsByIds(List.of(frame.getArtifactId())).get(frame.getArtifactId());
            if (art != null && StringUtils.hasText(art.getUrl())) {
                return art.getUrl();
            }
        }
        return frame.getMediaUrl();
    }

    private ResolvedAiProviderConfig resolveVlmConfig(long userId, Long configId) {
        if (configId != null) {
            return aiConfigService.resolveOwned(userId, configId, AiModelType.TEXT)
                    .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_VLM_UNAVAILABLE, HttpStatus.BAD_REQUEST));
        }
        return aiConfigService.resolveDefault(userId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_VLM_UNAVAILABLE, HttpStatus.BAD_REQUEST));
    }

    private String annotateCalibrationStatus(
            String baseSummary,
            List<QcIssueItem> issues,
            VlmCalibrationReportResponse calibration,
            double confidence) {
        List<String> notes = new ArrayList<>();
        if (StringUtils.hasText(baseSummary)) {
            notes.add(baseSummary.strip());
        }
        if (confidence < VLM_CONFIDENCE_FLOOR) {
            notes.add("置信度（" + Math.round(confidence * 100) + "%）低于 75% 门槛，已自动转人工复核");
        }
        if (issues != null && !issues.isEmpty() && calibration != null) {
            List<String> uncalibrated = issues.stream()
                    .map(QcIssueItem::dimension)
                    .filter(Objects::nonNull)
                    .distinct()
                    .filter(dim -> calibration.dimensions().stream()
                            .noneMatch(d -> d.dimension() == dim && d.autoWarnEligible()))
                    .map(QcDimension::getLabel)
                    .toList();
            if (!uncalibrated.isEmpty()) {
                notes.add("提示：" + String.join("、", uncalibrated) + " 维度尚未完成足够人工样本校准，当前结果仅供参考，请以人工验收为准");
            }
        }
        return String.join("；", notes);
    }

    private QcReviewView toReviewView(StoryboardQcReview entity) {
        return new QcReviewView(
                entity.getId(),
                entity.getProjectId(),
                entity.getSceneId(),
                entity.getShotId(),
                entity.getTargetType(),
                entity.getTargetId(),
                entity.getReviewerType(),
                entity.getVerdict(),
                Boolean.TRUE.equals(entity.getHardGateFailed()),
                entity.getFirstFailureMs(),
                entity.getRecommendedRollbackStage(),
                entity.getVlmModelName(),
                entity.getConfidence() == null ? null : entity.getConfidence().doubleValue(),
                parseList(entity.getEventChecksJson(), new TypeReference<>() {}),
                parseList(entity.getIssuesJson(), new TypeReference<>() {}),
                parseList(entity.getSampledFramesJson(), new TypeReference<>() {}),
                entity.getSummary(),
                entity.getCreatedAt(),
                entity.getCreatedBy());
    }

    private void verifyTargetExists(long projectId, long shotId, QcTargetType targetType, long targetId) {
        if (targetType == QcTargetType.FRAME) {
            requireShotFrame(projectId, shotId, targetId);
        } else {
            requireShotTake(projectId, shotId, targetId);
        }
    }

    private StoryboardShot requireShot(long projectId, long shotId) {
        return directingRepository.findShot(projectId, shotId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private StoryboardShotFrame requireShotFrame(long projectId, long shotId, long frameId) {
        return directingRepository.findFrame(projectId, frameId)
                .filter(f -> Objects.equals(f.getShotId(), shotId))
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_FRAME_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private StoryboardShotTake requireShotTake(long projectId, long shotId, long takeId) {
        return directingRepository.findTake(projectId, takeId)
                .filter(t -> Objects.equals(t.getShotId(), shotId))
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_TAKE_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private static List<QcIssueItem> normalizeIssues(List<QcIssueItem> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        return raw.stream().filter(Objects::nonNull).map(item -> {
            QcDimension dim = item.dimension() != null ? item.dimension() : QcDimension.MOTION_PROCESS;
            QcRollbackStage stage = item.recommendedRollbackStage() != null
                    ? item.recommendedRollbackStage() : dim.getDefaultRollbackStage();
            return new QcIssueItem(dim, item.timestampMs(),
                    StringUtils.hasText(item.severity()) ? item.severity().strip().toUpperCase() : "ERROR",
                    normalizeOptional(item.evidence()),
                    normalizeOptional(item.impact()),
                    stage);
        }).toList();
    }

    private static Integer resolveFirstFailureMs(
            Integer explicitMs, List<QcEventCheckItem> checks, List<QcIssueItem> issues) {
        if (explicitMs != null) return explicitMs;
        Integer fromIssue = issues.stream().map(QcIssueItem::timestampMs).filter(Objects::nonNull)
                .min(Integer::compareTo).orElse(null);
        if (fromIssue != null) return fromIssue;
        return checks.stream()
                .filter(c -> Boolean.FALSE.equals(c.passed()))
                .map(c -> c.observedAtMs() != null ? c.observedAtMs() : c.windowStartMs())
                .filter(Objects::nonNull)
                .min(Integer::compareTo)
                .orElse(null);
    }

    private static QcRollbackStage resolveRollbackStage(
            QcRollbackStage explicitStage, List<QcIssueItem> issues, boolean rejected, QcTargetType targetType) {
        if (explicitStage != null) return explicitStage;
        if (!issues.isEmpty()) {
            return issues.getFirst().recommendedRollbackStage();
        }
        if (!rejected) return null;
        return targetType == QcTargetType.FRAME ? QcRollbackStage.S3_KEYFRAME : QcRollbackStage.S4_ACTION_OR_MODEL;
    }

    private static String buildGateReason(
            Counters c, Double acc, Double fnr, QcBudgetPolicy policy, boolean eligible) {
        if (c.decidedSamples() < policy.vlmMinSamplesPerDimension()) {
            return "人工配对样本不足（" + c.decidedSamples() + "/" + policy.vlmMinSamplesPerDimension() + "），仅作参考";
        }
        if (eligible) {
            return "已达校准门槛，允许该维度自动预警";
        }
        if (fnr != null && fnr > policy.vlmMaxFalseNegativeRate()) {
            return "漏判率偏高（" + Math.round(fnr * 100) + "% > " + Math.round(policy.vlmMaxFalseNegativeRate() * 100)
                    + "%），须人工把关";
        }
        return "实测准确率未达标（" + (acc == null ? "—" : Math.round(acc * 100) + "%")
                + " < " + Math.round(policy.vlmMinAccuracy() * 100) + "%），暂不自动预警";
    }

    private static boolean isDataUri(String url) {
        return url != null && url.startsWith("data:image/");
    }

    private <T> T parseJson(String json, Class<T> type, T fallback) {
        if (!StringUtils.hasText(json)) return fallback;
        try {
            return codec.read(json, type);
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private <T> List<T> parseList(String json, TypeReference<List<T>> typeRef) {
        if (!StringUtils.hasText(json)) return List.of();
        try {
            return objectMapper.readValue(json, typeRef);
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private static String normalizeOptional(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }

    private record TargetKey(QcTargetType type, Long id) {
    }

    /** 单个维度的混淆矩阵计数器。 */
    private static final class Counters {
        int paired;
        int tp;
        int tn;
        int fp;
        int fn;
        int escalated;

        void record(boolean humanDefect, QcVerdict vlmVerdict) {
            paired++;
            if (vlmVerdict == QcVerdict.NEEDS_HUMAN_REVIEW) {
                escalated++;
                return;
            }
            boolean vlmDefect = vlmVerdict == QcVerdict.REJECT;
            if (humanDefect && vlmDefect) tp++;
            else if (!humanDefect && !vlmDefect) tn++;
            else if (!humanDefect) fp++;
            else fn++;
        }

        int decidedSamples() {
            return tp + tn + fp + fn;
        }

        Double accuracy() {
            int total = decidedSamples();
            return total == 0 ? null : round((double) (tp + tn) / total);
        }

        Double falsePositiveRate() {
            int actualPass = tn + fp;
            return actualPass == 0 ? null : round((double) fp / actualPass);
        }

        Double falseNegativeRate() {
            int actualDefect = tp + fn;
            return actualDefect == 0 ? null : round((double) fn / actualDefect);
        }

        private static double round(double value) {
            return Math.round(value * 1000.0) / 1000.0;
        }
    }
}
