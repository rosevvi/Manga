package com.manga.dto.directing;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.common.enums.QcDimension;
import com.manga.common.enums.QcReviewerType;
import com.manga.common.enums.QcRollbackStage;
import com.manga.common.enums.QcTargetType;
import com.manga.common.enums.QcVerdict;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameView;
import com.manga.dto.directing.StoryboardDirectingModels.AnimaticReviewRecord;
import com.manga.dto.directing.StoryboardDirectingModels.QcBudgetPolicy;
import com.manga.dto.directing.StoryboardDirectingModels.QcEventCheckItem;
import com.manga.dto.directing.StoryboardDirectingModels.QcIssueItem;
import com.manga.dto.directing.StoryboardDirectingModels.ReferenceAnchorItem;
import com.manga.dto.directing.StoryboardDirectingModels.SampledFramePoint;
import com.manga.dto.directing.StoryboardDirectingModels.ShotDependencyRefs;
import com.manga.dto.directing.StoryboardDirectingModels.SpatialSlot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Manga 2.0（P2 连续性与血缘影响 + P3 质量门禁、熔断与 VLM 辅助校准）的 REST 请求与响应契约。
 */
public final class StoryboardQcAndLineageContracts {

    private StoryboardQcAndLineageContracts() {
    }

    /** 一键复刻上一镜末帧作为本镜首帧请求。 */
    public record FrameCarryOverRequest(
            /** 上一镜尚未采纳尾帧时，是否允许回退复刻其已采纳首帧（默认 false）。 */
            Boolean allowFirstFrameFallback,
            /** 复刻后是否立即设为本镜采纳首帧（默认 true）。 */
            Boolean adopt
    ) {
    }

    /** 跨镜末帧接续响应（返回新首帧及轴线/正反打连续性提示）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FrameCarryOverResponse(
            ShotFrameView frame,
            Long sourceShotId,
            String sourceShotNumber,
            Long sourceFrameId,
            String sourceFrameRole,
            List<String> continuityWarnings
    ) {
    }

    /** 保存场次 S2.5 动态预演三遍审片记录与 P3 熔断策略请求（管理态，不标脏下游）。 */
    public record AnimaticReviewSaveRequest(
            AnimaticReviewRecord animaticReview,
            QcBudgetPolicy qcBudgetPolicy
    ) {
    }

    /** 单条受上游变更影响待复核的媒体摘要。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StaleItemSummary(
            String targetType,
            Long targetId,
            Long shotId,
            String shotNumber,
            String label,
            boolean adopted,
            String staleReason,
            ShotDependencyRefs dependencyRefs
    ) {
    }

    /** 场次版本血缘与上游变更影响面报告。 */
    public record SceneLineageReportResponse(
            Long sceneId,
            String sceneTitle,
            int sceneContentVersion,
            int staleFrameCount,
            int staleTakeCount,
            int staleAdoptedCount,
            List<StaleItemSummary> staleItems
    ) {
    }

    /** 批量确认保留历史产物并清除待复核标记请求。 */
    public record AcknowledgeStaleRequest(
            List<Long> frameIds,
            List<Long> takeIds
    ) {
    }

    /** 导演工作台使用的资产视觉项摘要（含多态衣橱标签）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DirectingVisualOption(
            Long visualId,
            String visualKind,
            String displayName,
            String variantTag,
            Long currentArtifactId,
            String previewUrl,
            boolean primary
    ) {
    }

    /** 导演工作台使用的项目资产摘要（含角色多态衣橱视觉与场景可站位槽位）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DirectingAssetOption(
            Long assetId,
            String assetKind,
            String displayName,
            String overview,
            Long primaryVisualId,
            List<SpatialSlot> spatialSlots,
            List<DirectingVisualOption> visuals
    ) {
    }

    /** 更新资产多态衣橱标签或场景可站位槽位请求。 */
    public record AssetDirectingMetaUpdateRequest(
            @Positive Long visualId,
            @Size(max = 64) String variantTag,
            @Valid List<SpatialSlot> spatialSlots
    ) {
    }

