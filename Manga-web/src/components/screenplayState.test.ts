import { describe, expect, it } from 'vitest'
import type { ChapterProduction, ScreenplayStage } from '@/api/screenplayApi'
import { screenplayPolling, screenplayStatus, stageDuration } from './screenplayState'

const waiting: ScreenplayStage = { status: 'PENDING', startedAt: null, finishedAt: null, model: null, error: null }
const production: ChapterProduction = {
  version: 1, editionNumber: 0, sourceRevision: 1, mode: null, analysis: waiting, writing: waiting,
  summary: '', script: null, edited: false, ready: false, canEdit: true, scriptCurrent: false,
}

describe('剧本制作进度', () => {
  it('排队和执行期间轮询，前序失败或原文过期后停止', () => {
    expect(screenplayPolling(production)).toBeGreaterThan(0)
    expect(screenplayPolling({ ...production, analysis: { ...waiting, status: 'RUNNING' } })).toBeGreaterThan(0)
    for (const status of ['FAILED', 'STALE'] as const) {
      const stopped = { ...production, analysis: { ...waiting, status } }
      expect(screenplayStatus(stopped)).toBe(status)
      expect(screenplayPolling(stopped)).toBe(false)
    }
  })

  it('前章阻塞时降低轮询频率，选择原文后不再等待编剧', () => {
    const blocked = { ...production, analysis: { ...waiting, status: 'BLOCKED' as const } }
    expect(screenplayPolling(blocked)).toBeGreaterThan(Number(screenplayPolling(production)))
    expect(screenplayPolling({ ...blocked, mode: 'ORIGINAL', ready: true })).toBe(false)
  })

  it('执行中按开始时间实时计算，完成后固定耗时', () => {
    const startedAt = '2026-12-01T10:00:00'
    const now = Date.parse('2026-12-01T10:10:22')
    expect(stageDuration(waiting, now)).toBe('')
    expect(stageDuration({ ...waiting, status: 'RUNNING', startedAt }, now)).toBe('10:22')
    expect(stageDuration({ ...waiting, status: 'COMPLETED', startedAt, finishedAt: '2026-12-01T10:01:32' }, now)).toBe('01:32')
  })
})
