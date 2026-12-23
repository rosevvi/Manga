import { authorizedRequest } from './authorizedApi'
import type {
  AnimaticReviewRecord,
  DialogueTtsSynthesizeResponse,
  DialogueView,
  DirectingAssetOption,
  FrameCarryOverResponse,
  FrameSamplingPlanResponse,
  GenerationOptionsBundleResponse,
  MotionDifficulty,
  MotionRefMeta,
  NarrativeRealityMode,
  QcBudgetPolicy,
  QcEventCheckItem,
  QcIssueItem,
  QcReviewView,
  QcRollbackStage,
  QcTargetType,
  QcVerdict,
  SampledFramePoint,
  SceneDirectingNotes,
  SceneDurationBackCalcResponse,
  SceneExperimentSummaryResponse,
  SceneLineageReportResponse,
  SceneMotionRoiResponse,
  SceneView,
  ShotBudgetGuardResponse,
  ShotContinuityState,
  ShotDirectingView,
  ShotDriveMode,
  ShotFrameRole,
  ShotFrameView,
  ShotMediaReviewStatus,
  ShotPromptCompileRequest,
  ShotPromptCompileResponse,
  ShotReferencePlanResponse,
  ShotTakeEvaluation,
  ShotTakeView,
  SpatialSlot,
  TakeLipSyncEligibility,
  TakeLipSyncResponse,
  TimelineMixConfig,
  TimelineTrackType,
  TimelineView,
  VlmCalibrationReportResponse,
  VoiceProfile,
} from '@/types/storyboardScene'

/** 查询项目（及可选章节）下的全部导演场次完整工作台数据。 */
export function listStoryboardScenes(
  accessToken: string,
  projectId: number | string,
  chapterId?: number | string | null,
): Promise<SceneView[]> {
  const query = chapterId != null ? `?chapterId=${encodeURIComponent(String(chapterId))}` : ''
  return authorizedRequest<SceneView[]>(accessToken, `/api/v1/projects/${projectId}/storyboard-scenes${query}`)
}

/** 查询单个导演场次详情。 */
export function getStoryboardScene(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
): Promise<SceneView> {
  return authorizedRequest<SceneView>(accessToken, `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}`)
}

export interface SceneUpsertPayload {
  chapterId?: number | null
  scriptSceneId?: number | null
  sceneAssetId?: number | null
  title: string
  sceneCode?: string | null
  realityMode?: NarrativeRealityMode
  coreConflict?: string | null
  perspective?: string | null
  emotionalArc?: string | null
  lightingDirection?: string | null
  spatialAxis?: string | null
  directingNotes?: SceneDirectingNotes | null
  importScriptDialogues?: boolean
}

