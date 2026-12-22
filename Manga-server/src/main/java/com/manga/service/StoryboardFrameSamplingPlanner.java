package com.manga.service;

import com.manga.dto.directing.StoryboardDirectingModels.SampledFramePoint;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotRequiredEvent;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTrigger;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.FrameSamplingPlanResponse;
import com.manga.entity.StoryboardShot;
import com.manga.entity.StoryboardShotTake;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 稀疏全片 + 触发区间与关键事件加密抽帧采样规划器：
 * 打破“固定 5 张等距抽帧容易漏掉瞬间动作”的缺陷，围绕 {@code trigger} 触发点与
 * {@code requiredEvents}（尤其 {@code hardGate=true} 一票否决事件）加密采样，并控制总帧数上限。
 */
@Component
public class StoryboardFrameSamplingPlanner {

    /** 合并临近采样点的最小时间间隔（毫秒）。 */
    private static final int DEDUPE_GAP_MS = 160;
    /** 触发点周围加密采样的前后半径（毫秒）。 */
    private static final int TRIGGER_RADIUS_MS = 400;
    /** 触发点与硬门禁事件加密步长（毫秒）。 */
    private static final int DENSE_STEP_MS = 250;
    /** 单次质检最大抽帧数量上限（平衡 VLM 成本与前端渲染流畅度）。 */
    private static final int MAX_SAMPLED_FRAMES = 16;

    private final boolean ffmpegAvailable = detectFfmpeg();

    /**
     * 为指定镜头（及可选候选视频）生成稀疏全片 + 触发区间加密抽帧计划。
     *
     * @param shot 目标分镜
     * @param take 可选候选视频（为空时按镜头剪辑/生成时长推算）
     * @param state 解析后的单镜连续性状态（含 trigger 与 requiredEvents）
     * @return 有序且去重后的抽帧采样计划
     */
    public FrameSamplingPlanResponse plan(StoryboardShot shot, StoryboardShotTake take, ShotContinuityState state) {
        int trimStartMs = take != null ? Objects.requireNonNullElse(take.getTrimStartMs(), 0) : 0;
        int rawDurationMs = resolveDurationMs(shot, take);
        Integer trimEndMs = take != null && take.getTrimEndMs() != null && take.getTrimEndMs() > trimStartMs
                ? Math.min(take.getTrimEndMs(), rawDurationMs)
                : null;
        int windowEndMs = trimEndMs != null ? trimEndMs : rawDurationMs;
        int spanMs = Math.max(400, windowEndMs - trimStartMs);

        List<CandidatePoint> candidates = new ArrayList<>();

        // 1. 稀疏全片基线点（起、25%、50%、75%、尾），保证整段姿态与背景不跳变。
        int[] ratios = {0, 25, 50, 75, 100};
        for (int ratio : ratios) {
            int ts = clamp(trimStartMs + (int) Math.round(spanMs * (ratio / 100.0)), 0, rawDurationMs);
            String label = ratio == 0 ? "起势帧" : (ratio == 100 ? "落定帧" : "全片 " + ratio + "%");
            candidates.add(new CandidatePoint(ts, 1, "SPARSE", label, false));
        }

        // 2. 围绕 trigger 触发点前后加密采样（捕捉听见台词后的瞬间反应启动）。
        if (state != null && state.trigger() != null && state.trigger().cueOffsetMs() != null) {
            ShotTrigger trigger = state.trigger();
            int cueTs = trimStartMs + trigger.cueOffsetMs();
            String cueLabel = trigger.cueText() != null && !trigger.cueText().isBlank()
                    ? "触发词「" + trigger.cueText().strip() + "」" : "对白触发点";
            for (int delta = -TRIGGER_RADIUS_MS; delta <= TRIGGER_RADIUS_MS; delta += DENSE_STEP_MS) {
                int ts = clamp(cueTs + delta, 0, rawDurationMs);
                candidates.add(new CandidatePoint(ts, 3, "TRIGGER", cueLabel, false));
            }
        }

        // 3. 围绕 requiredEvents（尤其是 hardGate=true 一票否决事件）加密采样。
        if (state != null && state.requiredEvents() != null) {
            for (ShotRequiredEvent ev : state.requiredEvents()) {
                if (ev == null || ev.event() == null || ev.event().isBlank()) {
                    continue;
                }
                boolean hard = Boolean.TRUE.equals(ev.hardGate());
                int evStart = clamp(trimStartMs + Objects.requireNonNullElse(ev.startMs(), 0), 0, rawDurationMs);
                int evEnd = clamp(trimStartMs + Objects.requireNonNullElse(ev.endMs(), Math.min(spanMs, evStart + 1000)),
                        evStart, rawDurationMs);
                int priority = hard ? 4 : 2;
                String reason = hard ? "HARD_GATE" : "REQUIRED_EVENT";

                candidates.add(new CandidatePoint(evStart, priority, reason, ev.event().strip(), hard));
                candidates.add(new CandidatePoint(evEnd, priority, reason, ev.event().strip(), hard));
                if (evEnd > evStart) {
                    int step = hard ? DENSE_STEP_MS : Math.max(400, (evEnd - evStart) / 2);
                    for (int ts = evStart + step; ts < evEnd; ts += step) {
                        candidates.add(new CandidatePoint(ts, priority, reason, ev.event().strip(), hard));
                    }
                }
            }
        }

        List<CandidatePoint> merged = dedupeAndCap(candidates);
        List<SampledFramePoint> frames = merged.stream()
                .map(c -> new SampledFramePoint(c.timestampMs(), c.reason(), c.relatedEvent(), c.hardGate(), null))
                .toList();
        return new FrameSamplingPlanResponse(
                shot.getId(),
                take == null ? null : take.getId(),
                rawDurationMs,
                trimStartMs,
                trimEndMs,
                frames,
                ffmpegAvailable);
    }

