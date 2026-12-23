package com.manga.dto.directing;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.common.enums.QcDimension;
import com.manga.common.enums.QcRollbackStage;

import java.util.List;
import java.util.Map;

/**
 * 导演场次、跨镜人物状态、精确依赖血缘、动态预演审片、质量门禁及 P0/P3 校准复盘的结构化模型定义。
 */
public final class StoryboardDirectingModels {

    private StoryboardDirectingModels() {
    }

    /**
     * 场次 S2.5 动态分镜预演三遍审片打卡记录（存储在场次扩展 JSON 中，不触发上游语义标脏）。
     *
     * @param silentPass 第一遍（静音复述）是否通过
     * @param audioSyncPass 第二遍（带声跨镜落点）是否通过
     * @param cutPointPass 第三遍（逐切点轴线与状态衔接）是否通过
     * @param silentRetellNote 未看字幕/静音复述结论
     * @param audioTimingNote 带声落点与反应镜衔接备注
     * @param cutPointNote 切点轴线与道具连续性检查备注
     * @param reviewedAt 最近审片确认时间（ISO 字符串）
     * @param reviewedBy 审片确认人
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AnimaticReviewRecord(
            Boolean silentPass,
            Boolean audioSyncPass,
            Boolean cutPointPass,
            String silentRetellNote,
            String audioTimingNote,
            String cutPointNote,
            String reviewedAt,
            String reviewedBy
    ) {
        /** 判断三遍标准化预演审核是否全部通过。 */
        public boolean allPassed() {
            return Boolean.TRUE.equals(silentPass)
                    && Boolean.TRUE.equals(audioSyncPass)
                    && Boolean.TRUE.equals(cutPointPass);
        }
    }

    /**
     * 场次质量控制重试次数、预算熔断与 VLM 自动预警准入门槛策略（修改不触发下游媒体标脏）。
     *
     * @param maxTakesPerShot 单镜允许最大候选生成次数（默认 4）
     * @param maxSceneCostCents 整场允许累计花费上限（单位分，默认 5000 = ¥50）
     * @param maxConsecutiveSameDefect 同一镜头连续触发同维度缺陷的最大次数（默认 2 次即熔断）
     * @param vlmMinSamplesPerDimension VLM 维度开启自动预警所需的最小人工配对样本数（默认 3）
     * @param vlmMinAccuracy VLM 维度开启自动预警的最低实测准确率（默认 0.80）
     * @param vlmMaxFalseNegativeRate VLM 维度允许的最高漏判率（默认 0.15）
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QcBudgetPolicy(
            Integer maxTakesPerShot,
            Integer maxSceneCostCents,
            Integer maxConsecutiveSameDefect,
            Integer vlmMinSamplesPerDimension,
            Double vlmMinAccuracy,
            Double vlmMaxFalseNegativeRate
    ) {
        /** 返回默认熔断与 VLM 校准准入策略。 */
        public static QcBudgetPolicy defaults() {
            return new QcBudgetPolicy(4, 5000, 2, 3, 0.80, 0.15);
        }

        /** 返回兜底填充后的有效策略，保证调用方无需判空。 */
        public QcBudgetPolicy normalized() {
            QcBudgetPolicy def = defaults();
            return new QcBudgetPolicy(
                    maxTakesPerShot != null && maxTakesPerShot > 0 ? maxTakesPerShot : def.maxTakesPerShot(),
                    maxSceneCostCents != null && maxSceneCostCents > 0 ? maxSceneCostCents : def.maxSceneCostCents(),
                    maxConsecutiveSameDefect != null && maxConsecutiveSameDefect > 0 ? maxConsecutiveSameDefect : def.maxConsecutiveSameDefect(),
                    vlmMinSamplesPerDimension != null && vlmMinSamplesPerDimension > 0 ? vlmMinSamplesPerDimension : def.vlmMinSamplesPerDimension(),
                    vlmMinAccuracy != null && vlmMinAccuracy > 0 && vlmMinAccuracy <= 1.0 ? vlmMinAccuracy : def.vlmMinAccuracy(),
                    vlmMaxFalseNegativeRate != null && vlmMaxFalseNegativeRate >= 0 && vlmMaxFalseNegativeRate <= 1.0
                            ? vlmMaxFalseNegativeRate : def.vlmMaxFalseNegativeRate());
        }
    }

    /**
     * 场景资产可站位槽位项（供导演排位参考，仅作稳定停留优先锚点，不强锁移动镜头）。
     *
     * @param slotName 槽位名称（如“高空云层左侧”“玉阶下”“悬崖边”）
     * @param relativePosition 相对水平区域
     * @param relativeHeight 相对高度落差
     * @param defaultFacing 默认参考朝向
     * @param note 空间遮挡或机位备注
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SpatialSlot(
            String slotName,
            String relativePosition,
            String relativeHeight,
            String defaultFacing,
            String note
    ) {
    }

    /**
     * 场次导演卡扩展说明（JSON 持久化于 {@code manga_storyboard_scene.directing_notes_json}）。
     *
     * @param allowedAdaptation 允许改编范围说明（如“严格忠实原文”或“允许补全微动作”）
     * @param audienceFocusPoints 观众必须注意的关键事件清单
     * @param explicitExclusions 本场明确排除的误导视觉（如无依据的神魂显形、背后俯身、闪白转场）
     * @param characterInitialStates 本场出场角色的初始物理状态列表
     * @param animaticReview S2.5 动态预演三遍审片记录（管理态，修改不触发标脏）
     * @param qcBudgetPolicy P3 重试次数、预算熔断与 VLM 准入策略（管理态，修改不触发标脏）
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SceneDirectingNotes(
            String allowedAdaptation,
            List<String> audienceFocusPoints,
            List<String> explicitExclusions,
            List<CharacterShotState> characterInitialStates,
            AnimaticReviewRecord animaticReview,
            QcBudgetPolicy qcBudgetPolicy
    ) {
        /** 兼容四参构造（保持无预演与默认熔断策略）。 */
        public SceneDirectingNotes(
                String allowedAdaptation,
                List<String> audienceFocusPoints,
                List<String> explicitExclusions,
                List<CharacterShotState> characterInitialStates) {
            this(allowedAdaptation, audienceFocusPoints, explicitExclusions, characterInitialStates, null, null);
        }

        /** 返回空安全扩展说明。 */
        public static SceneDirectingNotes empty() {
            return new SceneDirectingNotes(null, List.of(), List.of(), List.of(), null, null);
        }

        /** 保留导演语义字段并替换管理态预演记录与熔断策略。 */
        public SceneDirectingNotes withReviewAndPolicy(AnimaticReviewRecord review, QcBudgetPolicy policy) {
            return new SceneDirectingNotes(
                    allowedAdaptation,
                    audienceFocusPoints == null ? List.of() : audienceFocusPoints,
                    explicitExclusions == null ? List.of() : explicitExclusions,
                    characterInitialStates == null ? List.of() : characterInitialStates,
                    review != null ? review : animaticReview,
                    policy != null ? policy : qcBudgetPolicy);
        }
    }

    /**
     * 单个角色在场次或单镜中的跨镜物理状态，涵盖姿态、朝向、相对位置与高度、持物手、道具与造型版本。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CharacterShotState(
            Long assetId,
            String assetName,
            Long visualId,
            String posture,
            String facing,
            String relativePosition,
            String relativeHeight,
            String holdingHand,
            Long propAssetId,
            String propName,
            String propState,
            String expression
    ) {
    }

    /**
     * 镜头内动作的触发线索，支持引用跨镜场次对白并标明说话者是否在当前画内。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotTrigger(
            Long dialogueId,
            Long speakerAssetId,
            String speakerName,
            String cueText,
            Integer cueOffsetMs,
            Boolean speakerVisible
    ) {
    }

    /**
     * 镜头验收必须观察到的关键事件（用于人工门禁与 VLM 校准，支持一票否决硬门禁）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotRequiredEvent(
            String event,
            Integer startMs,
            Integer endMs,
            Boolean hardGate
    ) {
    }

    /**
     * 单镜跨镜连续性、构图红线与表演触发契约（持久化于 {@code manga_storyboard_shot.continuity_state_json}）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotContinuityState(
            List<CharacterShotState> characterStates,
            ShotTrigger trigger,
            List<String> mustShow,
            String depthOfField,
            List<String> constraints,
            List<ShotRequiredEvent> requiredEvents,
            String carryOverFromPrev
    ) {
        /** 返回空安全连续性契约。 */
        public static ShotContinuityState empty() {
            return new ShotContinuityState(List.of(), null, List.of(), null, List.of(), List.of(), null);
        }
    }

    /**
     * 关键帧或候选视频生成时冻结的精确上游依赖版本引用，仅实际被引用的上游发生实质变更时才触发标脏。
     *
     * @param sceneId 导演场次主键
     * @param sceneContentVersion 场次实质语义版本
     * @param shotContentVersion 镜头实质语义版本
     * @param firstFrameId 所依赖的首帧主键（尾帧或 I2V/FLF2V 视频填写）
     * @param lastFrameId 所依赖的尾帧主键（FLF2V 视频填写）
     * @param assetVisualArtifacts 实际引用的资产图版本映射（{@code visualId -> artifactId}）
     * @param assetIds 实际引用的项目资产主键集合
     * @param dialogueVersions 实际引用的场次对白版本映射（{@code dialogueId -> contentVersion}）
     * @param configId 所用模型配置主键
     * @param modelName 实际调用模型编码
     * @param inheritedFromShotId 若本帧由上一镜末帧接续而来，记录来源镜头主键
     * @param inheritedFromFrameId 若本帧由上一镜末帧接续而来，记录来源关键帧主键（用于跨镜级联标脏）
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotDependencyRefs(
            Long sceneId,
            Integer sceneContentVersion,
            Integer shotContentVersion,
            Long firstFrameId,
            Long lastFrameId,
            Map<Long, Long> assetVisualArtifacts,
            List<Long> assetIds,
            Map<Long, Integer> dialogueVersions,
            Long configId,
            String modelName,
            Long inheritedFromShotId,
            Long inheritedFromFrameId
    ) {
        /** 兼容十参构造（无跨镜末帧接续来源）。 */
        public ShotDependencyRefs(
                Long sceneId,
                Integer sceneContentVersion,
                Integer shotContentVersion,
                Long firstFrameId,
                Long lastFrameId,
                Map<Long, Long> assetVisualArtifacts,
                List<Long> assetIds,
                Map<Long, Integer> dialogueVersions,
                Long configId,
                String modelName) {
            this(sceneId, sceneContentVersion, shotContentVersion, firstFrameId, lastFrameId,
                    assetVisualArtifacts, assetIds, dialogueVersions, configId, modelName, null, null);
        }
    }

    /**
     * 确定性参考图优先级槽位（本镜首帧 > 场景与核心角色变体 > 关键道具 > 画风锚点，严禁画风挤掉主体）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReferenceAnchorItem(
            int priority,
            String role,
            Long assetId,
            Long visualId,
            Long artifactId,
            String label,
            String variantTag,
            String previewUrl,
            boolean required
    ) {
    }

    /**
     * 稀疏全片 + 触发区间加密抽帧采样点（供前端 Canvas 实时抽帧预览与 VLM 辅助核查共享）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SampledFramePoint(
            int timestampMs,
            String reason,
            String relatedEvent,
            boolean hardGate,
            String imageUrl
    ) {
    }

    /**
     * 单条 {@code requiredEvents} 的结构化核查结果。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QcEventCheckItem(
            String event,
            Integer windowStartMs,
            Integer windowEndMs,
            Boolean hardGate,
            Boolean passed,
            Integer observedAtMs,
            String evidence,
            String frameUrl
    ) {
    }

    /**
     * 单条质量控制结构化缺陷记录（带时间点、证据、影响及推荐回退阶段）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QcIssueItem(
            QcDimension dimension,
            Integer timestampMs,
            String severity,
            String evidence,
            String impact,
            QcRollbackStage recommendedRollbackStage
    ) {
    }

    /**
     * P0/P1 候选视频对照实验与复盘评估记录。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotTakeEvaluation(
            Boolean silentReadable,
            String silentSummary,
            String audioEvaluation,
            Integer actionCompletedCount,
            Integer actionRequiredCount,
            Integer firstFailureMs,
            String rollbackStage,
            Integer costCents,
            Long machineDurationMs,
            Long manualDurationMs,
            String note
    ) {
    }

    /**
     * 场次或单镜的确定性连续性与硬约束校验告警。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotValidationIssue(
            Long shotId,
            String code,
            String severity,
            String message
    ) {
    }

    /**
     * P4 角色固定音色档案（持久化于 {@code manga_project_asset.voice_profile_json}）。
     *
     * @param provider 语音合成协议类型：OPENAI_TTS / MINIMAX_T2A / CUSTOM
     * @param configId 复用的 AI 服务配置主键（复用其 API Key、BaseUrl 与代理设置）
     * @param voiceId 音色编码（如 alloy / male-qn-qingse / female-yujie 等）
     * @param model 语音合成模型名（如 tts-1 / speech-02-hd）
     * @param referenceAudioUrl 可选克隆/参考干声地址
     * @param speed 语速倍率（0.5–2.0，默认 1.0）
     * @param pitch 音高偏移（-12 至 +12，默认 0）
     * @param defaultEmotionStrength 默认情感强度（0.10–0.50，默认 0.30，避免情绪过曝失真）
     * @param styleNote 音色与表演腔调备忘
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record VoiceProfile(
            String provider,
            Long configId,
            String voiceId,
            String model,
            String referenceAudioUrl,
            Double speed,
            Integer pitch,
            Double defaultEmotionStrength,
            String styleNote
    ) {
        /** 校验并裁剪为安全参数范围。 */
        public VoiceProfile normalized() {
            double safeSpeed = speed == null ? 1.0 : Math.max(0.5, Math.min(2.0, speed));
            int safePitch = pitch == null ? 0 : Math.max(-12, Math.min(12, pitch));
            double safeEmotion = defaultEmotionStrength == null
                    ? 0.30 : Math.max(0.10, Math.min(0.50, defaultEmotionStrength));
            return new VoiceProfile(
                    provider == null || provider.isBlank() ? "OPENAI_TTS" : provider.trim().toUpperCase(),
                    configId,
                    voiceId == null ? null : voiceId.trim(),
                    model == null ? null : model.trim(),
                    referenceAudioUrl == null || referenceAudioUrl.isBlank() ? null : referenceAudioUrl.trim(),
                    safeSpeed,
                    safePitch,
                    safeEmotion,
                    styleNote == null || styleNote.isBlank() ? null : styleNote.trim());
        }
    }

    /**
     * P4 多轨时间线混音、响度归一化与字幕压制参数（持久化于 {@code manga_timeline.mix_config_json}）。
     *
     * @param targetLufs 目标集成响度（默认 -16.0 LUFS，契合流媒体漫剧播放标准）
     * @param truePeakDb 真峰值上限（默认 -1.5 dBTP）
     * @param loudnessRange 响度范围 LRA（默认 11.0）
     * @param bgmDuckingDb 对白出现时 BGM 自动压低幅度（dB，默认 -8.0）
     * @param burnSubtitles 导出成片时是否硬烧录 SRT 字幕（默认 true）
     * @param videoCrf H.264 编码质量系数（默认 18，越小越清晰）
     * @param audioBitrateKbps AAC 音频码率（默认 192 kbps）
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TimelineMixConfig(
            Double targetLufs,
            Double truePeakDb,
            Double loudnessRange,
            Double bgmDuckingDb,
            Boolean burnSubtitles,
            Integer videoCrf,
            Integer audioBitrateKbps
    ) {
        /** 返回工业标准默认混音与压制参数。 */
        public static TimelineMixConfig defaults() {
            return new TimelineMixConfig(-16.0, -1.5, 11.0, -8.0, true, 18, 192);
        }

        /** 返回兜底填充后的有效配置。 */
        public TimelineMixConfig normalized() {
            TimelineMixConfig def = defaults();
            return new TimelineMixConfig(
                    targetLufs != null ? Math.max(-30.0, Math.min(-6.0, targetLufs)) : def.targetLufs(),
                    truePeakDb != null ? Math.max(-6.0, Math.min(0.0, truePeakDb)) : def.truePeakDb(),
                    loudnessRange != null ? Math.max(2.0, Math.min(20.0, loudnessRange)) : def.loudnessRange(),
                    bgmDuckingDb != null ? Math.max(-24.0, Math.min(0.0, bgmDuckingDb)) : def.bgmDuckingDb(),
                    burnSubtitles != null ? burnSubtitles : def.burnSubtitles(),
                    videoCrf != null ? Math.max(12, Math.min(30, videoCrf)) : def.videoCrf(),
                    audioBitrateKbps != null ? Math.max(96, Math.min(320, audioBitrateKbps)) : def.audioBitrateKbps());
        }
    }

    /**
     * P5 L4/L5 复杂动作参考、姿态关键帧与轻量 3D 白模预演元数据（持久化于 {@code motion_ref_meta_json}）。
     *
     * @param sourceType 控制源类型：REFERENCE_VIDEO / POSE_SEQUENCE / WHITEBOX_3D
     * @param controlWeight 动作/姿态控制强度（0.1–1.0，默认 0.75）
     * @param cameraControlSource 运镜来源声明（REFERENCE_MOTION / TEXT_PROMPT，二者互斥防止冲突）
     * @param startPoseImageUrl 3D 白模或姿态提取导出的起势参考图地址
     * @param endPoseImageUrl 3D 白模或姿态提取导出的落势参考图地址
     * @param cameraRigJson 3D 白模虚拟摄像机参数快照（yaw/pitch/distance/fov）
     * @param actorRigJson 3D 白模角色站位与道具（剑/手部）关键帧快照
     * @param note 导演动作控制备注
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MotionRefMeta(
            String sourceType,
            Double controlWeight,
            String cameraControlSource,
            String startPoseImageUrl,
            String endPoseImageUrl,
            String cameraRigJson,
            String actorRigJson,
            String note
    ) {
    }
}
