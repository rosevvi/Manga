package com.manga.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.QcDimension;
import com.manga.common.enums.QcRollbackStage;
import com.manga.common.enums.QcVerdict;
import com.manga.common.exception.BusinessException;
import com.manga.dto.directing.StoryboardDirectingModels.QcBudgetPolicy;
import com.manga.dto.directing.StoryboardDirectingModels.QcIssueItem;
import com.manga.dto.directing.StoryboardDirectingModels.SceneDirectingNotes;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTakeEvaluation;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.ShotBudgetGuardResponse;
import com.manga.entity.StoryboardQcReview;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotTake;
import com.manga.repository.StoryboardDirectingRepository;
import com.manga.repository.StoryboardQcRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 重试次数、整场费用预算与连续同类缺陷熔断护栏：
 * 杜绝黑盒无止境重抽视频，一旦单镜超次、整场超预算或连续触发同一维度缺陷即熔断，
 * 并给出明确的上游回退返工阶段建议（全部历史候选继续保留供人工对比）。
 */
@Component
@RequiredArgsConstructor
public class StoryboardRetryBudgetGuard {

    private final StoryboardDirectingRepository directingRepository;
    private final StoryboardQcRepository qcRepository;
    private final ChangeSetCodec codec;
    private final ObjectMapper objectMapper;

    /**
     * 计算指定分镜当前是否允许发起下一次视频重试，并返回详细用量与熔断归因。
     *
     * @param projectId 项目主键
     * @param shot 目标分镜
     * @param scene 所属导演场次（可为空，为空时使用默认策略）
     * @return 预算与熔断状态评估结果
     */
    public ShotBudgetGuardResponse evaluate(long projectId, StoryboardShot shot, StoryboardScene scene) {
        QcBudgetPolicy policy = resolvePolicy(scene);
        List<StoryboardShotTake> shotTakes = directingRepository.findTakesByShots(projectId, List.of(shot.getId()));
        int currentShotTakes = shotTakes.size();

        int currentSceneCostCents = 0;
        if (scene != null) {
            List<Long> sceneShotIds = directingRepository.findShotsByScenes(projectId, List.of(scene.getId())).stream()
                    .map(StoryboardShot::getId).toList();
            for (StoryboardShotTake take : directingRepository.findTakesByShots(projectId, sceneShotIds)) {
                currentSceneCostCents += extractCostCents(take.getEvaluationJson());
            }
        } else {
            for (StoryboardShotTake take : shotTakes) {
                currentSceneCostCents += extractCostCents(take.getEvaluationJson());
            }
        }

        List<StoryboardQcReview> recentReviews = qcRepository.findRecentTakeReviews(
                projectId, shot.getId(), Math.max(5, policy.maxConsecutiveSameDefect() + 2));
        ConsecutiveDefectStreak streak = detectConsecutiveDefectStreak(recentReviews);

        List<String> reasons = new ArrayList<>();
        QcRollbackStage rollbackStage = streak.rollbackStage();
        boolean tripped = false;

        if (currentShotTakes >= policy.maxTakesPerShot()) {
            tripped = true;
            reasons.add("单镜候选次数已达上限（" + currentShotTakes + "/" + policy.maxTakesPerShot()
                    + "），请先复盘历史候选或修订上游导演/首帧设定，避免继续盲抽");
            if (rollbackStage == null) {
                rollbackStage = QcRollbackStage.S4_ACTION_OR_MODEL;
            }
        }
        if (currentSceneCostCents >= policy.maxSceneCostCents()) {
            tripped = true;
            reasons.add("整场累计费用已触及预算上限（" + formatYuan(currentSceneCostCents) + "/"
                    + formatYuan(policy.maxSceneCostCents()) + "），已触发费用熔断保护");
        }
        if (streak.count() >= policy.maxConsecutiveSameDefect() && streak.dimension() != null) {
            tripped = true;
            reasons.add("本镜已连续 " + streak.count() + " 次在「" + streak.dimension().getLabel()
                    + "」维度驳回，已自动熔断；建议优先回退至「"
                    + (rollbackStage != null ? rollbackStage.getLabel() : streak.dimension().getDefaultRollbackStage().getLabel())
                    + "」定向修改");
            if (rollbackStage == null) {
                rollbackStage = streak.dimension().getDefaultRollbackStage();
            }
        }

        return new ShotBudgetGuardResponse(
                shot.getId(),
                scene == null ? null : scene.getId(),
                !tripped,
                tripped,
                currentShotTakes,
                policy.maxTakesPerShot(),
                currentSceneCostCents,
                policy.maxSceneCostCents(),
                streak.count(),
                policy.maxConsecutiveSameDefect(),
                streak.dimension(),
                rollbackStage,
                reasons);
    }