/** 创建导演场次（支持由剧本场景拆多场并可选自动导入剧本对白）。 */
export function createStoryboardScene(
  accessToken: string,
  projectId: number | string,
  payload: SceneUpsertPayload,
): Promise<SceneView> {
  return authorizedRequest<SceneView>(accessToken, `/api/v1/projects/${projectId}/storyboard-scenes`, {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

/** 更新导演场次导演卡与连续性圣经。 */
export function updateStoryboardScene(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
  payload: SceneUpsertPayload,
): Promise<SceneView> {
  return authorizedRequest<SceneView>(accessToken, `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  })
}

/** 保存场次 S2.5 动态预演三遍审片记录与 P3 熔断策略（管理态，不触发标脏）。 */
export function saveSceneAnimaticReview(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
  payload: {
    animaticReview?: AnimaticReviewRecord | null
    qcBudgetPolicy?: QcBudgetPolicy | null
  },
): Promise<SceneView> {
  return authorizedRequest<SceneView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}/animatic-review`,
    {
      method: 'PUT',
      body: JSON.stringify(payload),
    },
  )
}

/** 查询导演场次的版本血缘与待复核影响面报告。 */
export function getSceneLineageReport(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
): Promise<SceneLineageReportResponse> {
  return authorizedRequest<SceneLineageReportResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}/lineage`,
  )
}

/** 批量确认保留历史产物并清除选定关键帧或候选视频的待复核标志。 */
export function acknowledgeSceneStale(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
  payload: { frameIds?: number[]; takeIds?: number[] },
): Promise<SceneLineageReportResponse> {
  return authorizedRequest<SceneLineageReportResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}/lineage/acknowledge`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 删除导演场次（仅解除场次关联，保留分镜）。 */
export function deleteStoryboardScene(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
): Promise<void> {
  return authorizedRequest<void>(accessToken, `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}`, {
    method: 'DELETE',
  })
}

export interface DialogueItemPayload {
  id?: number | null
  scriptDialogueId?: number | null
  speakerAssetId?: number | null
  speakerName?: string | null
  dialogueType?: string | null
  spokenText: string
  deliveryTone?: string | null
  startOffsetMs?: number | null
  endOffsetMs?: number | null
  pronunciationText?: string | null
  emotionStrength?: number | null
}

/** 批量保存场次独立对白时间线（支持跨镜落点）。 */
export function saveSceneDialogues(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
  dialogues: DialogueItemPayload[],
): Promise<DialogueView[]> {
  return authorizedRequest<DialogueView[]>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}/dialogues`,
    {
      method: 'PUT',
      body: JSON.stringify({ dialogues }),
    },
  )
}

/** 查询项目下可供导演工作台绑定的角色多态衣橱、场景槽位与道具清单。 */
export function listDirectingAssets(
  accessToken: string,
  projectId: number | string,
): Promise<DirectingAssetOption[]> {
  return authorizedRequest<DirectingAssetOption[]>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-directing/assets`,
  )
}

/** 更新资产视觉项多态衣橱标签或场景可站位槽位表。 */
export function updateAssetDirectingMeta(
  accessToken: string,
  projectId: number | string,
  assetId: number | string,
  payload: { visualId?: number | null; variantTag?: string | null; spatialSlots?: SpatialSlot[] | null },
): Promise<DirectingAssetOption> {
  return authorizedRequest<DirectingAssetOption>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-directing/assets/${assetId}`,
    {
      method: 'PUT',
      body: JSON.stringify(payload),
    },
  )
}

export interface ShotDirectingPayload {
  sceneId?: number | null
  purpose?: string | null
  realityMode?: NarrativeRealityMode | null
  shotType?: string | null
  cameraMovement?: string | null
  driveMode?: ShotDriveMode
  motionDifficulty?: MotionDifficulty
  durationSeconds?: number | null
  editDurationMs?: number | null
  generationDurationMs?: number | null
  content?: string | null
  startState?: string | null
  coreChange?: string | null
  endState?: string | null
  continuityState?: ShotContinuityState | null
  soundEffect?: string | null
  notes?: string | null
}

/** 更新单镜 V2 导演规格、跨镜人物状态与双时长。 */
export function updateShotDirecting(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  payload: ShotDirectingPayload,
): Promise<ShotDirectingView> {
  return authorizedRequest<ShotDirectingView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/directing`,
    {
      method: 'PUT',
      body: JSON.stringify(payload),
    },
  )
}

/** 实时分模式编译首帧、尾帧或高信号视频动作稿并检查供应商能力边界。 */
export function compileShotPrompt(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  payload: ShotPromptCompileRequest,
): Promise<ShotPromptCompileResponse> {
  return authorizedRequest<ShotPromptCompileResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/compile-prompt`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 获取单镜确定性参考图优先级编排计划与硬阻断校验。 */
export function getShotReferencePlan(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  target: 'FIRST_FRAME' | 'LAST_FRAME' | 'VIDEO' = 'FIRST_FRAME',
): Promise<ShotReferencePlanResponse> {
  return authorizedRequest<ShotReferencePlanResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/reference-plan?target=${encodeURIComponent(target)}`,
  )
}

export interface ShotFrameCreatePayload {
  frameRole: ShotFrameRole
  jobId?: string | null
  artifactId?: number | null
  mediaUrl?: string | null
  promptDraft?: string | null
  submittedPrompt?: string | null
  inputSnapshot?: Record<string, unknown> | null
  adopt?: boolean
}

