import { CREATIVE_TERMINAL_STATUSES } from '../constants/changeSet'
import { groupConversationThoughts, isAgentActivity, timelineCards } from './creativeTimeline'

const STEP_EVENTS = new Set(['STEP_STARTED', 'STEP_COMPLETED', 'STEP_FAILED'])
const RUN_END = new Set(['RUN_COMPLETED', 'RUN_FAILED', 'RUN_CANCELLED'])

export interface BuildConversationTimelineInput {
  events: any[]
  run?: any
  historyOnly?: boolean
  persistedAnswer?: string | null
}

/** Project the public event journal into the same chronological rows for live and restored turns. */
export function buildConversationTimeline({
  events,
  run,
  historyOnly = false,
  persistedAnswer,
}: BuildConversationTimelineInput) {
  const lastRunEvent = events.findLast(({ type }) => RUN_END.has(type))
  const finished =
    historyOnly || Boolean(lastRunEvent) || CREATIVE_TERMINAL_STATUSES.has(run?.status)
  const root: any[] = []
  const lastStepEvent = new Map<string, any>()
  const toolById = new Map<string, any>(
    events.filter((item) => item.type === 'TOOL_STARTED').map((item) => [item.id, item]),
  )

  for (const item of timelineCards(events, run)) {
    const { stepId, type } = item
    if (stepId && STEP_EVENTS.has(type)) {
      lastStepEvent.set(stepId, item)
    }
    if (isAgentActivity(type) && (type.startsWith('TOOL_') || item.resultSummary)) {
      const started = toolById.get(item.id)
      root.push(started ? { ...item, occurredAt: started.occurredAt } : item)
    }
  }

  const closeTime = lastRunEvent?.occurredAt || run?.finishedAt
  const grouped = groupConversationThoughts(root)
  const items: any[] = grouped.map((item, index) => {
    const next = grouped[index + 1]
    const lifecycle = lastStepEvent.get(item.stepId)
    const ended = lifecycle && lifecycle.sequence > item.sequence && (
      lifecycle.type !== 'STEP_STARTED' ||
      (item.ownerEpoch != null && lifecycle.ownerEpoch !== item.ownerEpoch)
    )
    return {
      ...item,
      streaming: !finished && !next && !ended,
      endedAt: next?.occurredAt || (ended && lifecycle.occurredAt) || closeTime,
    }
  })
  if (persistedAnswer && !items.some((item) => item.type === 'CONTENT_DELTA')) {
    items.push({ id: 'persisted-answer', type: 'CONTENT_DELTA', resultSummary: persistedAnswer })
  }
  return { items, active: !finished }
}
