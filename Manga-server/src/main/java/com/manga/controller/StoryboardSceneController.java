package com.manga.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.CreativeRunStartResult;
import com.manga.agent.application.CreativeRuntime;
import com.manga.agent.application.StartCreativeRunCommand;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.common.api.ApiResponse;
import com.manga.common.enums.QcTargetType;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.directing.StoryboardDirectingContracts.DialogueView;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneDialoguesSaveRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneExperimentSummaryResponse;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneUpsertRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotDirectingUpdateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotDirectingView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameCreateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameReviewRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileResponse;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeCreateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeUpdateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeView;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AcknowledgeStaleRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AnimaticReviewSaveRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AssetDirectingMetaUpdateRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AutoDirectChapterRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AutoDirectTaskSubmitResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.DirectingAssetOption;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.DispatchFrameGenerationRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.DispatchTakeGenerationRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.FrameCarryOverRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.FrameCarryOverResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.FrameSamplingPlanResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.GenerationOptionsBundleResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.QcHumanReviewRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.QcReviewView;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.QcVlmReviewRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.SceneLineageReportResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.ShotBudgetGuardResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.ShotReferencePlanResponse;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.VlmCalibrationReportResponse;
import com.manga.service.StoryboardAutoDirectingService;
import com.manga.service.StoryboardDirectingDispatchService;
import com.manga.service.StoryboardMediaLifecycleService;
import com.manga.service.StoryboardQcService;
import com.manga.service.StoryboardSceneService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Manga 2.0（P0–P3）导演场次、跨镜对白、首尾帧多版本与末帧接续、版本血缘影响、
 * 候选视频独立裁切以及事件驱动质量门禁与 VLM 辅助校准 REST 接口。
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Slf4j
@RequiredArgsConstructor
public class StoryboardSceneController {

    private final StoryboardSceneService sceneService;
    private final StoryboardMediaLifecycleService mediaLifecycle;
    private final StoryboardQcService qcService;
    private final StoryboardDirectingDispatchService dispatchService;
    private final StoryboardAutoDirectingService autoDirectingService;
    private final CreativeRuntime creativeRuntime;
    private final ObjectMapper objectMapper;

    /** 查询项目（及可选章节）下的全部导演场次完整工作台视图。 */
    @GetMapping("/storyboard-scenes")
    @Operation(summary = "查询导演场次列表", description = "批量返回场次导演卡、独立对白、场内镜头、首尾帧、候选视频与连续性告警。")
    public ApiResponse<List<SceneView>> listScenes(
            @PathVariable @Positive long projectId,
            @RequestParam(required = false) @Positive Long chapterId) {
        return ApiResponse.success(sceneService.listScenes(projectId, chapterId, SecurityUtils.requireCurrentUserId()));
    }

    /** 查询单个导演场次完整视图。 */
    @GetMapping("/storyboard-scenes/{sceneId}")
    @Operation(summary = "查询单个导演场次")
    public ApiResponse<SceneView> getScene(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId) {
        return ApiResponse.success(sceneService.getScene(projectId, sceneId, SecurityUtils.requireCurrentUserId()));
    }

    /** 新建导演场次，允许同一剧本场景拆分为多个导演场次并可选导入剧本对白。 */
    @PostMapping("/storyboard-scenes")
    @Operation(summary = "创建导演场次")
    public ApiResponse<SceneView> createScene(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody SceneUpsertRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(sceneService.createScene(projectId, userId, actor, request));
    }

    /** 更新导演场次导演卡与连续性圣经（仅视觉语义变化才触发精准标脏）。 */
    @PutMapping("/storyboard-scenes/{sceneId}")
    @Operation(summary = "更新导演场次")
    public ApiResponse<SceneView> updateScene(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId,
            @Valid @RequestBody SceneUpsertRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(sceneService.updateScene(projectId, sceneId, userId, actor, request));
    }

    /** 保存场次 S2.5 动态预演三遍审片记录与 P3 熔断策略（管理态，不标脏任何下游媒体）。 */
    @PutMapping("/storyboard-scenes/{sceneId}/animatic-review")
    @Operation(summary = "保存场次预演审片打卡与质量熔断策略")
    public ApiResponse<SceneView> saveAnimaticReview(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId,
            @Valid @RequestBody AnimaticReviewSaveRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(sceneService.saveAnimaticAndBudgetPolicy(projectId, sceneId, userId, actor, request));
    }

