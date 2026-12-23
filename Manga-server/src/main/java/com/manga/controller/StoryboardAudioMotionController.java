package com.manga.controller;

import com.manga.common.api.ApiResponse;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.directing.StoryboardAudioMotionContracts.DialogueTtsSynthesizeRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.DialogueTtsSynthesizeResponse;
import com.manga.dto.directing.StoryboardAudioMotionContracts.MotionRefAttachRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.SceneDurationBackCalcResponse;
import com.manga.dto.directing.StoryboardAudioMotionContracts.SceneMotionRoiResponse;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TakeLipSyncEligibility;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TakeLipSyncRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TakeLipSyncResponse;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineBuildRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineExportRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineSaveRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineView;
import com.manga.dto.directing.StoryboardAudioMotionContracts.VoiceProfileUpdateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeView;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.DirectingAssetOption;
import com.manga.service.StoryboardLipSyncService;
import com.manga.service.StoryboardMotionControlService;
import com.manga.service.StoryboardTimelineService;
import com.manga.service.StoryboardTtsService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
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

/**
 * Manga 2.0（P4 固定音色 TTS、按需口型同步、多轨精剪与 FFmpeg 成片导出 + P5 L4/L5 动作控制与 ROI 聚合）REST 控制器。
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
public class StoryboardAudioMotionController {

    private final StoryboardTtsService ttsService;
    private final StoryboardLipSyncService lipSyncService;
    private final StoryboardTimelineService timelineService;
    private final StoryboardMotionControlService motionControlService;

    /** 更新角色资产固定音色档案（锁定跨集 TTS 音色、语速与情感偏好）。 */
    @PutMapping("/storyboard-directing/assets/{assetId}/voice-profile")
    @Operation(summary = "更新角色固定音色档案")
    public ApiResponse<DirectingAssetOption> updateCharacterVoiceProfile(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long assetId,
            @Valid @RequestBody VoiceProfileUpdateRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(ttsService.updateCharacterVoiceProfile(projectId, assetId, userId, actor, request));
    }

    /** 合成单条场次对白的 TTS 干声或绑定外部录制干声，自动实测时长并同步对白偏移。 */
    @PostMapping("/storyboard-dialogues/{dialogueId}/tts")
    @Operation(summary = "合成对白 TTS 干声并测量精确时长")
    public ApiResponse<DialogueTtsSynthesizeResponse> synthesizeDialogue(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long dialogueId,
            @RequestBody(required = false) @Valid DialogueTtsSynthesizeRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(ttsService.synthesizeDialogue(projectId, dialogueId, userId, actor, request));
    }

    /** 按场次对白实测干声时长反推并可选写回每个关联镜头的推荐剪辑与视频生成时长。 */
    @PostMapping("/storyboard-scenes/{sceneId}/back-calculate-durations")
    @Operation(summary = "按对白干声时长反推场次镜头时长")
    public ApiResponse<SceneDurationBackCalcResponse> backCalculateShotDurations(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId,
            @RequestParam(defaultValue = "true") boolean apply) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(ttsService.backCalculateShotDurations(projectId, sceneId, userId, actor, apply));
    }

    /** 评估单镜按需口型同步资格（自动检测蒙面/画外音/大远景并给出跳过原因）。 */
    @GetMapping("/storyboard-shots/{shotId}/lipsync-eligibility")
    @Operation(summary = "评估单镜按需口型同步资格")
    public ApiResponse<TakeLipSyncEligibility> evaluateLipSyncEligibility(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @RequestParam(required = false) @Positive Long dialogueId) {
        return ApiResponse.success(lipSyncService.evaluateEligibility(
                projectId, shotId, dialogueId, SecurityUtils.requireCurrentUserId()));
    }

    /** 对候选视频执行按需口型同步门禁（自动跳过蒙面/画外音/远景，或绑定口型成片）。 */
    @PostMapping("/storyboard-shots/{shotId}/takes/{takeId}/lipsync")
    @Operation(summary = "执行候选视频按需口型同步门禁与绑定")
    public ApiResponse<TakeLipSyncResponse> processTakeLipSync(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @PathVariable @Positive long takeId,
            @RequestBody(required = false) @Valid TakeLipSyncRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(lipSyncService.processTakeLipSync(projectId, shotId, takeId, userId, actor, request));
    }

    /** 查询项目（及可选导演场次）下的多轨精剪时间线列表。 */
    @GetMapping("/storyboard-timelines")
    @Operation(summary = "查询多轨时间线列表")
    public ApiResponse<List<TimelineView>> listTimelines(
            @PathVariable @Positive long projectId,
            @RequestParam(required = false) @Positive Long sceneId) {
        return ApiResponse.success(timelineService.listTimelines(projectId, sceneId, SecurityUtils.requireCurrentUserId()));
    }

    /** 查询单条多轨精剪时间线完整视图。 */
    @GetMapping("/storyboard-timelines/{timelineId}")
    @Operation(summary = "查询单条多轨时间线")
    public ApiResponse<TimelineView> getTimeline(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long timelineId) {
        return ApiResponse.success(timelineService.getTimeline(projectId, timelineId, SecurityUtils.requireCurrentUserId()));
    }

    /** 从导演场次一键自动装配 5 轨精剪时间线（视频/对白 J-L Cut/音效/闪避 BGM/SRT 字幕）。 */
    @PostMapping("/storyboard-timelines/build-from-scene")
    @Operation(summary = "从导演场次自动装配多轨时间线")
    public ApiResponse<TimelineView> buildTimelineFromScene(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody TimelineBuildRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(timelineService.buildFromScene(projectId, userId, actor, request));
    }

    /** 保存用户调整后的多轨时间线布局、J/L-Cut 落点、增益淡入淡出与混音配置。 */
    @PutMapping("/storyboard-timelines/{timelineId}")
    @Operation(summary = "保存多轨时间线精剪布局与混音配置")
    public ApiResponse<TimelineView> saveTimeline(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long timelineId,
            @Valid @RequestBody TimelineSaveRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(timelineService.saveTimeline(projectId, timelineId, userId, actor, request));
    }

    /** 触发服务端 FFmpeg 成片渲染导出（无 FFmpeg 环境自动回落为完整可执行脚本与 SRT 字幕包）。 */
    @PostMapping("/storyboard-timelines/{timelineId}/export")
    @Operation(summary = "执行 FFmpeg 成片渲染或生成多轨混音导出脚本")
    public ApiResponse<TimelineView> exportTimeline(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long timelineId,
            @RequestBody(required = false) @Valid TimelineExportRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(timelineService.exportTimeline(projectId, timelineId, userId, actor, request));
    }

    /** 删除指定多轨时间线。 */
    @DeleteMapping("/storyboard-timelines/{timelineId}")
    @Operation(summary = "删除多轨时间线")
    public ApiResponse<Void> deleteTimeline(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long timelineId) {
        timelineService.deleteTimeline(projectId, timelineId, SecurityUtils.requireCurrentUserId());
        return ApiResponse.success(null);
    }

    /** P5 为候选视频挂载动作/运镜参考视频、姿态关键帧或轻量 3D 白模预演结果。 */
    @PutMapping("/storyboard-shots/{shotId}/takes/{takeId}/motion-ref")
    @Operation(summary = "挂载 P5 动作参考视频或 3D 白模预演元数据")
    public ApiResponse<ShotTakeView> attachMotionReference(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long shotId,
            @PathVariable @Positive long takeId,
            @Valid @RequestBody MotionRefAttachRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        String actor = SecurityUtils.requireCurrentUsername();
        return ApiResponse.success(motionControlService.attachMotionReference(projectId, shotId, takeId, userId, actor, request));
    }

    /** P5 汇总场次 L4/L5 复杂动作在可控模式与常规 I2V/FLF2V 之间的投入产出比（ROI）对比报表。 */
    @GetMapping("/storyboard-scenes/{sceneId}/motion-roi")
    @Operation(summary = "查询场次 L4/L5 动作控制投入产出比报表")
    public ApiResponse<SceneMotionRoiResponse> summarizeMotionRoi(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long sceneId) {
        return ApiResponse.success(motionControlService.summarizeMotionRoi(
                projectId, sceneId, SecurityUtils.requireCurrentUserId()));
    }
}
