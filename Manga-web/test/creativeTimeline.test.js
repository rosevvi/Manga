import { test } from 'vitest'
import assert from 'node:assert/strict'
import { timelineCards, loadTimelineSince, createSequenceBuffer, taskActionSequences, groupConversationThoughts } from '../src/components/creativeTimeline'
import { buildConversationTimeline } from '../src/components/conversationTimelineModel'

const started = { id: 'r:1', sequence: 1, type: 'TOOL_STARTED', stepId: 's', ownerEpoch: 1, actionId: 'tool', status: 'RUNNING', startedAt: '2026-11-14T12:00:00' }

test('completion merges into original position and preserves start time after repeated pages', () => {
  const end = { ...started, id: 'r:3', sequence: 3, type: 'TOOL_COMPLETED', status: 'SUCCESS', resultSummary: '3 项资产', startedAt: null }
  const events = [...new Map([started, { id: 'r:2', type: 'CONTENT_DELTA', resultSummary: '正文' }, end, end].map((event) => [event.id, event])).values()]
  const cards = timelineCards(events)
  assert.equal(cards.length, 2)
  assert.equal(cards[0].id, started.id)
  assert.equal(cards[0].status, 'SUCCESS')
  assert.equal(cards[0].startedAt, started.startedAt)
  assert.equal(started.status, 'RUNNING')
})

test('late and retried executions have separate tool cards and old running tools converge', () => {
  const next = { id: 'r:2', type: 'STEP_STARTED', stepId: 's', ownerEpoch: 2, occurredAt: '2026-11-14T12:01:00' }
  const tool = { ...started, id: 'r:3', ownerEpoch: 2 }
  const cards = timelineCards([started, next, tool])
  assert.equal(cards[0].status, 'INTERRUPTED')
  assert.equal(cards[2].status, 'RUNNING')
})

test('terminal snapshot ends unfinished tools even when legacy events omit completion', () => {
  const cards = timelineCards([started], { status: 'FAILED', finishedAt: '2026-11-14T12:02:00' })
  assert.equal(cards[0].status, 'INTERRUPTED')
  assert.equal(cards[0].finishedAt, '2026-11-14T12:02:00')
})

test('a failed later page does not consume the earlier page cursor', async () => {
  let cursor = 0
  const failing = async (after) => {
    if (after === 0) return { items: [started], throughSequence: 1, hasMore: true }
    throw new Error('connection interrupted')
  }
  await assert.rejects(async () => { cursor = (await loadTimelineSince(failing, cursor)).cursor }, /connection interrupted/)
  assert.equal(cursor, 0)
  const calls = []
  const restored = await loadTimelineSince(async (after) => {
    calls.push(after)
    return after === 0 ? { items: [started], throughSequence: 1, hasMore: true }
      : { items: [{ ...started, id: 'r:2', type: 'TOOL_COMPLETED', status: 'SUCCESS' }], throughSequence: 2, hasMore: false }
  }, cursor)
  assert.deepEqual(calls, [0, 1])
  assert.equal(restored.cursor, 2)
  assert.equal(timelineCards(restored.items)[0].status, 'SUCCESS')
})

test('out-of-order SSE waits for the gap and repeated replay never duplicates events', () => {
  const buffer = createSequenceBuffer()
  assert.deepEqual(buffer.push([{ id: 'r:2', sequence: 2 }]), [])
  assert.equal(buffer.hasGap, true)
  assert.deepEqual(buffer.push([{ id: 'r:1', sequence: 1 }]).map((item) => item.sequence), [1, 2])
  assert.equal(buffer.cursor, 2)
  assert.deepEqual(buffer.push([{ id: 'r:1', sequence: 1 }, { id: 'r:2', sequence: 2 }]), [])
})

test('successful pages can be rendered before a later page fails', async () => {
  const visible = []
  await assert.rejects(loadTimelineSince(async (cursor) => {
    if (!cursor) return { items: [{ sequence: 1 }], throughSequence: 1, hasMore: true }
    throw new Error('second page failed')
  }, 0, () => false, (items) => visible.push(...items)), /second page failed/)
  assert.deepEqual(visible.map((item) => item.sequence), [1])
})