    /** 查询指定导演场次的版本血缘与上游变更待复核影响面报告。 */
    @GetMapping("/storyboard-scenes/{sceneId}/lineage")
    @Operation(summary = "查询场次版本血缘与待复核影响面")
    public ApiResponse<SceneLineageReportResponse> inspectSceneLineage(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId) {
        return ApiResponse.success(sceneService.inspectSceneLineage(projectId, sceneId, SecurityUtils.requireCurrentUserId()));
    }

    /** 批量确认保留历史产物并清除选定关键帧或候选视频的待复核标志。 */
    @PostMapping("/storyboard-scenes/{sceneId}/lineage/acknowledge")
    @Operation(summary = "批量清除待复核标记（确认保留旧版）")
    public ApiResponse<SceneLineageReportResponse> acknowledgeSceneStale(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId,
            @Valid @RequestBody AcknowledgeStaleRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(sceneService.acknowledgeSceneStale(projectId, sceneId, userId, actor, request));
    }

    /** 删除导演场次并解除旗下镜头绑定。 */
    @DeleteMapping("/storyboard-scenes/{sceneId}")
    @Operation(summary = "删除导演场次")
    public ApiResponse<Void> deleteScene(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        sceneService.deleteScene(projectId, sceneId, userId, actor);
        return ApiResponse.success(null);
    }

    /** 批量维护场次级独立对白时间线（支持跨镜头落点）。 */
    @PutMapping("/storyboard-scenes/{sceneId}/dialogues")
    @Operation(summary = "保存场次独立对白时间线")
    public ApiResponse<List<DialogueView>> saveDialogues(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId,
            @Valid @RequestBody SceneDialoguesSaveRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(sceneService.saveDialogues(projectId, sceneId, userId, actor, request));
    }

    /** 汇总指定场次下 P0 各实验组的静音可读率、关键动作完成率、采用率与每秒成本。 */
    @GetMapping("/storyboard-scenes/{sceneId}/experiment-summary")
    @Operation(summary = "查询场次 P0 对照实验统计汇总")
    public ApiResponse<SceneExperimentSummaryResponse> experimentSummary(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId) {
        return ApiResponse.success(sceneService.summarizeExperiments(projectId, sceneId, SecurityUtils.requireCurrentUserId()));
    }

    /** 查询项目内可供导演工作台绑定的角色（含多态衣橱）、场景（含可站位槽位）与道具清单。 */
    @GetMapping("/storyboard-directing/assets")
    @Operation(summary = "查询导演工作台资产与多态衣橱选项")
    public ApiResponse<List<DirectingAssetOption>> listDirectingAssets(@PathVariable @Positive long projectId) {
        return ApiResponse.success(mediaLifecycle.listDirectingAssets(projectId, SecurityUtils.requireCurrentUserId()));
    }

    /** 更新资产视觉项的多态衣橱标签或场景可站位槽位表。 */
    @PutMapping("/storyboard-directing/assets/{assetId}")
    @Operation(summary = "更新资产多态衣橱标签或场景站位槽位")
    public ApiResponse<DirectingAssetOption> updateAssetDirectingMeta(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long assetId,
            @Valid @RequestBody AssetDirectingMetaUpdateRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(mediaLifecycle.updateAssetDirectingMeta(projectId, assetId, userId, actor, request));
    }

    /** 更新单镜 V2 导演规格、跨镜人物状态与双时长，返回实时连续性告警。 */
    @PutMapping("/storyboard-shots/{shotId}/directing")
    @Operation(summary = "更新单镜导演规格与跨镜状态")
    public ApiResponse<ShotDirectingView> updateShotDirecting(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @Valid @RequestBody ShotDirectingUpdateRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(sceneService.updateShotDirecting(projectId, shotId, userId, actor, request));
    }

    /** 按驱动模式实时编译首帧、尾帧或精简高信号视频动作稿，并校验模型能力兼容边界。 */
    @PostMapping("/storyboard-shots/{shotId}/compile-prompt")
    @Operation(summary = "分模式编译关键帧或视频动作提示词")
    public ApiResponse<ShotPromptCompileResponse> compileShotPrompt(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @Valid @RequestBody ShotPromptCompileRequest request) {
        return ApiResponse.success(sceneService.compileShotPrompt(projectId, shotId, SecurityUtils.requireCurrentUserId(), request));
    }

    /** 按确定性优先级编排单镜参考图计划并检查硬依赖阻断项。 */
    @GetMapping("/storyboard-shots/{shotId}/reference-plan")
    @Operation(summary = "查询单镜确定性参考图优先级与门禁校验")
    public ApiResponse<ShotReferencePlanResponse> getReferencePlan(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @RequestParam(defaultValue = "FIRST_FRAME") String target) {
        return ApiResponse.success(mediaLifecycle.buildReferencePlan(
                projectId, shotId, target, SecurityUtils.requireCurrentUserId()));
    }

