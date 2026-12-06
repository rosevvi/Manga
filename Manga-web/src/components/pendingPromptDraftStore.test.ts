import { beforeEach, describe, expect, it } from 'vitest'
import {
  buildPromptDraftResumeKey,
  clearPendingPromptDraft,
  getPendingPromptDraft,
  resetPendingPromptDraftStoreForTest,
  savePendingPromptDraft,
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
})
