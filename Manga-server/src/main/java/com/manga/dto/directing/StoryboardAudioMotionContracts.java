package com.manga.dto.directing;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.common.enums.LipSyncStatus;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.TimelineExportStatus;
import com.manga.common.enums.TimelineTrackType;
import com.manga.common.enums.TtsSynthesisStatus;
import com.manga.dto.directing.StoryboardDirectingModels.MotionRefMeta;
import com.manga.dto.directing.StoryboardDirectingModels.TimelineMixConfig;
import com.manga.dto.directing.StoryboardDirectingModels.VoiceProfile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Manga 2.0（P4 固定音色 TTS、按需口型同步、多轨精剪与 FFmpeg 成片导出 + P5 L4/L5 动作控制与 ROI 聚合）REST 契约。
 */
public final class StoryboardAudioMotionContracts {

    private StoryboardAudioMotionContracts() {
    }

    /** 保存角色固定音色档案请求。 */
    public record VoiceProfileUpdateRequest(
            @NotNull VoiceProfile voiceProfile
    ) {
    }

    /** 单条对白 TTS 干声合成或上传干声绑定请求。 */
    public record DialogueTtsSynthesizeRequest(
            /** 可选多音字同音校准稿（同时持久化到对白表）。 */
            @Size(max = 2000) String pronunciationText,
            /** 可选情感强度覆盖（0.10–0.50）。 */
            Double emotionStrength,
            /** 可选临时覆盖 AI 服务配置主键（为空时取角色固定音色档案配置）。 */
            @Positive Long configId,
            /** 可选临时覆盖音色 ID。 */
            @Size(max = 120) String voiceId,
            /** 可选临时覆盖语音模型名。 */
            @Size(max = 120) String model,
            /** 可选：直接绑定外部录制/上传的干声站内路径，跳过在线 TTS 调用并自动测量真实时长。 */
            @Size(max = 1024) String uploadedAudioUrl,
            /** 若传入外部干声且无本地文件可读时，可显式声明实测时长（毫秒）。 */
            @Min(100) Integer explicitDurationMs
    ) {
    }

    /** 单条对白 TTS 干声合成响应。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DialogueTtsSynthesizeResponse(
            Long dialogueId,
            Long sceneId,
            TtsSynthesisStatus ttsStatus,
            String audioUrl,
            String audioPreviewUrl,
            Integer actualDurationMs,
            Integer startOffsetMs,
            Integer endOffsetMs,
            String providerUsed,
            String voiceIdUsed,
            String message
    ) {
    }

    /** 按对白实测时长反推单镜剪辑与视频生成时长的建议项。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotDurationBackCalcItem(
            Long shotId,
            String shotNumber,
            Integer previousEditDurationMs,
            Integer recommendedEditDurationMs,
            Integer previousGenerationDurationMs,
            Integer recommendedGenerationDurationMs,
            Integer matchedDialogueDurationMs,
            boolean applied,
            String reason
    ) {
    }

    /** 整场按对白干声反推镜头时长响应。 */
    public record SceneDurationBackCalcResponse(
            Long sceneId,
            boolean applied,
            int updatedShotCount,
            List<ShotDurationBackCalcItem> items
    ) {
    }

    /** 按需口型同步资格门禁评估结果。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TakeLipSyncEligibility(
            boolean eligible,
            LipSyncStatus status,
            String reason,
            Long matchedDialogueId,
            String matchedDialogueAudioUrl
    ) {
    }

    /** 候选视频按需口型同步请求。 */
    public record TakeLipSyncRequest(
            /** 可选指定驱动口型的对白主键，为空时自动按镜头 trigger.dialogueId 定位。 */
            @Positive Long dialogueId,
            /** 可选直接绑定已完成口型同步的外部/上传视频地址。 */
            @Size(max = 1024) String lipsyncMediaUrl,
            /** 可选产物主键。 */
            @Positive Long lipsyncArtifactId,
            /** 若检测到蒙面/画外音/远景是否强制跳过保护（默认 false，系统自动阻断并标 SKIPPED_* 省钱）。 */
            Boolean forceOverride
    ) {
    }

    /** 候选视频按需口型同步响应。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TakeLipSyncResponse(
            Long takeId,
            Long shotId,
            LipSyncStatus lipsyncStatus,
            boolean skipped,
            String reason,
            String lipsyncMediaUrl,
            String lipsyncPreviewUrl
    ) {
    }

    /** 从导演场次自动装配多轨时间线请求。 */
    public record TimelineBuildRequest(
            @NotNull @Positive Long sceneId,
            @Size(max = 160) String title,
            @Min(12) @Max(60) Integer fps,
            @Min(320) @Max(4096) Integer width,
            @Min(240) @Max(2160) Integer height,
            /** 可选默认背景音乐站内路径（自动挂到 BGM 轨并开启对白闪避）。 */
            @Size(max = 1024) String bgmMediaUrl,
            TimelineMixConfig mixConfig
    ) {
    }

