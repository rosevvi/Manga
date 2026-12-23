package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.MotionDifficulty;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.directing.StoryboardAudioMotionContracts.MotionModeRoiRow;
import com.manga.dto.directing.StoryboardAudioMotionContracts.MotionRefAttachRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.SceneMotionRoiResponse;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeView;
import com.manga.dto.directing.StoryboardDirectingModels.MotionRefMeta;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTakeEvaluation;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationJob;
import com.manga.entity.MangaProject;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotTake;
import com.manga.repository.StoryboardDirectingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * P5 L4/L5 复杂动作可控层服务：
 * 负责将动作/运镜参考视频、姿态关键帧或浏览器 3D 白模预演结果挂载至候选视频，
 * 校验运镜控制源互斥规则（避免参考视频运镜与文字运镜指令冲突），并量化对比可控模式与常规 I2V/FLF2V 的投入产出比（ROI）。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StoryboardMotionControlService {

    private static final Set<String> VALID_SOURCE_TYPES = Set.of("REFERENCE_VIDEO", "POSE_SEQUENCE", "WHITEBOX_3D");

    private final StoryboardDirectingRepository repository;
    private final ProjectService projectService;
    private final ProjectRevisionService revisionService;
    private final MediaStorageService mediaStorageService;
    private final StoryboardMediaLifecycleService mediaLifecycle;
    private final ChangeSetCodec codec;

    /**
     * 为指定候选视频挂载动作参考视频、姿态序列或轻量 3D 白模预演元数据。
     *
     * @param projectId 项目主键
     * @param shotId 分镜主键
     * @param takeId 候选视频主键
     * @param userId 当前登录用户主键
     * @param actor 操作者标识
     * @param request 动作控制挂载请求
     * @return 更新后的候选视频视图
     */
    @Transactional
    public ShotTakeView attachMotionReference(
            long projectId, long shotId, long takeId, long userId, String actor, MotionRefAttachRequest request) {
        MangaProject project = revisionService.lock(projectId, userId);
        StoryboardShot shot = repository.findShot(projectId, shotId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND));
        repository.findTake(projectId, takeId)
                .filter(item -> Objects.equals(item.getShotId(), shotId))
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_TAKE_NOT_FOUND, HttpStatus.NOT_FOUND));

        MotionRefMeta meta = normalizeMotionMeta(request.motionRefMeta());
        String normalizedUrl = StringUtils.hasText(request.motionRefUrl())
                ? mediaStorageService.normalizeStoredMediaReference(request.motionRefUrl()) : null;
        ShotDriveMode nextMode = !Boolean.FALSE.equals(request.switchToMotionRefMode())
                ? ShotDriveMode.MOTION_REF : null;

        repository.updateTakeMotionRef(projectId, takeId, nextMode, normalizedUrl, codec.write(meta), actor);
        log.info("P5 motion reference attached projectId={} shotId={} takeId={} sourceType={} weight={}",
                projectId, shotId, takeId, meta.sourceType(), meta.controlWeight());

        StoryboardShotTake refreshedTake = repository.findTake(projectId, takeId).orElseThrow();
        GenerationJob job = refreshedTake.getGenerationJobId() == null ? null
                : repository.findJobSummariesByIds(List.of(refreshedTake.getGenerationJobId())).get(refreshedTake.getGenerationJobId());
        CreativeArtifact art = refreshedTake.getArtifactId() == null ? null
                : repository.findArtifactsByIds(List.of(refreshedTake.getArtifactId())).get(refreshedTake.getArtifactId());
        return mediaLifecycle.toTakeView(refreshedTake, shot, job, art, project.getOwnerUserId());
    }

    /**
     * 汇总指定场次中 L4/L5 复杂动作（或全量样本）在可控模式（MOTION_REF / POSE / WHITEBOX_3D）
     * 与常规 I2V / FLF2V 之间的采用率、动作完成率与每秒成片成本 ROI 对比报表。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param userId 当前登录用户主键
     * @return L4/L5 投入产出对比报表与推荐结论
     */
    @Transactional(readOnly = true)
    public SceneMotionRoiResponse summarizeMotionRoi(long projectId, long sceneId, long userId) {
        projectService.requireAccessibleProject(projectId, userId);
        StoryboardScene scene = repository.findScene(projectId, sceneId)
                .orElseThrow(() -> new BusinessException(ProjectResponseCode.STORYBOARD_SCENE_NOT_FOUND, HttpStatus.NOT_FOUND));
        List<StoryboardShot> allShots = repository.findShotsByScenes(projectId, List.of(sceneId));
        List<StoryboardShot> complexShots = allShots.stream()
                .filter(s -> s.getMotionDifficulty() == MotionDifficulty.L4 || s.getMotionDifficulty() == MotionDifficulty.L5)
                .toList();
        List<StoryboardShot> targetShots = complexShots.isEmpty() ? allShots : complexShots;
        if (targetShots.isEmpty()) {
            return new SceneMotionRoiResponse(sceneId, scene.getTitle(), 0, List.of(),
                    "当前场次尚未创建分镜，无法评估 L4/L5 动作控制投入产出比");
        }

        Map<Long, Long> adoptedByShot = targetShots.stream()
                .filter(s -> s.getAdoptedTakeId() != null)
                .collect(Collectors.toMap(StoryboardShot::getId, StoryboardShot::getAdoptedTakeId));
        List<StoryboardShotTake> takes = repository.findTakesByShots(
                projectId, targetShots.stream().map(StoryboardShot::getId).toList());

        Map<String, List<StoryboardShotTake>> buckets = new LinkedHashMap<>();
        for (StoryboardShotTake take : takes) {
            String bucket = resolveModeBucket(take);
            buckets.computeIfAbsent(bucket, k -> new ArrayList<>()).add(take);
        }

        List<MotionModeRoiRow> rows = new ArrayList<>();
        MotionModeRoiRow bestControlled = null;
        MotionModeRoiRow bestBaseline = null;

        for (Map.Entry<String, List<StoryboardShotTake>> entry : buckets.entrySet()) {
            List<StoryboardShotTake> group = entry.getValue();
            int total = group.size();
            int adopted = 0;
            int silentPass = 0;
            int silentMeasured = 0;
            int actionDone = 0;
            int actionReq = 0;
            int totalCostCents = 0;
            long totalManualMs = 0;
            long adoptedMs = 0;

            for (StoryboardShotTake take : group) {
                if (Objects.equals(adoptedByShot.get(take.getShotId()), take.getId())) {
                    adopted++;
                    adoptedMs += effectiveDurationMs(take);
                }
                ShotTakeEvaluation eval = parseJson(take.getEvaluationJson(), ShotTakeEvaluation.class);
                if (eval != null) {
                    if (eval.silentReadable() != null) {
                        silentMeasured++;
                        if (Boolean.TRUE.equals(eval.silentReadable())) silentPass++;
                    }
                    if (eval.actionRequiredCount() != null && eval.actionRequiredCount() > 0) {
                        actionReq += eval.actionRequiredCount();
                        actionDone += Math.min(eval.actionRequiredCount(), Objects.requireNonNullElse(eval.actionCompletedCount(), 0));
                    }
                    totalCostCents += Objects.requireNonNullElse(eval.costCents(), 0);
                    totalManualMs += Objects.requireNonNullElse(eval.manualDurationMs(), 0L);
                }
            }
            Double adoptionRate = total == 0 ? null : round3((double) adopted / total);
            Double silentRate = silentMeasured == 0 ? null : round3((double) silentPass / silentMeasured);
            Double actionRate = actionReq == 0 ? null : round3((double) actionDone / actionReq);
            Double costPerAdoptedSec = adoptedMs <= 0 ? null : round3(totalCostCents / (adoptedMs / 1000.0));
            long avgManual = total == 0 ? 0L : Math.round((double) totalManualMs / total);

            MotionModeRoiRow row = new MotionModeRoiRow(
                    entry.getKey(), total, adopted, adoptionRate, silentRate, actionRate,
                    totalCostCents, costPerAdoptedSec, avgManual);
            rows.add(row);

            if (entry.getKey().startsWith("MOTION_REF")) {
                if (bestControlled == null || scoreRow(row) > scoreRow(bestControlled)) {
                    bestControlled = row;
                }
            } else if (bestBaseline == null || scoreRow(row) > scoreRow(bestBaseline)) {
                bestBaseline = row;
            }
        }

        String recommendation = buildRecommendation(complexShots.size(), bestControlled, bestBaseline);
        return new SceneMotionRoiResponse(sceneId, scene.getTitle(), complexShots.size(), rows, recommendation);
    }

    private MotionRefMeta normalizeMotionMeta(MotionRefMeta raw) {
        String sourceType = StringUtils.hasText(raw.sourceType())
                ? raw.sourceType().strip().toUpperCase(Locale.ROOT) : "WHITEBOX_3D";
        if (!VALID_SOURCE_TYPES.contains(sourceType)) {
            throw new BusinessException(ProjectResponseCode.STORYBOARD_DIRECTING_INVALID, HttpStatus.BAD_REQUEST);
        }
        double weight = raw.controlWeight() == null ? 0.75 : Math.max(0.10, Math.min(1.0, raw.controlWeight()));
        String cameraSource = StringUtils.hasText(raw.cameraControlSource())
                ? raw.cameraControlSource().strip().toUpperCase(Locale.ROOT) : "REFERENCE_MOTION";
        if (!"REFERENCE_MOTION".equals(cameraSource) && !"TEXT_PROMPT".equals(cameraSource)) {
            cameraSource = "REFERENCE_MOTION";
        }
        return new MotionRefMeta(
                sourceType,
                weight,
                cameraSource,
                StringUtils.hasText(raw.startPoseImageUrl()) ? mediaStorageService.normalizeStoredMediaReference(raw.startPoseImageUrl()) : null,
                StringUtils.hasText(raw.endPoseImageUrl()) ? mediaStorageService.normalizeStoredMediaReference(raw.endPoseImageUrl()) : null,
                raw.cameraRigJson(),
                raw.actorRigJson(),
                StringUtils.hasText(raw.note()) ? raw.note().strip() : null);
    }

    private String resolveModeBucket(StoryboardShotTake take) {
        MotionRefMeta meta = parseJson(take.getMotionRefMetaJson(), MotionRefMeta.class);
        if (meta != null && StringUtils.hasText(meta.sourceType())) {
            return "MOTION_REF/" + meta.sourceType();
        }
        ShotDriveMode mode = Objects.requireNonNullElse(take.getDriveMode(), ShotDriveMode.I2V);
        return mode.name();
    }

    private static double scoreRow(MotionModeRoiRow row) {
        double adopt = row.adoptionRate() == null ? 0.0 : row.adoptionRate();
        double action = row.actionCompletionRate() == null ? 0.0 : row.actionCompletionRate();
        return adopt * 0.5 + action * 0.5;
    }

    private static String buildRecommendation(
            int l4L5Count, MotionModeRoiRow controlled, MotionModeRoiRow baseline) {
        if (controlled == null && baseline == null) {
            return "暂无候选视频样本，请为 L4/L5 复杂镜头登记或生成对照样本后查看 ROI。";
        }
        if (controlled == null) {
            return "当前仅存在常规 I2V/FLF2V 样本（L4/L5 镜头数=" + l4L5Count
                    + "），建议对高难动作镜头尝试 3D 白模预演或动作参考（MOTION_REF）做对照验证。";
        }
        if (baseline == null) {
            return "当前可控模式（" + controlled.modeBucket() + "）采用率="
                    + formatPct(controlled.adoptionRate()) + "，关键动作完成率="
                    + formatPct(controlled.actionCompletionRate()) + "；可补充 I2V/FLF2V 基线样本对比成本。";
        }
        double ctrlScore = scoreRow(controlled);
        double baseScore = scoreRow(baseline);
        if (ctrlScore >= baseScore + 0.15) {
            return "数据验证有效：" + controlled.modeBucket() + " 在复杂动作镜头上显著优于 " + baseline.modeBucket()
                    + "（采用率 " + formatPct(controlled.adoptionRate()) + " vs " + formatPct(baseline.adoptionRate())
                    + "，动作完成率 " + formatPct(controlled.actionCompletionRate()) + " vs " + formatPct(baseline.actionCompletionRate())
                    + "），建议将该类 L4/L5 镜头纳入可控动作管线。";
        }
        return "当前可控模式（" + controlled.modeBucket() + "）与常规模式（" + baseline.modeBucket()
                + "）综合产出接近，建议仅在常规首尾帧抽卡超过 2 次仍失败时再启用参考动作控制以节省人工编排耗时。";
    }

    private static String formatPct(Double v) {
        return v == null ? "—" : Math.round(v * 100) + "%";
    }

    private static long effectiveDurationMs(StoryboardShotTake take) {
        int start = Objects.requireNonNullElse(take.getTrimStartMs(), 0);
        if (take.getTrimEndMs() != null && take.getTrimEndMs() > start) {
            return take.getTrimEndMs() - start;
        }
        return Math.max(1000L, Objects.requireNonNullElse(take.getGenerationSeconds(), 5) * 1000L - start);
    }

    private static double round3(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    private <T> T parseJson(String json, Class<T> type) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return codec.read(json, type);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
