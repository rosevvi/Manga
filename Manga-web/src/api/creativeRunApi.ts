import { authorizedRequest } from './authorizedApi'
import { streamSseJson } from './sseClient'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE, CREATIVE_TRIGGER } from '../constants/creative'
import type { ManualCreativeRunReceipt } from '@/types/project'

/** Creative Run 的稳定后端路径。 */
export const CREATIVE_RUN_ENDPOINT = '/creative-runs'

export function generateAssetImage(accessToken: string, projectId: number | string, visualId: number) {
  return createManualRun(accessToken, {
    requestId: globalThis.crypto.randomUUID(),
    projectId,
    operationType: CREATIVE_OPERATION.GENERATE_ASSET_IMAGE,
    target: { resourceType: CREATIVE_RESOURCE.ASSET_VISUAL, resourceId: visualId },
    permissionPolicy: CREATIVE_PERMISSION.PROPOSE_CHANGES,
    instruction: '生成资产图片',
  })
}

export interface ConversationRunRequest {
  requestId: string
  conversationId?: string | null
  projectId?: string | number | null
  permissionPolicy?: string | null
  instruction: string
  modelConfigId?: string | number | null
  autoApplyChanges?: boolean
  autoApproveRiskyChanges?: boolean
}

/** 从服务端找回项目手动任务，活动任务独立于历史分页返回。 */
export function listProjectCreativeRuns(
  accessToken: string,
  projectId?: string | number | null,
  beforeId?: string | number | null,
) {
  const query = new URLSearchParams()
  if (projectId) query.set('projectId', String(projectId))
  if (beforeId) query.set('beforeId', String(beforeId))
  return authorizedRequest(accessToken, `${CREATIVE_RUN_ENDPOINT}?${query}`)
}

/** 查询当前账号跨项目的后台任务是否仍在运行。 */
export function hasRunningCreativeTasks(accessToken: string) {
  return authorizedRequest(accessToken, `${CREATIVE_RUN_ENDPOINT}/activity`)
}

/** 创建会话型 Creative Run。 */
export function createConversationRun(accessToken: string, request: ConversationRunRequest) {
  return authorizedRequest(accessToken, CREATIVE_RUN_ENDPOINT, {
    method: 'POST',
    body: JSON.stringify({
      requestId: request.requestId,
      triggerSource: CREATIVE_TRIGGER.CONVERSATION,
      operationType: CREATIVE_OPERATION.ASSISTANT_CHAT,
      conversationId: request.conversationId || null,
      projectId: request.projectId || null,
      target: null,
      permissionPolicy:
        request.permissionPolicy ||
        (request.projectId ? CREATIVE_PERMISSION.PROPOSE_CHANGES : CREATIVE_PERMISSION.READ_ONLY),
      instruction: request.instruction,
      modelConfigId: request.modelConfigId || null,
      autoApplyChanges: request.autoApplyChanges === true,
      autoApproveRiskyChanges: request.autoApproveRiskyChanges === true,
    }),
  })
}

/** 创建页面手动触发的 Creative Run。 */
export function createManualRun(
  accessToken: string,
  request: Record<string, unknown>,
): Promise<ManualCreativeRunReceipt> {
  return authorizedRequest<ManualCreativeRunReceipt>(accessToken, CREATIVE_RUN_ENDPOINT, {
    method: 'POST',
    body: JSON.stringify({
      ...request,
      triggerSource: CREATIVE_TRIGGER.MANUAL,
      conversationId: null,
    }),
  })
}

/** 查询当前用户拥有的 Run 快照。 */
export function getCreativeRun(accessToken: string, runId: string) {
  return authorizedRequest(accessToken, `${CREATIVE_RUN_ENDPOINT}/${encodeURIComponent(runId)}`)
}

/** 查询挂在当前用户指定父任务下的全部子任务（如章节资产提取触发的美术概念深化子任务）。 */
export function listChildCreativeRuns(accessToken: string, runId: string, signal?: AbortSignal) {
  return authorizedRequest(
    accessToken,
    `${CREATIVE_RUN_ENDPOINT}/${encodeURIComponent(runId)}/children`,
    { signal },
  )
}

/** 按持久化事件序号读取安全时间线。 */
export function getCreativeRunTimeline(accessToken: string, runId: string, afterSequence = 0, limit = 2000) {
  return authorizedRequest(
    accessToken,
    `${CREATIVE_RUN_ENDPOINT}/${encodeURIComponent(runId)}/timeline?afterSequence=${afterSequence}&limit=${limit}`,
  )
}

/** 请求取消当前用户拥有的 Run。 */
export function cancelCreativeRun(accessToken: string, runId: string) {
  return authorizedRequest(
    accessToken,
    `${CREATIVE_RUN_ENDPOINT}/${encodeURIComponent(runId)}/cancel`,
    { method: 'POST' },
  )
}

/** 基于失败或已停止的 Run 原参数发起新的重试运行。 */
export function retryCreativeRun(accessToken: string, runId: string, requestId?: string) {
  const effectiveRequestId = requestId
    || globalThis.crypto?.randomUUID?.()
    || `${Date.now()}-${Math.random().toString(16).slice(2)}`
  return authorizedRequest(
    accessToken,
    `${CREATIVE_RUN_ENDPOINT}/${encodeURIComponent(runId)}/retry`,
    {
      method: 'POST',
      body: JSON.stringify({ requestId: effectiveRequestId }),
    },
  )
}

/**
 * 通过带 Authorization 请求头的 fetch 消费 SSE；每个事件到达后先交给调用方持久化 cursor，
 * 网络断开时调用方可用最后 sequence 重新调用本函数而不会重复业务事件。
 */
export function streamCreativeRunEvents(
  accessToken: string,
  runId: string,
  afterSequence: number,
  onEvent: (event: any) => void,
  signal?: AbortSignal,
) {
  return streamSseJson({
    path: `${CREATIVE_RUN_ENDPOINT}/${encodeURIComponent(runId)}/events`,
    accessToken,
    query: { afterSequence: String(afterSequence || 0) },
    onEvent,
    signal,
    errorMessage: 'Unable to open Creative Run event stream',
  })
}