test('reasoning and text blocks remain separate', () => {
  const events = [
    { id: 'r:1', sequence: 1, stepId: 'draft', type: 'REASONING_DELTA', resultSummary: '分析' },
    { id: 'r:2', sequence: 2, stepId: 'draft', type: 'CONTENT_DELTA', replyId: 'a', blockId: 'one', resultSummary: '正文甲' },
    { id: 'r:3', sequence: 3, stepId: 'draft', type: 'CONTENT_DELTA', replyId: 'a', blockId: 'two', resultSummary: '正文乙' },
  ]
  assert.equal(timelineCards(events).length, 3)
  assert.equal(timelineCards(events)[0].resultSummary, '分析')
})

test('conversation groups consecutive thoughts without moving tool results or mixing attempts', () => {
  const thought = { type: 'REASONING_DELTA', stepId: 'director', ownerEpoch: 1, replyId: 'model-reply' }
  const items = [
    { ...thought, id: 'first', resultSummary: '正在查询' },
    { ...thought, id: 'next', resultSummary: '项目。' },
    { ...started, id: 'tool' },
    { ...thought, id: 'after-tool', resultSummary: '继续分析。' },
    { ...thought, id: 'new-attempt', ownerEpoch: 2, resultSummary: '新尝试。' },
  ]
  const grouped = groupConversationThoughts(items)
  assert.deepEqual(grouped.map(({ id }) => id), ['first', 'tool', 'after-tool', 'new-attempt'])
  assert.equal(grouped[0].resultSummary, '正在查询项目。')
  assert.equal(items[0].resultSummary, '正在查询')
})

test('conversation closes the previous attempt and keeps tool results in journal order', () => {
  const root = { stepId: 'director', ownerEpoch: 1 }
  const events = [
    { ...root, type: 'REASONING_DELTA', resultSummary: '第一次分析' },
    { ...root, ownerEpoch: 2, type: 'STEP_STARTED' },
    { ...root, ownerEpoch: 2, type: 'TOOL_STARTED', actionId: 'tool', status: 'RUNNING' },
    { ...root, ownerEpoch: 2, type: 'TOOL_COMPLETED', actionId: 'tool', status: 'SUCCESS', resultSummary: '查询完成' },
    { ...root, ownerEpoch: 2, type: 'CONTENT_DELTA', resultSummary: '最终回答' },
  ].map((item, index) => ({ ...item, id: `r:${index + 1}`, sequence: index + 1 }))
  const retry = buildConversationTimeline({ events: events.slice(0, 2) })
  assert.equal(retry.items[0].streaming, false)
  const live = buildConversationTimeline({ events })
  assert.deepEqual(live.items.map(({ id }) => id), ['r:1', 'r:3', 'r:5'])
  assert.equal(live.items[1].resultSummary, '查询完成')
  assert.equal(live.items[2].streaming, true)
  const restored = buildConversationTimeline({ events, historyOnly: true, persistedAnswer: '最终回答' })
  assert.equal(restored.items.filter((item) => item.resultSummary === '最终回答').length, 1)
  assert.equal(restored.items[2].streaming, false)
})

test('committed approval and media events wake their panels without waking on token deltas', () => {
  const events = [
    { type: 'APPROVAL_REQUIRED', sequence: 2 }, { type: 'CONTENT_DELTA', sequence: 3 },
    { type: 'APPROVAL_DECIDED', sequence: 8 }, { type: 'ARTIFACT_CREATED', sequence: 12 },
    { type: 'TOOL_COMPLETED', sequence: 15 },
  ]
  assert.deepEqual(taskActionSequences(events.slice(0, 2)), { approval: 2, media: 0 })
  assert.deepEqual(taskActionSequences(events), { approval: 8, media: 12 })
})
