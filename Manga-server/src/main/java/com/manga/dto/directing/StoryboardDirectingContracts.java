package com.manga.dto.directing;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.agent.generation.GenerationJobStatus;
import com.manga.common.enums.LipSyncStatus;
import com.manga.common.enums.MotionDifficulty;
import com.manga.common.enums.NarrativeRealityMode;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.ShotFrameRole;
import com.manga.common.enums.ShotMediaReviewStatus;
import com.manga.common.enums.StoryboardShotStatus;
import com.manga.common.enums.TtsSynthesisStatus;
import com.manga.dto.directing.StoryboardDirectingModels.MotionRefMeta;
import com.manga.dto.directing.StoryboardDirectingModels.SceneDirectingNotes;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotDependencyRefs;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTakeEvaluation;
import com.manga.dto.directing.StoryboardDirectingModels.ShotValidationIssue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 导演场次、跨镜对白、关键帧多版本、候选视频及 P0 对照实验汇总的 REST 请求与响应契约。
 */
public final class StoryboardDirectingContracts {

    private StoryboardDirectingContracts() {
    }

    /** 创建或更新导演场次请求。 */
    public record SceneUpsertRequest(
            @Positive Long chapterId,
            @Positive Long scriptSceneId,
            @Positive Long sceneAssetId,
            @NotBlank @Size(max = 120) String title,
            @Size(max = 32) String sceneCode,
            NarrativeRealityMode realityMode,
            @Size(max = 500) String coreConflict,
            @Size(max = 200) String perspective,
            @Size(max = 300) String emotionalArc,
            @Size(max = 200) String lightingDirection,
            @Size(max = 400) String spatialAxis,
            SceneDirectingNotes directingNotes,
            /** 仅创建时生效：为 true 且携带 scriptSceneId 时自动导入原剧本场景对白到场次独立对白表。 */
            Boolean importScriptDialogues
    ) {
    }

    /** 单条场次对白写入项。 */
    public record DialogueItemRequest(
            @Positive Long id,
            @Positive Long scriptDialogueId,
            @Positive Long speakerAssetId,
            @Size(max = 120) String speakerName,
            @Size(max = 24) String dialogueType,
            @NotBlank @Size(max = 2000) String spokenText,
            @Size(max = 120) String deliveryTone,
            @Min(0) Integer startOffsetMs,
            @Min(0) Integer endOffsetMs,
            @Size(max = 2000) String pronunciationText,
            Double emotionStrength
    ) {
        /** 兼容九参构造（不指定多音字校准稿与情感强度）。 */
        public DialogueItemRequest(
                Long id,
                Long scriptDialogueId,
                Long speakerAssetId,
                String speakerName,
                String dialogueType,
                String spokenText,
                String deliveryTone,
                Integer startOffsetMs,
                Integer endOffsetMs) {
            this(id, scriptDialogueId, speakerAssetId, speakerName, dialogueType, spokenText,
                    deliveryTone, startOffsetMs, endOffsetMs, null, null);
        }
    }

    /** 整场独立对白时间线批量保存请求。 */
    public record SceneDialoguesSaveRequest(
            @NotNull @Valid List<DialogueItemRequest> dialogues
    ) {
    }

    /** 单镜 V2 导演规格与跨镜人物状态更新请求。 */
    public record ShotDirectingUpdateRequest(
            @Positive Long sceneId,
            @Size(max = 300) String purpose,
            NarrativeRealityMode realityMode,
            @Size(max = 32) String shotType,
            @Size(max = 64) String cameraMovement,
            ShotDriveMode driveMode,
            MotionDifficulty motionDifficulty,
            @Min(0) @Max(60) Integer durationSeconds,
            @Min(500) @Max(60000) Integer editDurationMs,
            @Min(1000) @Max(60000) Integer generationDurationMs,
            @Size(max = 2000) String content,
            @Size(max = 600) String startState,
            @Size(max = 600) String coreChange,
            @Size(max = 600) String endState,
            ShotContinuityState continuityState,
            @Size(max = 500) String soundEffect,
            @Size(max = 2000) String notes
    ) {
    }

    /** 分模式提示词编译与模型能力校验请求。 */
    public record ShotPromptCompileRequest(
            /** 编译目标：FIRST_FRAME / LAST_FRAME / VIDEO。 */
            @NotBlank String target,
            /** 覆盖驱动模式，为空时使用镜头配置。 */
            ShotDriveMode driveMode,
            /** 覆盖目标视频秒数（4–15 秒）。 */
            @Min(4) @Max(15) Integer seconds,
            /** 目标模型配置主键，用于做真实供应商能力校验（不静默降级）。 */
            @Positive Long configId,
            /** 是否启用原生音频输出。 */
            Boolean nativeAudio,
            /** 是否使用中文动作稿输出（默认 true 便于中文模型与人工核对；false 输出英文）。 */
            Boolean chinese,
            /** 用户附加微调提示。 */
            @Size(max = 600) String extraInstruction
    ) {
    }

