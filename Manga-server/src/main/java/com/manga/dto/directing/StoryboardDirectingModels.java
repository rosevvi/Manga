package com.manga.dto.directing;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/**
 * 导演场次、跨镜人物状态、精确依赖血缘与 P0 对照复盘的结构化模型定义。
 */
public final class StoryboardDirectingModels {

    private StoryboardDirectingModels() {
    }

    /**
     * 场次导演卡扩展说明（JSON 持久化于 {@code manga_storyboard_scene.directing_notes_json}）。
     *
     * @param allowedAdaptation 允许改编范围说明（如“严格忠实原文”或“允许补全微动作”）
     * @param audienceFocusPoints 观众必须注意的关键事件清单
     * @param explicitExclusions 本场明确排除的误导视觉（如无依据的神魂显形、背后俯身、闪白转场）
     * @param characterInitialStates 本场出场角色的初始物理状态列表
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SceneDirectingNotes(
            String allowedAdaptation,
            List<String> audienceFocusPoints,
            List<String> explicitExclusions,
            List<CharacterShotState> characterInitialStates
    ) {
        /** 返回空安全扩展说明。 */
        public static SceneDirectingNotes empty() {
            return new SceneDirectingNotes(null, List.of(), List.of(), List.of());
        }
    }

    /**
     * 单个角色在场次或单镜中的跨镜物理状态，涵盖姿态、朝向、相对位置与高度、持物手、道具与造型版本。
     *
     * @param assetId 角色资产主键（稳定引用）
     * @param assetName 角色可读名称（仅展示与提示词辅助，修改不触发标脏）
     * @param visualId 所选造型/状态图主键（对应 {@code manga_asset_visual.id}）
     * @param posture 当前姿态（如“凌空悬停微侧身”“站立戒备”）
     * @param facing 朝向（如“面向画右上方”“面向画左”）
     * @param relativePosition 相对水平位置（如“画面左侧偏中”“画面右侧对立面”）
     * @param relativeHeight 相对高度（如“偏低”“偏高半身位”“平齐”）
     * @param holdingHand 持物手（如“右手”“双手”“空手”）
     * @param propAssetId 所持或佩戴的关键道具资产主键（可选）
     * @param propName 道具可读名称（可选）
     * @param propState 道具状态（如“已出鞘，剑尖斜垂”“白纱遮住口鼻”）
     * @param expression 当前表情或眼神状态（可视化描述，禁用抽象情绪词）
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
     *
     * @param dialogueId 关联场次对白主键（{@code manga_storyboard_dialogue.id}）
     * @param speakerAssetId 说话人资产主键（可选）
     * @param speakerName 说话人名称
     * @param cueText 触发动作的关键词（如“交出”“废去”）
     * @param cueOffsetMs 触发点在当前镜头内的近似时间偏移（毫秒）
     * @param speakerVisible 说话者是否在当前画面内可见；为 false 时表示画外音延续，画面内听者应闭口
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
     * 镜头验收必须观察到的关键事件（用于人工核查与后续 VLM 校准）。
     *
     * @param event 事件描述（如“右手由松握转为紧握剑柄”）
     * @param startMs 期望发生起始时间（毫秒）
     * @param endMs 期望发生结束时间（毫秒）
     * @param hardGate 是否为一票否决硬条件（关键条件失败不可被高美术分抵消）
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
     *
     * @param characterStates 本镜可见角色状态列表
     * @param trigger 动作触发器（可选）
     * @param mustShow 构图必须完整拍到的身体或道具部位（如“眼睛”“右手”“剑柄”）
     * @param depthOfField 景深控制（如“T2.8 浅景深虚化前景”）
     * @param constraints 明确禁令（如“男主闭口”“本镜不提前抬剑”）
     * @param requiredEvents 关键验收事件清单
     * @param carryOverFromPrev 从上一镜承接的叙事与状态锚点，防止短镜漂移与断裂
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
            String modelName
    ) {
    }

    /**
     * P0/P1 候选视频对照实验与复盘评估记录。
     *
     * @param silentReadable 静音状态下观众能否看懂冲突、施压与回应
     * @param silentSummary 未读剧本评审的静音复述记录
     * @param audioEvaluation 带声后的台词落点与表演评价
     * @param actionCompletedCount 正确主体在预定时间完成的必需动作数
     * @param actionRequiredCount 预定义必需动作总数
     * @param firstFailureMs 首个明显缺陷发生的时间点（毫秒）
     * @param rollbackStage 建议回退返工的阶段（如 SCENE_DIRECTING / KEYFRAME / ACTION_PROMPT / MODEL）
     * @param costCents 本次候选折算费用（分）
     * @param machineDurationMs 机器生成等待耗时（毫秒）
     * @param manualDurationMs 人工编辑与审核耗时（毫秒）
     * @param note 额外复盘备注或下一轮唯一变更变量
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
     *
     * @param shotId 对应镜头主键（场次级告警可为空）
     * @param code 稳定告警编码
     * @param severity 级别（ERROR / WARN）
     * @param message 中文可读修复提示
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShotValidationIssue(
            Long shotId,
            String code,
            String severity,
            String message
    ) {
    }
}
