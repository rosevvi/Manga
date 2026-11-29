import { CREATIVE_TERMINAL_STATUSES } from '../constants/changeSet.js'
import { CREATIVE_STEP_TERMINAL } from '../constants/collaboration.js'
import { groupConversationThoughts, isAgentActivity, timelineCards } from './creativeTimeline.js'

const STEP_STATE = Object.freeze({ STEP_STARTED: 'RUNNING', STEP_COMPLETED: 'COMPLETED', STEP_FAILED: 'FAILED' })
const ACTIVE_WORKER = new Set(['RUNNING', 'READY', 'WAITING_CHILDREN', 'WAITING_APPROVAL', 'WAITING_JOB', 'WAITING_REPAIR_CONFIRMATION'])
const RUN_END = new Set(['RUN_COMPLETED', 'RUN_FAILED', 'RUN_CANCELLED'])

/** Project the public event journal into the same chronological rows for live and restored turns. */
export function buildConversationTimeline({ events, graph, run, historyOnly = false, persistedAnswer }) {
  const lastRunEvent = events.findLast(({ type }) => RUN_END.has(type))
  const finished = historyOnly || Boolean(lastRunEvent) || CREATIVE_TERMINAL_STATUSES.has(run?.status)
  const steps = new Map((graph?.nodes || []).map((node) => [node.stepId, { ...node, items: [] }]))
  const root = []
  const registeredWorkers = new Set()
  const lastStepEvent = new Map()
  const toolById = new Map(events.filter((item) => item.type === 'TOOL_STARTED').map((item) => [item.id, item]))

  for (const item of timelineCards(events, true, run)) {
    const { stepId, parentStepId, type } = item
    const activity = isAgentActivity(type)
    if (stepId && !steps.has(stepId) && (activity || STEP_STATE[type])) {
      steps.set(stepId, { stepId, parentStepId, displayName: item.agentName, items: [] })
    }
    const step = steps.get(stepId)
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
      // A later tool result updates its original row, including its original position in the turn.
      const started = toolById.get(item.id)
      const row = started ? { ...item, occurredAt: started.occurredAt } : item
      const rows = step?.parentStepId ? step.items : root
      rows.push(row)
    }
  }

  const closeTime = lastRunEvent?.occurredAt || run?.finishedAt
  const decorate = (rows, active, stoppedAt) => {
    const grouped = groupConversationThoughts(rows)
    return grouped.map((item, index) => {
      if (item.type === 'SUB_AGENT') {
        const { step } = item
        const lifecycle = lastStepEvent.get(step.stepId)
        const eventIsCurrent = lifecycle && lifecycle.sequence > (graph?.throughSequence || 0)
        const latestStatus = eventIsCurrent ? STEP_STATE[lifecycle.type] : step.status || STEP_STATE[lifecycle?.type]
        const running = active && (!latestStatus || ACTIVE_WORKER.has(latestStatus))
        const status = !active && ACTIVE_WORKER.has(latestStatus) ? 'CANCELLED' : latestStatus
        const children = decorate(step.items, running, lifecycle?.finishedAt || (!running && lifecycle?.occurredAt) || stoppedAt)
        return { ...item, status, active: running, children }
      }
      const next = grouped[index + 1]
      const step = steps.get(item.stepId)
      const lifecycle = lastStepEvent.get(item.stepId)
      const ended = lifecycle && lifecycle.sequence > item.sequence &&
        (lifecycle.type !== 'STEP_STARTED' || (item.ownerEpoch != null && lifecycle.ownerEpoch !== item.ownerEpoch))
      const streaming = active && !next && !ended && !CREATIVE_STEP_TERMINAL.has(step?.status)
      return { ...item, streaming, endedAt: next?.occurredAt || (ended && lifecycle.occurredAt) || stoppedAt }
    })
  }

  const items = decorate(root, !finished, closeTime)
  if (persistedAnswer && !items.some((item) => item.type === 'CONTENT_DELTA')) {
    items.push({ id: 'persisted-answer', type: 'CONTENT_DELTA', resultSummary: persistedAnswer })
  }
  return { items, active: !finished }
}
