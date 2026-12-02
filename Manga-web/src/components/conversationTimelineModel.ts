import { CREATIVE_TERMINAL_STATUSES } from '../constants/changeSet'
import { CREATIVE_STEP_TERMINAL } from '../constants/collaboration'
import { groupConversationThoughts, isAgentActivity, timelineCards } from './creativeTimeline'

const STEP_STATE: Readonly<Record<string, string>> = Object.freeze({
  STEP_STARTED: 'RUNNING',
  STEP_COMPLETED: 'COMPLETED',
  STEP_FAILED: 'FAILED',
})
const ACTIVE_WORKER = new Set([
  'RUNNING',
  'READY',
  'WAITING_CHILDREN',
  'WAITING_APPROVAL',
  'WAITING_JOB',
  'WAITING_REPAIR_CONFIRMATION',
])
const RUN_END = new Set(['RUN_COMPLETED', 'RUN_FAILED', 'RUN_CANCELLED'])

export interface BuildConversationTimelineInput {
  events: any[]
  graph?: any
  run?: any
  historyOnly?: boolean
  persistedAnswer?: string | null
}

/** Project the public event journal into the same chronological rows for live and restored turns. */
export function buildConversationTimeline({
  events,
  graph,
  run,
  historyOnly = false,
  persistedAnswer,
}: BuildConversationTimelineInput) {
  const lastRunEvent = events.findLast(({ type }) => RUN_END.has(type))
  const finished =
    historyOnly || Boolean(lastRunEvent) || CREATIVE_TERMINAL_STATUSES.has(run?.status)
  const steps = new Map<string, any>(
    (graph?.nodes || []).map((node: any) => [node.stepId, { ...node, items: [] }]),
  )
  const root: any[] = []
  const registeredWorkers = new Set<string>()
  const lastStepEvent = new Map<string, any>()
  const toolById = new Map<string, any>(
    events.filter((item) => item.type === 'TOOL_STARTED').map((item) => [item.id, item]),
  )

  for (const item of timelineCards(events, true, run)) {
    const { stepId, parentStepId, type } = item
    const activity = isAgentActivity(type)
    if (stepId && !steps.has(stepId) && (activity || STEP_STATE[type])) {
      steps.set(stepId, { stepId, parentStepId, displayName: item.agentName, items: [] })
    }
    const step = stepId ? steps.get(stepId) : undefined
    if (step?.parentStepId && !registeredWorkers.has(stepId) && (activity || STEP_STATE[type])) {
      registeredWorkers.add(stepId)
      const parent = steps.get(step.parentStepId)
      const siblings = parent?.parentStepId ? parent.items : root
      siblings.push({ id: stepId, type: 'SUB_AGENT', step, occurredAt: item.occurredAt })
    }
    if (stepId && STEP_STATE[type]) {
      lastStepEvent.set(stepId, item)
    }
    if (activity && (type.startsWith('TOOL_') || item.resultSummary)) {
      const started = toolById.get(item.id)
      const row = started ? { ...item, occurredAt: started.occurredAt } : item
      const rows = step?.parentStepId ? step.items : root
      rows.push(row)
    }
  }

  const closeTime = lastRunEvent?.occurredAt || run?.finishedAt
  const decorate = (rows: any[], active: boolean, stoppedAt?: string): any[] => {
    const grouped = groupConversationThoughts(rows)
    return grouped.map((item: any, index: number) => {
      if (item.type === 'SUB_AGENT') {
        const { step } = item
        const lifecycle = lastStepEvent.get(step.stepId)
        const eventIsCurrent = lifecycle && lifecycle.sequence > (graph?.throughSequence || 0)
        const latestStatus = eventIsCurrent
          ? STEP_STATE[lifecycle.type]
          : step.status || (lifecycle ? STEP_STATE[lifecycle.type] : undefined)
        const running = active && (!latestStatus || ACTIVE_WORKER.has(latestStatus))
        const status = !active && latestStatus && ACTIVE_WORKER.has(latestStatus) ? 'CANCELLED' : latestStatus
        const children = decorate(
          step.items,
          running,
          lifecycle?.finishedAt || (!running && lifecycle?.occurredAt) || stoppedAt,
        )
        return { ...item, status, active: running, children }
      }
      const next = grouped[index + 1]
      const step = item.stepId ? steps.get(item.stepId) : undefined
      const lifecycle = item.stepId ? lastStepEvent.get(item.stepId) : undefined
      const ended =
        lifecycle &&
        lifecycle.sequence > item.sequence &&
        (lifecycle.type !== 'STEP_STARTED' ||
          (item.ownerEpoch != null && lifecycle.ownerEpoch !== item.ownerEpoch))
      const streaming =
        active && !next && !ended && !CREATIVE_STEP_TERMINAL.has(step?.status)
      return {
        ...item,
        streaming,
        endedAt: next?.occurredAt || (ended && lifecycle.occurredAt) || stoppedAt,
      }
    })
  }

  const items = decorate(root, !finished, closeTime)
  if (persistedAnswer && !items.some((item) => item.type === 'CONTENT_DELTA')) {
    items.push({ id: 'persisted-answer', type: 'CONTENT_DELTA', resultSummary: persistedAnswer })
  }
  return { items, active: !finished }
}