    /** 分模式提示词编译与能力诊断响应。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotPromptCompileResponse(
            String target,
            ShotDriveMode resolvedDriveMode,
            String compiledDraft,
            String finalProviderPrompt,
            boolean styleInjectionApplied,
            int draftCharCount,
            int providerCharCount,
            List<String> capabilityWarnings,
            List<ShotValidationIssue> continuityIssues
    ) {
    }

    /** 创建/登记分镜关键帧版本请求（可绑定已有生成作业或直接登记上传图）。 */
    public record ShotFrameCreateRequest(
            @NotNull ShotFrameRole frameRole,
            /** 可选：绑定已创建的异步生图作业业务 ID，服务端自动解析为 BIGINT 主键 manga_generation_job.id。 */
            @Size(max = 64) String jobId,
            /** 可选：直接绑定已有平台产物 ID。 */
            @Positive Long artifactId,
            /** 可选：手动上传的本地或受控图片地址。 */
            @Size(max = 1024) String mediaUrl,
            @Size(max = 6000) String promptDraft,
            @Size(max = 6000) String submittedPrompt,
            Map<String, Object> inputSnapshot,
            ShotDependencyRefs dependencyRefs,
            /** 是否同时设为当前镜头采纳的首帧/尾帧。 */
            Boolean adopt
    ) {
    }

    /** 关键帧审核与采用更新请求。 */
    public record ShotFrameReviewRequest(
            @NotNull ShotMediaReviewStatus reviewStatus,
            @Size(max = 1000) String reviewNote,
            Boolean clearStale,
            Boolean adopt
    ) {
    }

    /** 创建/登记分镜候选视频 Take 请求。 */
    public record ShotTakeCreateRequest(
            @Size(max = 32) String experimentGroup,
            ShotDriveMode driveMode,
            /** 可选：绑定已创建的视频生成作业业务 ID，服务端解析为 BIGINT 主键 manga_generation_job.id。 */
            @Size(max = 64) String jobId,
            @Positive Long artifactId,
            @Size(max = 1024) String mediaUrl,
            @Size(max = 32) String providerKey,
            @Size(max = 160) String modelName,
            @Min(1) @Max(60) Integer generationSeconds,
            @Min(0) Integer trimStartMs,
            @Min(100) Integer trimEndMs,
            @Size(max = 6000) String promptDraft,
            @Size(max = 6000) String submittedPrompt,
            Map<String, Object> inputSnapshot,
            ShotDependencyRefs dependencyRefs,
            Boolean adopt,
            /** 人工确认已修订上游并显式跳过熔断护栏（默认 false，触发熔断时自动阻断）。 */
            Boolean bypassBudgetGuard
    ) {
        /** 兼容十五参构造（默认启用熔断护栏校验）。 */
        public ShotTakeCreateRequest(
                String experimentGroup,
                ShotDriveMode driveMode,
                String jobId,
                Long artifactId,
                String mediaUrl,
                String providerKey,
                String modelName,
                Integer generationSeconds,
                Integer trimStartMs,
                Integer trimEndMs,
                String promptDraft,
                String submittedPrompt,
                Map<String, Object> inputSnapshot,
                ShotDependencyRefs dependencyRefs,
                Boolean adopt) {
            this(experimentGroup, driveMode, jobId, artifactId, mediaUrl, providerKey, modelName,
                    generationSeconds, trimStartMs, trimEndMs, promptDraft, submittedPrompt,
                    inputSnapshot, dependencyRefs, adopt, false);
        }
    }

    /** 更新单个候选视频的裁切点、审核状态、P0 复盘评估与采用指针。 */
    public record ShotTakeUpdateRequest(
            @Size(max = 32) String experimentGroup,
            @Min(0) Integer trimStartMs,
            @Min(100) Integer trimEndMs,
            ShotMediaReviewStatus reviewStatus,
            ShotTakeEvaluation evaluation,
            Boolean clearStale,
            Boolean adopt
    ) {
    }