/** 登记新的分镜首/尾关键帧版本。 */
export function createShotFrame(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  payload: ShotFrameCreatePayload,
): Promise<ShotFrameView> {
  return authorizedRequest<ShotFrameView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/frames`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 一键复刻上一镜已采纳末帧作为本镜首帧。 */
export function carryOverPreviousShotFrame(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  payload: { allowFirstFrameFallback?: boolean; adopt?: boolean } = {},
): Promise<FrameCarryOverResponse> {
  return authorizedRequest<FrameCarryOverResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/frames/carry-over`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 审核关键帧并可选设为当前采纳帧或清除过期提示。 */
export function reviewShotFrame(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  frameId: number | string,
  payload: {
    reviewStatus: ShotMediaReviewStatus
    reviewNote?: string | null
    clearStale?: boolean
    adopt?: boolean
  },
): Promise<ShotFrameView> {
  return authorizedRequest<ShotFrameView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/frames/${frameId}/review`,
    {
      method: 'PUT',
      body: JSON.stringify(payload),
    },
  )
}

export interface ShotTakeCreatePayload {
  experimentGroup?: string | null
  driveMode?: ShotDriveMode
  jobId?: string | null
  artifactId?: number | null
  mediaUrl?: string | null
  providerKey?: string | null
  modelName?: string | null
  generationSeconds?: number | null
  trimStartMs?: number | null
  trimEndMs?: number | null
  promptDraft?: string | null
  submittedPrompt?: string | null
  inputSnapshot?: Record<string, unknown> | null
  adopt?: boolean
  bypassBudgetGuard?: boolean
}

/** 登记新的分镜候选视频版本（冻结输入快照、草稿、提交正文并受熔断护栏约束）。 */
export function createShotTake(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  payload: ShotTakeCreatePayload,
): Promise<ShotTakeView> {
  return authorizedRequest<ShotTakeView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/takes`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 更新候选视频独立裁切点、审核状态、P0 复盘评估或采纳指针。 */
export function updateShotTake(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  takeId: number | string,
  payload: {
    experimentGroup?: string | null
    trimStartMs?: number | null
    trimEndMs?: number | null
    reviewStatus?: ShotMediaReviewStatus
    evaluation?: ShotTakeEvaluation | null
    clearStale?: boolean
    adopt?: boolean
  },
): Promise<ShotTakeView> {
  return authorizedRequest<ShotTakeView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/takes/${takeId}`,
    {
      method: 'PUT',
      body: JSON.stringify(payload),
    },
  )
}

/** 查询导演场次 P0 对照实验聚合评估报表。 */
export function getSceneExperimentSummary(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
): Promise<SceneExperimentSummaryResponse> {
  return authorizedRequest<SceneExperimentSummaryResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}/experiment-summary`,
  )
}

/** 获取稀疏全片 + 触发区间加密抽帧采样计划。 */
export function getShotSamplingPlan(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  takeId?: number | string | null,
): Promise<FrameSamplingPlanResponse> {
  const query = takeId != null ? `?takeId=${encodeURIComponent(String(takeId))}` : ''
  return authorizedRequest<FrameSamplingPlanResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/qc/sampling-plan${query}`,
  )
}

/** 查询单镜重试次数、整场费用与连续同类缺陷熔断护栏状态。 */
export function getShotBudgetGuard(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
): Promise<ShotBudgetGuardResponse> {
  return authorizedRequest<ShotBudgetGuardResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/qc/budget-guard`,
  )
}

/** 查询单镜（可选指定目标）全部人工门禁与 VLM 辅助审核记录。 */
export function listShotQcReviews(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  targetType?: QcTargetType,
  targetId?: number | string,
): Promise<QcReviewView[]> {
  const params = new URLSearchParams()
  if (targetType) params.set('targetType', targetType)
  if (targetId != null) params.set('targetId', String(targetId))
  const suffix = params.toString() ? `?${params.toString()}` : ''
  return authorizedRequest<QcReviewView[]>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/qc/reviews${suffix}`,
  )
}

/** 提交结构化人工质量门禁审核单（强制校验硬门禁一票否决）。 */
export function submitHumanQcReview(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  payload: {
    targetType: QcTargetType
    targetId: number
    verdict: QcVerdict
    firstFailureMs?: number | null
    recommendedRollbackStage?: QcRollbackStage | null
    eventChecks?: QcEventCheckItem[]
    issues?: QcIssueItem[]
    sampledFrames?: SampledFramePoint[]
    summary?: string | null
    syncMediaReviewStatus?: boolean
  },
): Promise<QcReviewView> {
  return authorizedRequest<QcReviewView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/qc/human-reviews`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 触发多模态 VLM 辅助质检。 */
export function runVlmQcReview(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  payload: {
    targetType: QcTargetType
    targetId: number
    configId?: number | null
    sampledFrames?: SampledFramePoint[]
  },
): Promise<QcReviewView> {
  return authorizedRequest<QcReviewView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/qc/vlm-reviews`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 查询项目（或单场）VLM 混淆矩阵、误判/漏判率与自动预警准入校准报表。 */
export function getVlmCalibrationReport(
  accessToken: string,
  projectId: number | string,
  sceneId?: number | string | null,
): Promise<VlmCalibrationReportResponse> {
  const query = sceneId != null ? `?sceneId=${encodeURIComponent(String(sceneId))}` : ''
  return authorizedRequest<VlmCalibrationReportResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-qc/calibration${query}`,
  )
}