    /**
     * 强制校验熔断护栏；若已触发熔断则抛出 {@link ProjectResponseCode#STORYBOARD_QC_CIRCUIT_OPEN}。
     *
     * @param projectId 项目主键
     * @param shot 目标分镜
     * @param scene 所属场次
     */
    public void requireAllowed(long projectId, StoryboardShot shot, StoryboardScene scene) {
        ShotBudgetGuardResponse status = evaluate(projectId, shot, scene);
        if (status.circuitTripped()) {
            String detail = status.reasons().isEmpty()
                    ? ProjectResponseCode.STORYBOARD_QC_CIRCUIT_OPEN.message()
                    : String.join("；", status.reasons());
            throw new BusinessException(ProjectResponseCode.STORYBOARD_QC_CIRCUIT_OPEN, detail, HttpStatus.CONFLICT);
        }
    }

    /** 从场次扩展配置读取有效熔断与校准策略，缺失时返回默认值。 */
    public QcBudgetPolicy resolvePolicy(StoryboardScene scene) {
        if (scene == null || !StringUtils.hasText(scene.getDirectingNotesJson())) {
            return QcBudgetPolicy.defaults();
        }
        try {
            SceneDirectingNotes notes = codec.read(scene.getDirectingNotesJson(), SceneDirectingNotes.class);
            return notes != null && notes.qcBudgetPolicy() != null
                    ? notes.qcBudgetPolicy().normalized()
                    : QcBudgetPolicy.defaults();
        } catch (RuntimeException exception) {
            return QcBudgetPolicy.defaults();
        }
    }

    /** 检查最近连续被驳回的候选审核是否反复落在同一个缺陷维度上。 */
    private ConsecutiveDefectStreak detectConsecutiveDefectStreak(List<StoryboardQcReview> recentReviews) {
        if (recentReviews == null || recentReviews.isEmpty()) {
            return new ConsecutiveDefectStreak(0, null, null);
        }
        QcDimension streakDimension = null;
        QcRollbackStage rollbackStage = null;
        int count = 0;
        for (StoryboardQcReview review : recentReviews) {
            if (review.getVerdict() != QcVerdict.REJECT) {
                break;
            }
            List<QcIssueItem> issues = parseIssues(review.getIssuesJson());
            QcDimension primaryDimension = issues.stream()
                    .map(QcIssueItem::dimension)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
            if (primaryDimension == null) {
                break;
            }
            if (streakDimension == null) {
                streakDimension = primaryDimension;
                rollbackStage = review.getRecommendedRollbackStage() != null
                        ? review.getRecommendedRollbackStage()
                        : primaryDimension.getDefaultRollbackStage();
                count = 1;
            } else if (streakDimension == primaryDimension) {
                count++;
            } else {
                break;
            }
        }
        return new ConsecutiveDefectStreak(count, streakDimension, rollbackStage);
    }

    private int extractCostCents(String evaluationJson) {
        if (!StringUtils.hasText(evaluationJson)) {
            return 0;
        }
        try {
            ShotTakeEvaluation evaluation = codec.read(evaluationJson, ShotTakeEvaluation.class);
            return evaluation == null ? 0 : Math.max(0, Objects.requireNonNullElse(evaluation.costCents(), 0));
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private List<QcIssueItem> parseIssues(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private static String formatYuan(int cents) {
        return String.format("¥%.2f", cents / 100.0);
    }

    private record ConsecutiveDefectStreak(int count, QcDimension dimension, QcRollbackStage rollbackStage) {
    }
}