    /** 登记新的分镜首帧或尾帧版本（自动冻结不可变输入快照与依赖引用）。 */
    @PostMapping("/storyboard-shots/{shotId}/frames")
    @Operation(summary = "创建分镜关键帧版本")
    public ApiResponse<ShotFrameView> createFrame(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @Valid @RequestBody ShotFrameCreateRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(mediaLifecycle.createFrame(projectId, shotId, userId, actor, request));
    }

    /** 一键复刻同一场次上一镜已采纳末帧作为本镜首帧，并冻结跨镜级联血缘。 */
    @PostMapping("/storyboard-shots/{shotId}/frames/carry-over")
    @Operation(summary = "复刻上一镜末帧作为本镜首帧")
    public ApiResponse<FrameCarryOverResponse> carryOverPreviousFrame(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @RequestBody(required = false) FrameCarryOverRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(mediaLifecycle.carryOverPreviousFrame(projectId, shotId, userId, actor, request));
    }

    /** 审核分镜关键帧（独立于生成状态与过期标志）并可选切换采纳指针。 */
    @PutMapping("/storyboard-shots/{shotId}/frames/{frameId}/review")
    @Operation(summary = "审核并可选采纳分镜关键帧")
    public ApiResponse<ShotFrameView> reviewFrame(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @PathVariable @Positive long frameId,
            @Valid @RequestBody ShotFrameReviewRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(mediaLifecycle.reviewFrame(projectId, shotId, frameId, userId, actor, request));
    }

    /** 登记新的候选视频版本（冻结页面草稿、提交正文、入参快照、实验组、独立裁切区间并受熔断保护）。 */
    @PostMapping("/storyboard-shots/{shotId}/takes")
    @Operation(summary = "创建分镜候选视频版本")
    public ApiResponse<ShotTakeView> createTake(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @Valid @RequestBody ShotTakeCreateRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(mediaLifecycle.createTake(projectId, shotId, userId, actor, request));
    }

    /** 更新单个候选视频的裁切点、审核结果、P0 复盘记录及采纳状态。 */
    @PutMapping("/storyboard-shots/{shotId}/takes/{takeId}")
    @Operation(summary = "更新候选视频裁切、审核、复盘或采纳状态")
    public ApiResponse<ShotTakeView> updateTake(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @PathVariable @Positive long takeId,
            @Valid @RequestBody ShotTakeUpdateRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(mediaLifecycle.updateTake(projectId, shotId, takeId, userId, actor, request));
    }

    /** 生成稀疏全片 + 触发区间与硬门禁事件加密抽帧采样计划。 */
    @GetMapping("/storyboard-shots/{shotId}/qc/sampling-plan")
    @Operation(summary = "获取单镜触发区间加密抽帧计划")
    public ApiResponse<FrameSamplingPlanResponse> planFrameSampling(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @RequestParam(required = false) @Positive Long takeId) {
        return ApiResponse.success(qcService.planFrameSampling(
                projectId, shotId, takeId, SecurityUtils.requireCurrentUserId()));
    }

    /** 评估单镜重试次数、整场预算与连续同类缺陷熔断护栏状态。 */
    @GetMapping("/storyboard-shots/{shotId}/qc/budget-guard")
    @Operation(summary = "查询单镜重试与费用熔断护栏状态")
    public ApiResponse<ShotBudgetGuardResponse> evaluateBudgetGuard(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId) {
        return ApiResponse.success(qcService.evaluateBudgetGuard(
                projectId, shotId, SecurityUtils.requireCurrentUserId()));
    }

    /** 查询指定镜头下全部人工门禁与 VLM 辅助质检记录。 */
    @GetMapping("/storyboard-shots/{shotId}/qc/reviews")
    @Operation(summary = "查询单镜质量控制审核记录")
    public ApiResponse<List<QcReviewView>> listQcReviews(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @RequestParam(required = false) QcTargetType targetType,
            @RequestParam(required = false) @Positive Long targetId) {
        return ApiResponse.success(qcService.listReviews(
                projectId, shotId, targetType, targetId, SecurityUtils.requireCurrentUserId()));
    }

    /** 提交结构化人工质量门禁审核单（强制执行 hardGate 一票否决并自动推导回退阶段）。 */
    @PostMapping("/storyboard-shots/{shotId}/qc/human-reviews")
    @Operation(summary = "提交人工质量门禁审核单")
    public ApiResponse<QcReviewView> submitHumanQcReview(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @Valid @RequestBody QcHumanReviewRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(qcService.submitHumanReview(projectId, shotId, userId, actor, request));
    }