    /** 返回当前宿主机是否检测到可用 ffmpeg（不可用时由浏览器端 Canvas 实时抽帧）。 */
    public boolean isFfmpegAvailable() {
        return ffmpegAvailable;
    }

    /** 按优先级保留临近时间窗口内的关键采样点，并在超出上限时优先保留硬门禁与触发点。 */
    private List<CandidatePoint> dedupeAndCap(List<CandidatePoint> raw) {
        List<CandidatePoint> byPriority = new ArrayList<>(raw);
        byPriority.sort(Comparator.comparingInt(CandidatePoint::priority).reversed()
                .thenComparingInt(CandidatePoint::timestampMs));

        List<CandidatePoint> kept = new ArrayList<>();
        for (CandidatePoint candidate : byPriority) {
            boolean nearExisting = kept.stream()
                    .anyMatch(existing -> Math.abs(existing.timestampMs() - candidate.timestampMs()) < DEDUPE_GAP_MS);
            if (!nearExisting) {
                kept.add(candidate);
                if (kept.size() >= MAX_SAMPLED_FRAMES) {
                    break;
                }
            }
        }
        kept.sort(Comparator.comparingInt(CandidatePoint::timestampMs));
        return kept;
    }

    private static int resolveDurationMs(StoryboardShot shot, StoryboardShotTake take) {
        if (take != null && take.getGenerationSeconds() != null && take.getGenerationSeconds() > 0) {
            return take.getGenerationSeconds() * 1000;
        }
        if (shot.getGenerationDurationMs() != null && shot.getGenerationDurationMs() > 0) {
            return shot.getGenerationDurationMs();
        }
        if (shot.getEditDurationMs() != null && shot.getEditDurationMs() > 0) {
            return shot.getEditDurationMs();
        }
        return Math.max(4000, Objects.requireNonNullElse(shot.getDurationSeconds(), 4) * 1000);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean detectFfmpeg() {
        try {
            Process process = new ProcessBuilder("ffmpeg", "-version")
                    .redirectErrorStream(true)
                    .start();
            boolean finished = process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS);
            return finished && process.exitValue() == 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private record CandidatePoint(int timestampMs, int priority, String reason, String relatedEvent, boolean hardGate) {
    }
}
