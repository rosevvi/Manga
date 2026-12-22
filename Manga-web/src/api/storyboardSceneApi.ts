import { authorizedRequest } from './authorizedApi'
import type {
  AnimaticReviewRecord,
  DialogueView,
  DirectingAssetOption,
  FrameCarryOverResponse,
  FrameSamplingPlanResponse,
  MotionDifficulty,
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
  SceneExperimentSummaryResponse,
  SceneLineageReportResponse,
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
  VlmCalibrationReportResponse,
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