    /** 多轨时间线片段写入项。 */
    public record TimelineClipUpsert(
            @Positive Long shotId,
            @Positive Long takeId,
            @Positive Long dialogueId,
            @Positive Long artifactId,
            @Size(max = 1024) String mediaUrl,
            @NotNull @Min(0) Integer timelineStartMs,
            @NotNull @Min(1) Integer timelineEndMs,
            @Min(0) Integer sourceTrimStartMs,
            @Min(1) Integer sourceTrimEndMs,
            Double gainDb,
            @Min(0) Integer fadeInMs,
            @Min(0) Integer fadeOutMs,
            @Size(max = 2000) String textContent
    ) {
    }

    /** 多轨时间线轨道写入项。 */
    public record TimelineTrackUpsert(
            @NotNull TimelineTrackType trackType,
            @NotBlank @Size(max = 80) String name,
            Double volumeDb,
            Boolean muted,
            Boolean duckingEnabled,
            @NotNull @Valid List<TimelineClipUpsert> clips
    ) {
    }

    /** 保存多轨时间线布局与混音配置请求。 */
    public record TimelineSaveRequest(
            @NotBlank @Size(max = 160) String title,
            @Min(12) @Max(60) Integer fps,
            @Min(320) @Max(4096) Integer width,
            @Min(240) @Max(2160) Integer height,
            TimelineMixConfig mixConfig,
            @NotNull @Valid List<TimelineTrackUpsert> tracks
    ) {
    }

    /** 发起时间线 FFmpeg 成片导出或脚本生成请求。 */
    public record TimelineExportRequest(
            /** 是否覆盖保存本次混音/字幕压制参数。 */
            TimelineMixConfig mixConfig,
            /** 仅生成完整 FFmpeg 脚本与 SRT 字幕而不立即执行本地进程（默认 false，宿主有 FFmpeg 时直接渲染 MP4）。 */
            Boolean scriptOnly
    ) {
    }

    /** 多轨时间线片段只读视图。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TimelineClipView(
            Long id,
            Long trackId,
            Long shotId,
            Long takeId,
            Long dialogueId,
            Long artifactId,
            String mediaUrl,
            String previewUrl,
            int timelineStartMs,
            int timelineEndMs,
            int sourceTrimStartMs,
            Integer sourceTrimEndMs,
            double gainDb,
            int fadeInMs,
            int fadeOutMs,
            String textContent,
            int sortOrder
    ) {
    }

    /** 多轨时间线轨道只读视图。 */
    public record TimelineTrackView(
            Long id,
            TimelineTrackType trackType,
            String name,
            int sortOrder,
            double volumeDb,
            boolean muted,
            boolean duckingEnabled,
            List<TimelineClipView> clips
    ) {
    }

    /** 多轨时间线完整视图（含轨内片段、混音配置、导出状态、FFmpeg 脚本与成片预览地址）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TimelineView(
            Long id,
            Long projectId,
            Long sceneId,
            Long chapterId,
            String title,
            int fps,
            int width,
            int height,
            int totalDurationMs,
            TimelineMixConfig mixConfig,
            TimelineExportStatus exportStatus,
            Long exportedArtifactId,
            String exportedMediaUrl,
            String exportedPreviewUrl,
            String exportScript,
            String srtContent,
            String exportError,
            boolean serverFfmpegAvailable,
            List<TimelineTrackView> tracks,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    /** P5 挂载动作/运镜参考视频或 3D 白模预演结果请求。 */
    public record MotionRefAttachRequest(
            @Size(max = 1024) String motionRefUrl,
            @NotNull MotionRefMeta motionRefMeta,
            /** 是否同步将该候选视频标记为 MOTION_REF 驱动模式（默认 true）。 */
            Boolean switchToMotionRefMode
    ) {
    }

    /** P5 L4/L5 动作控制投入产出比（ROI）分组统计行。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MotionModeRoiRow(
            String modeBucket,
            int totalTakes,
            int adoptedTakes,
            Double adoptionRate,
            Double silentReadableRate,
            Double actionCompletionRate,
            int totalCostCents,
            Double costPerAdoptedSecondCents,
            long avgManualDurationMs
    ) {
    }

    /** P5 场次级 L4/L5 控制模式（MOTION_REF / POSE / WHITEBOX_3D）与常规 I2V/FLF2V 的 ROI 对比报表。 */
    public record SceneMotionRoiResponse(
            Long sceneId,
            String sceneTitle,
            int l4L5ShotCount,
            List<MotionModeRoiRow> rows,
            String recommendation
    ) {
    }
}