/** 查询 V2 导演工作台一键派发可用的生图与生视频模型选项。 */
export function listDirectingGenerationOptions(
  accessToken: string,
  projectId: number | string,
): Promise<GenerationOptionsBundleResponse> {
  return authorizedRequest<GenerationOptionsBundleResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-directing/generation-options`,
  )
}

/** AI 一键自动拆场并落库 V2 导演场次、跨镜对白与分镜三态规格。 */
export function autoDirectChapter(
  accessToken: string,
  projectId: number | string,
  payload: { chapterId: number; configId?: number | null; extraDirection?: string | null },
): Promise<SceneView[]> {
  return authorizedRequest<SceneView[]>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-scenes/auto-direct`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 在 V2 工作台一键派发真实首帧/尾帧异步生图作业并自动挂载新版本。 */
export function dispatchShotFrame(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  payload: {
    frameRole: ShotFrameRole
    provider?: string | null
    configId?: number | null
    width?: number | null
    height?: number | null
    promptOverride?: string | null
    chinese?: boolean
    adoptImmediately?: boolean
    ignoreBlockingWarnings?: boolean
  },
): Promise<ShotFrameView> {
  return authorizedRequest<ShotFrameView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/frames/dispatch`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 在 V2 工作台一键派发真实候选视频异步生成作业并自动挂载新 Take 版本。 */
export function dispatchShotTake(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  payload: {
    experimentGroup?: string | null
    driveMode?: ShotDriveMode
    configId?: number | null
    seconds?: number | null
    aspectRatio?: string | null
    resolution?: string | null
    nativeAudio?: boolean
    seed?: number | null
    trimStartMs?: number | null
    trimEndMs?: number | null
    promptOverride?: string | null
    chinese?: boolean
    adoptImmediately?: boolean
    bypassBudgetGuard?: boolean
    ignoreBlockingWarnings?: boolean
  },
): Promise<ShotTakeView> {
  return authorizedRequest<ShotTakeView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/takes/dispatch`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 更新角色资产固定音色档案（P4）。 */
export function updateCharacterVoiceProfile(
  accessToken: string,
  projectId: number | string,
  assetId: number | string,
  voiceProfile: VoiceProfile,
): Promise<DirectingAssetOption> {
  return authorizedRequest<DirectingAssetOption>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-directing/assets/${assetId}/voice-profile`,
    {
      method: 'PUT',
      body: JSON.stringify({ voiceProfile }),
    },
  )
}

/** 合成单条对白 TTS 干声或绑定外部录音并测量精确时长（P4）。 */
export function synthesizeDialogueTts(
  accessToken: string,
  projectId: number | string,
  dialogueId: number | string,
  payload: {
    pronunciationText?: string | null
    emotionStrength?: number | null
    configId?: number | null
    voiceId?: string | null
    model?: string | null
    uploadedAudioUrl?: string | null
    explicitDurationMs?: number | null
  } = {},
): Promise<DialogueTtsSynthesizeResponse> {
  return authorizedRequest<DialogueTtsSynthesizeResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-dialogues/${dialogueId}/tts`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 按场次对白干声实测时长反推并应用各镜头剪辑/生成时长（P4）。 */
export function backCalculateSceneShotDurations(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
  apply = true,
): Promise<SceneDurationBackCalcResponse> {
  return authorizedRequest<SceneDurationBackCalcResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}/back-calculate-durations?apply=${apply}`,
    { method: 'POST' },
  )
}

/** 评估单镜按需口型同步资格（P4）。 */
export function evaluateShotLipSyncEligibility(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  dialogueId?: number | null,
): Promise<TakeLipSyncEligibility> {
  const query = dialogueId != null ? `?dialogueId=${encodeURIComponent(String(dialogueId))}` : ''
  return authorizedRequest<TakeLipSyncEligibility>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/lipsync-eligibility${query}`,
  )
}

/** 执行候选视频按需口型同步门禁或绑定口型视频（P4）。 */
export function processTakeLipSync(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  takeId: number | string,
  payload: {
    dialogueId?: number | null
    lipsyncMediaUrl?: string | null
    lipsyncArtifactId?: number | null
    forceOverride?: boolean
  } = {},
): Promise<TakeLipSyncResponse> {
  return authorizedRequest<TakeLipSyncResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/takes/${takeId}/lipsync`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 查询多轨时间线列表（P4）。 */
export function listTimelines(
  accessToken: string,
  projectId: number | string,
  sceneId?: number | null,
): Promise<TimelineView[]> {
  const query = sceneId != null ? `?sceneId=${encodeURIComponent(String(sceneId))}` : ''
  return authorizedRequest<TimelineView[]>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-timelines${query}`,
  )
}

