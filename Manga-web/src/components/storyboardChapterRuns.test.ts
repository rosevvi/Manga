import { describe, expect, it } from 'vitest'
import { CREATIVE_OPERATION } from '@/constants/creative'
import {
  extractActiveChapterStoryboardRuns,
  findCompletedStoryboardRunIds,
  mergeChapterStoryboardRuns,
  pruneObservedOptimisticRuns,
  storyboardRunDisplay,
} from './storyboardChapterRuns'

describe('storyboardChapterRuns', () => {
  it('extracts latest active storyboard generation run per chapter and ignores terminal or unrelated runs', () => {
    const runs = extractActiveChapterStoryboardRuns({
      items: [
        {
          id: 12,
          runId: 'run-ch1-old',
          operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD,
          targetId: 101,
          status: 'QUEUED',
        },
        {
          id: 18,
          runId: 'run-ch1-new',
          operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD,
          targetId: 101,
          status: 'ACTIVE',
        },
        {
          id: 19,
          runId: 'run-ch2-done',
          operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD,
          targetId: 102,
          status: 'COMPLETED',
        },
        {
          id: 20,
          runId: 'run-video-active',
          operationType: CREATIVE_OPERATION.GENERATE_SHOT_VIDEO,
          targetId: 102,
          status: 'ACTIVE',
        },
      ],
      activeRun: {
        id: 15,
        runId: 'run-ch3-waiting',
        operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD,
        targetId: 103,
        status: 'WAITING',
      },
    })

    expect(runs).toEqual({
      '101': { runId: 'run-ch1-new', chapterId: '101', status: 'ACTIVE', id: 18 },
      '103': { runId: 'run-ch3-waiting', chapterId: '103', status: 'WAITING', id: 15 },
    })
  })

  it('retains optimistic runs across stale polls and prunes them once observed or superseded', () => {
    const optimistic = {
      '101': { runId: 'run-fresh', chapterId: '101', status: 'QUEUED' },
      '102': { runId: 'run-older', chapterId: '102', status: 'QUEUED' },
    }

    // 过期快照未包含乐观任务时保持原状，防止目录闪动
    const afterStale = pruneObservedOptimisticRuns(optimistic, { items: [] })
    expect(afterStale).toBe(optimistic)

    // 服务端快照返回 run-fresh（哪怕已失败终态）且为 102 返回了新的活跃任务后，均应移出乐观表
    const afterObserved = pruneObservedOptimisticRuns(optimistic, {
      items: [
        {
          id: 30,
          runId: 'run-fresh',
          operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD,
          targetId: 101,
          status: 'FAILED',
        },
        {
          id: 31,
          runId: 'run-ch2-server',
          operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD,
          targetId: 102,
          status: 'ACTIVE',
        },
      ],
    })
    expect(afterObserved).toEqual({})

    // 合并时服务端状态优先覆盖同章节的乐观态
    const merged = mergeChapterStoryboardRuns(
      { '101': { runId: 'run-fresh', chapterId: '101', status: 'ACTIVE', id: 32 } },
      optimistic,
    )
    expect(merged['101'].status).toBe('ACTIVE')
    expect(merged['102'].runId).toBe('run-older')
  })

  it('detects storyboard runs that just transitioned to COMPLETED for auto-refresh', () => {
    const previous = {
      '101': { runId: 'run-ok', chapterId: '101', status: 'WAITING', id: 10 },
      '102': { runId: 'run-fail', chapterId: '102', status: 'ACTIVE', id: 11 },
      '103': { runId: 'run-still', chapterId: '103', status: 'ACTIVE', id: 12 },
    }
    const next = {
      '103': { runId: 'run-still', chapterId: '103', status: 'ACTIVE', id: 12 },
    }
    const page = {
      items: [
        { id: 10, runId: 'run-ok', operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD, targetId: 101, status: 'COMPLETED' },
        { id: 11, runId: 'run-fail', operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD, targetId: 102, status: 'FAILED' },
        { id: 12, runId: 'run-still', operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD, targetId: 103, status: 'ACTIVE' },
      ],
    }

    expect(findCompletedStoryboardRunIds(previous, next, page)).toEqual(['run-ok'])
  })

  it('maps each live run status to crisp display labels and spinner flags', () => {
    expect(storyboardRunDisplay('QUEUED')).toMatchObject({ label: '排队解析镜头…', spinning: true, tone: 'active' })
    expect(storyboardRunDisplay('ACTIVE')).toMatchObject({ label: '正在解析镜头…', spinning: true, tone: 'active' })
    expect(storyboardRunDisplay('CANCEL_REQUESTED')).toMatchObject({ label: '正在停止解析…', spinning: true, tone: 'active' })
    expect(storyboardRunDisplay('WAITING')).toMatchObject({ label: '分镜提案待确认', spinning: false, tone: 'waiting' })
    expect(storyboardRunDisplay('ACTIVE').emptyTitle('第1章 初入')).toBe('正在解析《第1章 初入》镜头…')
    expect(storyboardRunDisplay('WAITING').emptyTitle('第1章 初入')).toBe('《第1章 初入》分镜提案待确认')
  })
})
