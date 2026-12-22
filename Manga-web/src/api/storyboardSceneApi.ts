import { authorizedRequest } from './authorizedApi'
import type {
  DialogueView,
  MotionDifficulty,
  NarrativeRealityMode,
  SceneDirectingNotes,
  SceneExperimentSummaryResponse,
  SceneView,
  ShotContinuityState,
  ShotDirectingView,
  ShotDriveMode,
  ShotFrameRole,
  ShotFrameView,
  ShotMediaReviewStatus,
  ShotPromptCompileRequest,
  ShotPromptCompileResponse,
  ShotTakeEvaluation,
  ShotTakeView,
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
}

/** 登记新的分镜候选视频版本（冻结输入快照、草稿与最终提交正文）。 */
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