    /** 场次独立对白响应视图（含 P4 多音字校准稿、情感强度与 TTS 干声实测时长）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DialogueView(
            Long id,
            Long sceneId,
            Long scriptDialogueId,
            Long speakerAssetId,
            String speakerName,
            String dialogueType,
            String spokenText,
            String pronunciationText,
            Double emotionStrength,
            String deliveryTone,
            Integer startOffsetMs,
            Integer endOffsetMs,
            Long audioArtifactId,
            String audioUrl,
            String audioPreviewUrl,
            Integer actualDurationMs,
            TtsSynthesisStatus ttsStatus,
            int sortOrder,
            int contentVersion
    ) {
    }

    /** 关键帧版本响应视图（生成状态、审核结果、依赖过期三者独立清晰呈现）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotFrameView(
            Long id,
            Long shotId,
            ShotFrameRole frameRole,
            int versionNo,
            Long generationJobId,
            String generationJobKey,
            GenerationJobStatus generationStatus,
            Integer generationProgress,
            String generationError,
            Long artifactId,
            String mediaUrl,
            String previewUrl,
            String promptDraft,
            String submittedPrompt,
            String inputSnapshotJson,
            ShotDependencyRefs dependencyRefs,
            ShotMediaReviewStatus reviewStatus,
            String reviewNote,
            boolean stale,
            String staleReason,
            boolean adopted,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    /** 候选视频版本响应视图（保留各自剪辑点、审核结果、过期提示与复盘快照）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotTakeView(
            Long id,
            Long shotId,
            int takeNo,
            String experimentGroup,
            ShotDriveMode driveMode,
            Long generationJobId,
            String generationJobKey,
            GenerationJobStatus generationStatus,
            Integer generationProgress,
            String generationError,
            Long artifactId,
            String mediaUrl,
            String previewUrl,
            String providerKey,
            String modelName,
            Integer generationSeconds,
            int trimStartMs,
            Integer trimEndMs,
            String promptDraft,
            String submittedPrompt,
            String inputSnapshotJson,
            ShotDependencyRefs dependencyRefs,
            ShotMediaReviewStatus reviewStatus,
            ShotTakeEvaluation evaluation,
            boolean stale,
            String staleReason,
            boolean adopted,
            Long lipsyncArtifactId,
            String lipsyncMediaUrl,
            String lipsyncPreviewUrl,
            LipSyncStatus lipsyncStatus,
            String motionRefUrl,
            String motionRefPreviewUrl,
            MotionRefMeta motionRefMeta,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    /** 单镜导演工作台完整视图。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotDirectingView(
            Long id,
            Long projectId,
            Long chapterId,
            Long sceneId,
            int sortOrder,
            String shotNumber,
            String title,
            String purpose,
            NarrativeRealityMode realityMode,
            String sceneName,
            String shotType,
            String cameraMovement,
            ShotDriveMode driveMode,
            MotionDifficulty motionDifficulty,
            int durationSeconds,
            Integer editDurationMs,
            Integer generationDurationMs,
            String content,
            String startState,
            String coreChange,
            String endState,
            ShotContinuityState continuityState,
            String dialogue,
            String soundEffect,
            String notes,
            String videoPrompt,
            String videoPromptZh,
            StoryboardShotStatus status,
            int contentVersion,
            Long adoptedFirstFrameId,
            Long adoptedLastFrameId,
            Long adoptedTakeId,
            String fallbackImagePreviewUrl,
            List<ShotFrameView> frames,
            List<ShotTakeView> takes,
            List<ShotValidationIssue> validationIssues
    ) {
    }

    /** 导演场次完整聚合视图（含场次导演卡、独立对白轨、场内镜头与整场连续性校验）。 */
    public record SceneView(
            Long id,
            Long projectId,
            Long chapterId,
            Long scriptSceneId,
            Long sceneAssetId,
            int sortOrder,
            String sceneCode,
            String title,
            NarrativeRealityMode realityMode,
            String coreConflict,
            String perspective,
            String emotionalArc,
            String lightingDirection,
            String spatialAxis,
            SceneDirectingNotes directingNotes,
            int contentVersion,
            List<DialogueView> dialogues,
            List<ShotDirectingView> shots,
            List<ShotValidationIssue> validationIssues,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    /** 单个 P0 对照实验组的量化汇总。 */
    public record ExperimentGroupSummary(
            String experimentGroup,
            int totalTakes,
            int evaluatedTakes,
            int adoptedTakes,
            int failedGenerationTakes,
            Double silentReadableRate,
            Double actionCompletionRate,
            Double adoptionRate,
            int totalCostCents,
            long totalMachineDurationMs,
            long totalManualDurationMs,
            Double costPerAdoptedSecondCents
    ) {
    }

    /** 整场 P0 对照实验评估汇总响应。 */
    public record SceneExperimentSummaryResponse(
            Long sceneId,
            String sceneTitle,
            int totalShots,
            List<ExperimentGroupSummary> groups
    ) {
    }
}
