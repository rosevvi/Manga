import { authorizedRequest } from './authorizedApi'
import { projectEndpoint } from '../constants/project'
import { CREATIVE_TERMINAL_STATUSES } from '../constants/changeSet'

/** Fields accepted by the prompt draft endpoint. */
export const PROMPT_DRAFT_FIELD = Object.freeze({
  IMAGE_PROMPT: 'IMAGE_PROMPT',
  IMAGE_NEGATIVE_PROMPT: 'IMAGE_NEGATIVE_PROMPT',
  SHOT_CONTENT: 'SHOT_CONTENT',
  SHOT_DIALOGUE: 'SHOT_DIALOGUE',
  SHOT_SOUND_EFFECT: 'SHOT_SOUND_EFFECT',
  VIDEO_PROMPT: 'VIDEO_PROMPT',
} as const)

const DRAFT_POLL_INTERVAL_MS = 1200
const DRAFT_READ_RETRY_LIMIT = 3
const DRAFT_ENDPOINT = '/prompt-drafts'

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
) {
  return authorizedRequest(
    accessToken,
    `${projectEndpoint(projectId)}${DRAFT_ENDPOINT}/${encodeURIComponent(runId)}`,
    { signal },
  )
}

/** Submit once, then read the result until it finishes or the editor leaves its scope. */
export async function generatePromptDraft(
  accessToken: string,
  projectId: string | number,
  request: Record<string, unknown>,
  signal: AbortSignal,
) {
  const path = `${projectEndpoint(projectId)}${DRAFT_ENDPOINT}`
  const requestId = globalThis.crypto.randomUUID()
  let draft = await authorizedRequest(accessToken, path, {
    method: 'POST',
    body: JSON.stringify({ ...request, requestId }),
    signal,
  })
  if (!draft?.runId) throw new Error('未收到提示词生成任务，请重试。')

  let failures = 0
  while (!CREATIVE_TERMINAL_STATUSES.has(draft.status)) {
    await waitForDraft(signal)
    try {
      draft = await getPromptDraft(accessToken, projectId, draft.runId, signal)
      failures = 0
    } catch (failure: any) {
      const temporary =
        failure instanceof TypeError || failure?.status === 429 || (failure?.status ?? 0) >= 500
      if (signal.aborted || !temporary || ++failures > DRAFT_READ_RETRY_LIMIT) throw failure
    }
  }
  return draft
}
