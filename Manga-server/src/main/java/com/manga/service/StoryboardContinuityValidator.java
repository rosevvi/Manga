package com.manga.service;

import com.manga.common.enums.MotionDifficulty;
import com.manga.common.enums.ShotDriveMode;
import com.manga.dto.directing.StoryboardDirectingModels.CharacterShotState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTrigger;
import com.manga.dto.directing.StoryboardDirectingModels.ShotValidationIssue;
import com.manga.entity.StoryboardScene;
import com.manga.entity.StoryboardShot;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 导演场次与分镜的确定性硬约束校验器：
 * 1) 校验构图必露元素（mustShow）与景别裁切的冲突；
 * 2) 校验跨镜头人物物理状态连续性（持物手、关键道具、造型版本不无依据跳变）；
 * 3) 校验跨镜画外音对白时的听者闭口约束；
 * 4) 校验分镜过短/连续碎片化导致的叙事不连贯与故事漂移风险。
 */
@Component
public class StoryboardContinuityValidator {

    /** 易造成画面碎片化与故事漂移的单镜极短剪辑阈值（毫秒）。 */
    private static final int SHORT_SHOT_THRESHOLD_MS = 2000;
    /** 整场平均镜头剪辑时长过碎的告警阈值（毫秒）。 */
    private static final int SCENE_AVG_FRAGMENTED_MS = 2400;

    /**
     * 对整场导演卡与有序镜头列表执行完整连续性及硬约束检查。
     *
     * @param scene 导演场次（可为空，为空时仅做单镜校验）
     * @param shots 按 sortOrder 排列的镜头列表
     * @param statesByShotId 镜头主键到解析后连续性状态的映射
     * @return 校验告警列表（按场次与镜头顺序排列）
     */
    public List<ShotValidationIssue> validateScene(
            StoryboardScene scene,
            List<StoryboardShot> shots,
            Map<Long, ShotContinuityState> statesByShotId) {
        List<ShotValidationIssue> issues = new ArrayList<>();
        if (scene != null && !StringUtils.hasText(scene.getCoreConflict())) {
            issues.add(new ShotValidationIssue(null, "SCENE_CONFLICT_MISSING", "WARN",
                    "场次尚未明确核心冲突，建议先填写冲突与人物动机，再细化机位与表演"));
        }
        if (shots == null || shots.isEmpty()) {
            return issues;
        }

        int consecutiveShortCount = 0;
        long totalEditMs = 0;
        int measuredShotCount = 0;
        Map<Long, CharacterShotState> previousCharacterStates = new HashMap<>();

        for (int index = 0; index < shots.size(); index++) {
            StoryboardShot shot = shots.get(index);
            ShotContinuityState state = statesByShotId.getOrDefault(shot.getId(), ShotContinuityState.empty());

            validateSingleShot(shot, state, index > 0, issues);

            int editMs = resolveEditDurationMs(shot);
            if (editMs > 0) {
                totalEditMs += editMs;
                measuredShotCount++;
                if (editMs < SHORT_SHOT_THRESHOLD_MS) {
                    consecutiveShortCount++;
                    if (consecutiveShortCount >= 3) {
                        issues.add(new ShotValidationIssue(shot.getId(), "CONSECUTIVE_SHORT_SHOTS", "WARN",
                                "连续出现 3 个以上短于 2 秒的镜头，极易导致节奏碎裂、动作未完成和故事漂移，建议合并为 4–6 秒完整表演节拍"));
                    }
                } else {
                    consecutiveShortCount = 0;
                }
            }

            if (state.characterStates() != null) {
                for (CharacterShotState current : state.characterStates()) {
                    if (current.assetId() == null) {
                        continue;
                    }
                    CharacterShotState previous = previousCharacterStates.get(current.assetId());
                    if (previous != null) {
                        validateCharacterTransition(shot.getId(), previous, current, issues);
                    }
                    previousCharacterStates.put(current.assetId(), current);
                }
            }
        }

        if (measuredShotCount >= 4 && (totalEditMs / measuredShotCount) < SCENE_AVG_FRAGMENTED_MS) {
            issues.add(new ShotValidationIssue(null, "SCENE_OVER_FRAGMENTED", "WARN",
                    "本场平均单镜时长偏短（低于 2.4 秒），易造成跨镜连续性下降与剧情漂移，建议保留完整的起承动作镜头"));
        }
        return issues;
    }

    /** 校验单个镜头的构图红线、触发闭口约束、动作难度驱动匹配及前后衔接说明。 */
    private void validateSingleShot(
            StoryboardShot shot,
            ShotContinuityState state,
            boolean hasPreviousShot,
            List<ShotValidationIssue> issues) {
        Long shotId = shot.getId();
        if (!StringUtils.hasText(shot.getPurpose())) {
            issues.add(new ShotValidationIssue(shotId, "SHOT_PURPOSE_MISSING", "WARN",
                    "缺少镜头叙事目的（purpose），建议写明“静音观看时观众应看懂什么”"));
        }
        if (hasPreviousShot && !StringUtils.hasText(shot.getStartState())
                && !StringUtils.hasText(state.carryOverFromPrev())) {
            issues.add(new ShotValidationIssue(shotId, "SHOT_CONTINUITY_ANCHOR_MISSING", "WARN",
                    "缺少起始状态或上一镜衔接说明（carryOverFromPrev），连续多镜易发生动作断裂或剧情漂移"));
        }

        validateMustShowVsShotType(shotId, shot.getShotType(), state.mustShow(), issues);
        validateTriggerConstraints(shotId, state.trigger(), state.constraints(), issues);
        validateDifficultyVsDriveMode(shotId, shot.getMotionDifficulty(), shot.getDriveMode(), issues);
    }