    /** 触发多模态 VLM 辅助初筛（低置信度自动转人工复核，不篡改已采纳结果）。 */
    @PostMapping("/storyboard-shots/{shotId}/qc/vlm-reviews")
    @Operation(summary = "触发多模态 VLM 辅助质检")
    public ApiResponse<QcReviewView> runVlmQcReview(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @Valid @RequestBody QcVlmReviewRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(qcService.runVlmAssistedReview(projectId, shotId, userId, actor, request));
    }

    /** 查询 V2 导演工作台一键派发可用的生图与生视频模型配置选项（含自定义视频能力声明）。 */
    @GetMapping("/storyboard-directing/generation-options")
    @Operation(summary = "查询导演工作台可用生图与生视频模型配置")
    public ApiResponse<GenerationOptionsBundleResponse> listGenerationOptions(@PathVariable @Positive long projectId) {
        return ApiResponse.success(dispatchService.listGenerationOptions(SecurityUtils.requireCurrentUserId()));
    }

    /** 提交 AI 自动拆场异步任务（进入统一 CreativeRun 任务管理器，支持实时查看进度与停止/重试）。 */
    @PostMapping("/storyboard-scenes/auto-direct")
    @Operation(summary = "提交 AI 自动拆场异步任务（V2）")
    public ApiResponse<AutoDirectTaskSubmitResponse> autoDirectChapter(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody AutoDirectChapterRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        var context = autoDirectingService.prepareContext(projectId, userId, request);
        String chapterTitle = StringUtils.hasText(context.chapter().getTitle())
                ? context.chapter().getTitle().strip()
                : "章节 #" + context.chapter().getId();
        String payloadJson = serializeAutoDirectRequest(request);
        StartCreativeRunCommand command = StartCreativeRunCommand.manual(
                userId,
                "v2-autodirect-" + UUID.randomUUID(),
                projectId,
                CreativeOperationType.AUTO_DIRECT_CHAPTER,
                new CreativeResourceReference(CreativeResourceType.CHAPTER, request.chapterId()),
                AgentPermissionPolicy.PROPOSE_CHANGES,
                payloadJson).withParentAndLabel(null, chapterTitle);
        CreativeRunStartResult started = creativeRuntime.start(command);
        return ApiResponse.success(new AutoDirectTaskSubmitResponse(
                started.runId(),
                started.status().name(),
                request.chapterId(),
                chapterTitle,
                "已提交《" + chapterTitle + "》AI 自动拆场任务，可在任务管理器查看实时进度"));
    }

    private String serializeAutoDirectRequest(AutoDirectChapterRequest request) {
        try {
            return objectMapper.writeValueAsString(request);
        } catch (Exception exception) {
            return "{\"chapterId\":" + request.chapterId() + "}";
        }
    }

    /** 在 V2 工作台一键派发真实首帧/尾帧异步生图作业，并自动挂载新关键帧版本。 */
    @PostMapping("/storyboard-shots/{shotId}/frames/dispatch")
    @Operation(summary = "一键派发真实首帧/尾帧异步生图作业")
    public ApiResponse<ShotFrameView> dispatchFrameGeneration(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @Valid @RequestBody DispatchFrameGenerationRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(dispatchService.dispatchFrame(projectId, shotId, userId, actor, request));
    }

    /** 在 V2 工作台一键派发真实候选视频异步生成作业（带参考图门禁与熔断护栏），自动挂载新 Take 版本。 */
    @PostMapping("/storyboard-shots/{shotId}/takes/dispatch")
    @Operation(summary = "一键派发真实候选视频异步生成作业")
    public ApiResponse<ShotTakeView> dispatchTakeGeneration(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @Valid @RequestBody DispatchTakeGenerationRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(dispatchService.dispatchTake(projectId, shotId, userId, actor, request));
    }

    /** 统计项目（或单场）VLM 相对人工真值的混淆矩阵、误判/漏判率与分维度自动预警准入资格。 */
    @GetMapping("/storyboard-qc/calibration")
    @Operation(summary = "查询 VLM 辅助质检校准统计报表")
    public ApiResponse<VlmCalibrationReportResponse> getVlmCalibrationReport(
            @PathVariable @Positive long projectId,
            @RequestParam(required = false) @Positive Long sceneId) {
        return ApiResponse.success(qcService.computeCalibrationReport(
                projectId, sceneId, SecurityUtils.requireCurrentUserId()));
    }
}
