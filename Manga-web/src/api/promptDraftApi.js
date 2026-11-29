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
})

const DRAFT_POLL_INTERVAL_MS = 1200
const DRAFT_READ_RETRY_LIMIT = 3
const DRAFT_ENDPOINT = '/prompt-drafts'

function waitForDraft(signal) {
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

/** Submit once, then read the result until it finishes or the editor leaves its scope. */
export async function generatePromptDraft(accessToken, projectId, request, signal) {
  const path = `${projectEndpoint(projectId)}${DRAFT_ENDPOINT}`
  const requestId = globalThis.crypto.randomUUID()
  let draft = await authorizedRequest(accessToken, path, {
    method: 'POST', body: JSON.stringify({ ...request, requestId }), signal,
  })
  if (!draft?.runId) throw new Error('未收到提示词生成任务，请重试。')

  const statusPath = `${path}/${encodeURIComponent(draft.runId)}`
  let failures = 0
  while (!CREATIVE_TERMINAL_STATUSES.has(draft.status)) {
    await waitForDraft(signal)
    try {
      draft = await authorizedRequest(accessToken, statusPath, { signal })
      failures = 0
    } catch (failure) {
      const temporary = failure instanceof TypeError || failure.status === 429 || failure.status >= 500
      if (signal.aborted || !temporary || ++failures > DRAFT_READ_RETRY_LIMIT) throw failure
    }
  }
  return draft
}