    /** 单镜确定性参考图优先级编排计划（首帧 > 场景与核心角色变体 > 道具 > 画风，不静默降级）。 */
    public record ShotReferencePlanResponse(
            Long shotId,
            String target,
            List<ReferenceAnchorItem> references,
            List<String> blockingErrors,
            List<String> warnings
    ) {
    }

    /** 稀疏全片 + 触发区间加密抽帧采样计划响应。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FrameSamplingPlanResponse(
            Long shotId,
            Long takeId,
            int durationMs,
            int trimStartMs,
            Integer trimEndMs,
            List<SampledFramePoint> frames,
            boolean serverFfmpegAvailable
    ) {
    }

    /** 单镜与场次的重试次数、费用预算与同类缺陷熔断护栏状态。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotBudgetGuardResponse(
            Long shotId,
            Long sceneId,
            boolean allowed,
            boolean circuitTripped,
            int currentShotTakes,
            int maxShotTakes,
            int currentSceneCostCents,
            int maxSceneCostCents,
            int consecutiveSameDefectCount,
            int maxConsecutiveSameDefect,
            QcDimension repeatedDefectDimension,
            QcRollbackStage recommendedRollbackStage,
            List<String> reasons
    ) {
    }

    /** 提交人工结构化质量门禁审核单请求（执行关键事件一票否决硬门禁）。 */
    public record QcHumanReviewRequest(
            @NotNull QcTargetType targetType,
            @NotNull @Positive Long targetId,
            @NotNull QcVerdict verdict,
            @Min(0) Integer firstFailureMs,
            QcRollbackStage recommendedRollbackStage,
            List<QcEventCheckItem> eventChecks,
            List<QcIssueItem> issues,
            List<SampledFramePoint> sampledFrames,
            @Size(max = 2000) String summary,
            /** 是否同步回写对应关键帧/候选视频的审核状态（默认 true）。 */
            Boolean syncMediaReviewStatus
    ) {
    }

    /** 触发 VLM 多模态辅助质检请求（可携带前端按触发区间截取的真实帧 Data URI 或由服务端读取关键帧图片）。 */
    public record QcVlmReviewRequest(
            @NotNull QcTargetType targetType,
            @NotNull @Positive Long targetId,
            /** 指定已配置的文本/多模态模型配置主键；为空时自动取用户默认启用配置。 */
            @Positive Long configId,
            /** 前端按触发区间加密采样得到的真实帧图片（支持 data:image/... 或站内受控地址）。 */
            List<SampledFramePoint> sampledFrames
    ) {
    }

    /** 质量控制审核记录视图（人工门禁与 VLM 辅助记录统一结构）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QcReviewView(
            Long id,
            Long projectId,
            Long sceneId,
            Long shotId,
            QcTargetType targetType,
            Long targetId,
            QcReviewerType reviewerType,
            QcVerdict verdict,
            boolean hardGateFailed,
            Integer firstFailureMs,
            QcRollbackStage recommendedRollbackStage,
            String vlmModelName,
            Double confidence,
            List<QcEventCheckItem> eventChecks,
            List<QcIssueItem> issues,
            List<SampledFramePoint> sampledFrames,
            String summary,
            LocalDateTime createdAt,
            String createdBy
    ) {
    }

    /** VLM 在单个检查维度上的实测混淆矩阵与自动预警准入状态。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record VlmDimensionCalibration(
            QcDimension dimension,
            String label,
            int pairedSamples,
            int truePositive,
            int trueNegative,
            int falsePositive,
            int falseNegative,
            int humanEscalatedCount,
            Double accuracy,
            Double falsePositiveRate,
            Double falseNegativeRate,
            boolean autoWarnEligible,
            String gateReason
    ) {
    }

    /** VLM 辅助质检相对人工盲审真值的整体与分维度校准报表。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record VlmCalibrationReportResponse(
            Long projectId,
            Long sceneId,
            int totalHumanReviews,
            int totalVlmReviews,
            int pairedSamples,
            int truePositive,
            int trueNegative,
            int falsePositive,
            int falseNegative,
            int humanEscalatedCount,
            Double overallAccuracy,
            Double overallFalsePositiveRate,
            Double overallFalseNegativeRate,
            QcBudgetPolicy policy,
            List<VlmDimensionCalibration> dimensions
    ) {
    }
}