    /** 检查极特写/面部特写与“手/剑/全身”等必露元素之间的硬构图矛盾。 */
    private void validateMustShowVsShotType(
            Long shotId,
            String shotType,
            List<String> mustShow,
            List<ShotValidationIssue> issues) {
        if (!StringUtils.hasText(shotType) || mustShow == null || mustShow.isEmpty()) {
            return;
        }
        String normalizedType = shotType.trim().toLowerCase(Locale.ROOT);
        boolean tightFaceCloseUp = normalizedType.contains("极特写")
                || normalizedType.contains("面部特写")
                || normalizedType.equals("ecu")
                || normalizedType.contains("extreme close");
        if (!tightFaceCloseUp) {
            return;
        }
        boolean needsBodyOrProp = mustShow.stream()
                .filter(StringUtils::hasText)
                .anyMatch(item -> item.contains("全身") || item.contains("脚") || item.contains("剑尖")
                        || item.contains("腰") || item.contains("双人") || item.contains("持剑手"));
        if (needsBodyOrProp) {
            issues.add(new ShotValidationIssue(shotId, "MUST_SHOW_SHOT_TYPE_CONFLICT", "ERROR",
                    "当前景别（" + shotType + "）裁切过紧，与必露元素 " + mustShow + " 存在构图冲突，请放宽为中近景/中景或拆镜"));
        }
    }

    /** 检查跨镜画外对白时，是否为画面中的听者显式配置闭口约束，防止视频模型错误对口型。 */
    private void validateTriggerConstraints(
            Long shotId,
            ShotTrigger trigger,
            List<String> constraints,
            List<ShotValidationIssue> issues) {
        if (trigger == null || !Boolean.FALSE.equals(trigger.speakerVisible())) {
            return;
        }
        boolean hasSilentConstraint = constraints != null && constraints.stream()
                .filter(StringUtils::hasText)
                .anyMatch(item -> item.contains("闭口") || item.contains("不说话")
                        || item.toLowerCase(Locale.ROOT).contains("mouth closed")
                        || item.toLowerCase(Locale.ROOT).contains("not speaking"));
        if (!hasSilentConstraint) {
            issues.add(new ShotValidationIssue(shotId, "OFFSCREEN_SPEAKER_SILENT_CONSTRAINT_MISSING", "WARN",
                    "本镜触发对白为画外延续（speakerVisible=false），建议在禁令中明确画面听者保持闭口，避免模型误判开口"));
        }
    }

    /** 检查高难动作（L4/L5）是否仍使用低控模式，给出合理升档提示。 */
    private void validateDifficultyVsDriveMode(
            Long shotId,
            MotionDifficulty difficulty,
            ShotDriveMode driveMode,
            List<ShotValidationIssue> issues) {
        if (difficulty == null || driveMode == null) {
            return;
        }
        if ((difficulty == MotionDifficulty.L4 || difficulty == MotionDifficulty.L5)
                && (driveMode == ShotDriveMode.I2V || driveMode == ShotDriveMode.TEXT)) {
            issues.add(new ShotValidationIssue(shotId, "MOTION_DIFFICULTY_UNDER_CONSTRAINED", "WARN",
                    "当前动作为 " + difficulty + " 复杂交互/打斗，仅用 " + driveMode
                            + " 易出现穿模或换手，建议拆分为分段关键帧（FLF2V）或动作参考（MOTION_REF）"));
        }
    }

    /** 校验同一角色在相邻镜头间的持物手、造型版本与关键道具连续性。 */
    private void validateCharacterTransition(
            Long shotId,
            CharacterShotState previous,
            CharacterShotState current,
            List<ShotValidationIssue> issues) {
        String label = StringUtils.hasText(current.assetName()) ? current.assetName() : ("角色#" + current.assetId());
        if (StringUtils.hasText(previous.holdingHand()) && StringUtils.hasText(current.holdingHand())
                && !Objects.equals(previous.holdingHand().strip(), current.holdingHand().strip())
                && Objects.equals(previous.propAssetId(), current.propAssetId())
                && previous.propAssetId() != null) {
            issues.add(new ShotValidationIssue(shotId, "HOLDING_HAND_CHANGED", "WARN",
                    label + " 的持物手由“" + previous.holdingHand() + "”变为“" + current.holdingHand()
                            + "”，请确认是否有明确换手动作，否则易造成跨镜穿帮"));
        }
        if (previous.visualId() != null && current.visualId() != null
                && !Objects.equals(previous.visualId(), current.visualId())) {
            issues.add(new ShotValidationIssue(shotId, "CHARACTER_VISUAL_VARIANT_CHANGED", "WARN",
                    label + " 在同场内切换了造型设定图版本，请确认为剧情需要的状态变化（如蒙面/战损）"));
        }
    }

    private static int resolveEditDurationMs(StoryboardShot shot) {
        if (shot.getEditDurationMs() != null && shot.getEditDurationMs() > 0) {
            return shot.getEditDurationMs();
        }
        if (shot.getDurationSeconds() != null && shot.getDurationSeconds() > 0) {
            return shot.getDurationSeconds() * 1000;
        }
        return 0;
    }
}
