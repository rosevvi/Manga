import { authorizedRequest } from './authorizedApi'
import { projectEndpoint } from '../constants/project'
import { getErrorStatus } from '@/lib/errors'
import { CREATIVE_TERMINAL_STATUSES } from '../constants/changeSet'

/** Fields accepted by the prompt draft endpoint. */
export const PROMPT_DRAFT_FIELD = Object.freeze({
  IMAGE_PROMPT: 'IMAGE_PROMPT',
  IMAGE_NEGATIVE_PROMPT: 'IMAGE_NEGATIVE_PROMPT',
  ASSET_PROFILE: 'ASSET_PROFILE',
  WORLD_VISUAL_BIBLE: 'WORLD_VISUAL_BIBLE',
  SHOT_IMAGE_PROMPT: 'SHOT_IMAGE_PROMPT',
  SHOT_CONTENT: 'SHOT_CONTENT',
  SHOT_DIALOGUE: 'SHOT_DIALOGUE',
  SHOT_SOUND_EFFECT: 'SHOT_SOUND_EFFECT',
  SHOT_STAGING: 'SHOT_STAGING',
  VIDEO_PROMPT: 'VIDEO_PROMPT',
} as const)

export type PromptDraftField = (typeof PROMPT_DRAFT_FIELD)[keyof typeof PROMPT_DRAFT_FIELD]

/** Languages supported by bilingual prompt switching. */
export const PROMPT_LANGUAGE = Object.freeze({
  EN: 'EN',
  ZH: 'ZH',
} as const)

/** 用户在表单中附加给 AI 提示词设计师的引导关键词最大长度，与后端 PromptDraftConstants 一致。 */
export const PROMPT_USER_INSTRUCTION_MAX_LENGTH = 1000

export type PromptLanguage = (typeof PROMPT_LANGUAGE)[keyof typeof PROMPT_LANGUAGE]

export interface PromptDraftResult {
  runId: string
  status: string
  value?: string | null
  valueZh?: string | null
  /** 携带 autoApply=true 的草稿任务是否已由后端完成持久化落库。 */
  persisted?: boolean | null
  /** 自动落库未生效或被跳过时的明确原因说明。 */
  persistError?: string | null
  errorMessage?: string | null
}

export interface PromptTranslatePayload {
  field: PromptDraftField
  sourceText: string
  sourceLanguage: PromptLanguage
  targetLanguage: PromptLanguage
  visualKind?: string | null
  visualId?: number | null
  shotId?: number | null
}

const DRAFT_POLL_INTERVAL_MS = 1200
const DRAFT_READ_RETRY_LIMIT = 3
const DRAFT_ENDPOINT = '/prompt-drafts'
const TRANSLATE_SUBPATH = '/translate'

function waitForDraft(signal: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    signal.throwIfAborted()
    const timer = window.setTimeout(() => {
      signal.removeEventListener('abort', stop)
      resolve()
    }, DRAFT_POLL_INTERVAL_MS)
    function stop() {
      window.clearTimeout(timer)
      reject(signal.reason)
    }
    signal.addEventListener('abort', stop, { once: true })
  })
}

/** 读取编辑器和任务详情共用的已持久化草稿状态。 */
export function getPromptDraft(
  accessToken: string,
  projectId: string | number,
  runId: string,
  signal?: AbortSignal,
): Promise<PromptDraftResult> {
  return authorizedRequest(
    accessToken,
    `${projectEndpoint(projectId)}${DRAFT_ENDPOINT}/${encodeURIComponent(runId)}`,
    { signal },
  )
}

/** 按固定间隔轮询提示词任务直至终态；若未传入初始快照会先立即拉取一次，实现退出重进秒级恢复。 */
export async function pollPromptDraft(
  accessToken: string,
  projectId: string | number,
  runId: string,
  signal: AbortSignal,
  initialDraft?: PromptDraftResult | null,
): Promise<PromptDraftResult> {
  let draft: PromptDraftResult = initialDraft
    ?? await getPromptDraft(accessToken, projectId, runId, signal)
  let failures = 0
  while (!CREATIVE_TERMINAL_STATUSES.has(draft.status)) {
    await waitForDraft(signal)
    try {
      draft = await getPromptDraft(accessToken, projectId, runId, signal)
      failures = 0
    } catch (failure: unknown) {
      const status = getErrorStatus(failure) ?? 0
      const temporary = failure instanceof TypeError || status === 429 || status >= 500
      if (signal.aborted || !temporary || ++failures > DRAFT_READ_RETRY_LIMIT) throw failure
    }
  }
  return draft
}

/** 提交提示词任务并按固定间隔轮询直至终态，支持提交即回调保存 runId 以实现无感续接。 */
async function submitAndPollPromptTask(
  accessToken: string,
  projectId: string | number,
  endpointPath: string,
  payload: Record<string, unknown>,
  signal: AbortSignal,
  options?: {
    abortSubmitOnCancel?: boolean
    onSubmitted?: (draft: PromptDraftResult) => void
  },
): Promise<PromptDraftResult> {
  const requestId = globalThis.crypto.randomUUID()
  const draft: PromptDraftResult = await authorizedRequest(accessToken, endpointPath, {
    method: 'POST',
    body: JSON.stringify({ ...payload, requestId }),
    signal: options?.abortSubmitOnCancel === false ? undefined : signal,
  })
  if (!draft?.runId) throw new Error('未收到提示词任务标识，请重试。')
  options?.onSubmitted?.(draft)
  signal.throwIfAborted()
  return pollPromptDraft(accessToken, projectId, draft.runId, signal, draft)
}

/** Submit once, then read the result until it finishes or the editor leaves its scope. */
export function generatePromptDraft(
  accessToken: string,
  projectId: string | number,
  request: Record<string, unknown>,
  signal: AbortSignal,
  options?: { onSubmitted?: (draft: PromptDraftResult) => void },
): Promise<PromptDraftResult> {
  const path = `${projectEndpoint(projectId)}${DRAFT_ENDPOINT}`
  return submitAndPollPromptTask(accessToken, projectId, path, request, signal, {
    abortSubmitOnCancel: false,
    onSubmitted: options?.onSubmitted,
  })
}

/** 在英文主提示词与中文展示/编辑译文之间执行保真互译。 */
export function translatePromptDraft(
  accessToken: string,
  projectId: string | number,
  request: PromptTranslatePayload,
  signal: AbortSignal,
): Promise<PromptDraftResult> {
  const path = `${projectEndpoint(projectId)}${DRAFT_ENDPOINT}${TRANSLATE_SUBPATH}`
  return submitAndPollPromptTask(
    accessToken,
    projectId,
    path,
    {
      field: request.field,
      sourceText: request.sourceText,
      sourceLanguage: request.sourceLanguage,
      targetLanguage: request.targetLanguage,
      visualKind: request.visualKind ?? undefined,
      visualId: request.visualId ?? undefined,
      shotId: request.shotId ?? undefined,
    },
    signal,
  )
}
