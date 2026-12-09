import { beforeEach, describe, expect, it } from 'vitest'
import {
  buildPromptDraftResumeKey,
  clearPendingPromptDraft,
  getPendingPromptDraft,
  listPendingPromptDrafts,
  resetPendingPromptDraftStoreForTest,
  savePendingPromptDraft,
  updatePendingPromptDraftStatus,
} from './pendingPromptDraftStore'

describe('pendingPromptDraftStore', () => {
  beforeEach(() => {
    resetPendingPromptDraftStoreForTest()
  })

  it('builds stable distinct resume keys for saved visuals, new visuals, and shots', () => {
    expect(
      buildPromptDraftResumeKey({
        projectId: 7,
        field: 'IMAGE_PROMPT',
        visualId: 201,
      }),
    ).toBe('p:7:f:IMAGE_PROMPT:v:201')

    expect(
      buildPromptDraftResumeKey({
        projectId: 7,
        field: 'IMAGE_PROMPT',
        request: { assetId: 101, image: { visualKind: 'FRONT' } },
      }),
    ).toBe('p:7:f:IMAGE_PROMPT:v:new:a:101:k:FRONT')

    expect(
      buildPromptDraftResumeKey({
        projectId: 7,
        field: 'VIDEO_PROMPT',
        request: { shotId: 55 },
      }),
    ).toBe('p:7:f:VIDEO_PROMPT:s:55')
  })

  it('saves, reads, respects expectedRunId on clear, and expires stale entries', () => {
    const key = 'p:7:f:IMAGE_PROMPT:v:201'
    savePendingPromptDraft(key, 'run-1', 1_000)
    expect(getPendingPromptDraft(key, 2_000)?.runId).toBe('run-1')

    // 不匹配的 expectedRunId 不会误删最新任务
    savePendingPromptDraft(key, 'run-2', 3_000)
    clearPendingPromptDraft(key, 'run-1', 3_500)
    expect(getPendingPromptDraft(key, 4_000)?.runId).toBe('run-2')

    // 匹配时正常清理
    clearPendingPromptDraft(key, 'run-2', 4_500)
    expect(getPendingPromptDraft(key, 5_000)).toBeNull()

    // 超过 30 分钟自动失效
    savePendingPromptDraft(key, 'run-3', 10_000)
    expect(getPendingPromptDraft(key, 10_000 + 31 * 60 * 1000)).toBeNull()
  })

  it('supports concurrent multi-slot new-visual drafts, listing by project, and READY transitions', () => {
    const slotA = buildPromptDraftResumeKey({
      projectId: 7,
      field: 'IMAGE_PROMPT',
      slotId: 'slot-a',
      request: { assetId: 101, image: { visualKind: 'FRONT' } },
    })
    const slotB = buildPromptDraftResumeKey({
      projectId: 7,
      field: 'IMAGE_PROMPT',
      slotId: 'slot-b',
      request: { assetId: 101, image: { visualKind: 'FRONT' } },
    })
    expect(slotA).not.toBe(slotB)

    savePendingPromptDraft(slotA, 'run-a', 1_000, {
      projectId: '7',
      field: 'IMAGE_PROMPT',
      assetId: 101,
      visualKind: 'FRONT',
      slotId: 'slot-a',
      label: '正面',
    })
    savePendingPromptDraft(slotB, 'run-b', 2_000, {
      projectId: '7',
      field: 'IMAGE_PROMPT',
      assetId: 101,
      visualKind: 'FRONT',
      slotId: 'slot-b',
      label: '正面变体',
    })
    savePendingPromptDraft('p:99:f:IMAGE_PROMPT:v:1', 'run-other', 3_000, {
      projectId: '99',
      field: 'IMAGE_PROMPT',
      assetId: 999,
      visualId: 1,
    })

    const project7 = listPendingPromptDrafts(7, 4_000)
    expect(project7.map((item) => item.runId)).toEqual(['run-a', 'run-b'])
    expect(project7.every((item) => item.status === 'RUNNING')).toBe(true)

    updatePendingPromptDraftStatus(slotA, 'run-a', 'READY', 5_000)
    expect(getPendingPromptDraft(slotA, 5_000)?.status).toBe('READY')
    expect(getPendingPromptDraft(slotB, 5_000)?.status).toBe('RUNNING')
  })
})