/** 从导演场次一键自动装配 5 轨时间线（P4）。 */
export function buildTimelineFromScene(
  accessToken: string,
  projectId: number | string,
  payload: {
    sceneId: number
    title?: string | null
    fps?: number
    width?: number
    height?: number
    bgmMediaUrl?: string | null
    mixConfig?: TimelineMixConfig | null
  },
): Promise<TimelineView> {
  return authorizedRequest<TimelineView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-timelines/build-from-scene`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 保存多轨时间线精剪布局与混音配置（P4）。 */
export function saveTimeline(
  accessToken: string,
  projectId: number | string,
  timelineId: number | string,
  payload: {
    title: string
    fps?: number
    width?: number
    height?: number
    mixConfig?: TimelineMixConfig | null
    tracks: Array<{
      trackType: TimelineTrackType
      name: string
      volumeDb?: number
      muted?: boolean
      duckingEnabled?: boolean
      clips: Array<{
        shotId?: number | null
        takeId?: number | null
        dialogueId?: number | null
        artifactId?: number | null
        mediaUrl?: string | null
        timelineStartMs: number
        timelineEndMs: number
        sourceTrimStartMs?: number
        sourceTrimEndMs?: number | null
        gainDb?: number
        fadeInMs?: number
        fadeOutMs?: number
        textContent?: string | null
      }>
    }>
  },
): Promise<TimelineView> {
  return authorizedRequest<TimelineView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-timelines/${timelineId}`,
    {
      method: 'PUT',
      body: JSON.stringify(payload),
    },
  )
}

/** 执行时间线服务端 FFmpeg 成片渲染或生成导出脚本与 SRT 字幕（P4）。 */
export function exportTimeline(
  accessToken: string,
  projectId: number | string,
  timelineId: number | string,
  payload: { mixConfig?: TimelineMixConfig | null; scriptOnly?: boolean } = {},
): Promise<TimelineView> {
  return authorizedRequest<TimelineView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-timelines/${timelineId}/export`,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    },
  )
}

/** 删除指定时间线（P4）。 */
export function deleteTimeline(
  accessToken: string,
  projectId: number | string,
  timelineId: number | string,
): Promise<void> {
  return authorizedRequest<void>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-timelines/${timelineId}`,
    { method: 'DELETE' },
  )
}

/** P5 为候选视频挂载动作参考视频、姿态关键帧或 3D 白模预演结果。 */
export function attachTakeMotionRef(
  accessToken: string,
  projectId: number | string,
  shotId: number | string,
  takeId: number | string,
  payload: {
    motionRefUrl?: string | null
    motionRefMeta: MotionRefMeta
    switchToMotionRefMode?: boolean
  },
): Promise<ShotTakeView> {
  return authorizedRequest<ShotTakeView>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-shots/${shotId}/takes/${takeId}/motion-ref`,
    {
      method: 'PUT',
      body: JSON.stringify(payload),
    },
  )
}

/** P5 查询场次 L4/L5 动作控制投入产出比（ROI）对比报表。 */
export function getSceneMotionRoi(
  accessToken: string,
  projectId: number | string,
  sceneId: number | string,
): Promise<SceneMotionRoiResponse> {
  return authorizedRequest<SceneMotionRoiResponse>(
    accessToken,
    `/api/v1/projects/${projectId}/storyboard-scenes/${sceneId}/motion-roi`,
  )
}
