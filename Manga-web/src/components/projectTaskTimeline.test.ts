import { describe, expect, it } from 'vitest'
import type { ProjectTurn } from '@/api/creativeConversationApi'
import { hasRun, isProcessing, projectTurns, turnDetails } from './projectTaskTimeline'

const sample: ProjectTurn = {
  id: 1, kind: 'IMPORT', content: '导入原著', status: 'RUNNING', createdAt: '2026-12-28T09:00:00',
  stages: [{ id: 12, agent: '资产识别师', status: 'RUNNING', runId: 'asset-run' }],
}

describe('项目任务会话', () => {
  it('更早消息与刷新页按提交顺序去重，以刷新后的状态为准', () => {
    const turns = projectTurns([
      { items: [{ ...sample, id: 2, status: 'COMPLETED' }, { ...sample, id: 3 }] },
      { items: [sample, { ...sample, id: 2 }] },
    ])
    expect(turns.map(turn => turn.id)).toEqual([1, 2, 3])
    expect(turns[1].status).toBe('COMPLETED')
  })

  it('导入后的自动识别可以从同一轮的阶段定位，独立提交时按运行定位', () => {
    expect(hasRun(sample, 'asset-run')).toBe(true)
    expect(hasRun(sample, 'other')).toBe(false)
    expect(hasRun(sample, null)).toBe(false)
    expect(hasRun({ ...sample, runId: 'chat-run', stages: [] }, 'chat-run')).toBe(true)
  })

  it('等待审批和运行中持续刷新，失败、停止或过期后停止快速轮询', () => {
    expect(['PENDING', 'ACTIVE', 'WAITING_APPROVAL', 'RUNNING'].every(isProcessing)).toBe(true)
    expect(['FAILED', 'CANCELLED', 'SKIPPED', 'COMPLETED', 'STALE'].some(isProcessing)).toBe(false)
  })

  it('同名章节按章节编号隔离，解析之后接手的任务沿用同一个详情入口', () => {
    const stage = { id: 31, agent: '剧本解析', stageKey: 'story_analyst', chapterId: 6, chapterTitle: '夜', status: 'COMPLETED' }
    const [first] = turnDetails({ ...sample, stages: [stage] }, false)
    expect(first.runIds).toEqual([])
    const groups = turnDetails({ ...sample, stages: [
      stage,
      { ...stage, stageKey: 'chapter_asset_extractor', id: 32, runId: 'a' },
      { ...stage, stageKey: 'asset_visual_designer', id: 33, runId: 'a' },
      { ...stage, id: 34, chapterId: 7 },
    ] }, false)
    expect(groups).toHaveLength(2)
    expect(groups[0].id).toBe(first.id)
    expect(groups[0].runIds).toEqual(['a'])
    expect(groups[0].stages.map(item => item.id)).toEqual([31, 32, 33])
    expect(groups[1].stages.map(item => item.id)).toEqual([34])
  })

  it('分镜、导演和画风对比无需关联对话任务，手动编辑及直接生图不查询模型分析', () => {
    for (const stageKey of ['storyboard_planner', 'performance_director', 'review']) {
      const groups = turnDetails({ ...sample, stages: [{ id: 1, stageKey, agent: '', status: 'COMPLETED' }] }, false)
      expect(groups[0].stages[0].stageKey).toBe(stageKey)
    }
    expect(turnDetails({ ...sample, stages: [{ id: 1, stageKey: 'edit', agent: '', status: 'COMPLETED' }] }, false)).toEqual([])
    const image = { id: 1, stageKey: 'image', runId: 'image-run', agent: '图片生成', status: 'COMPLETED' }
    const groups = turnDetails({ ...sample, runId: 'image-run', stages: [image] }, false)
    expect(groups).toHaveLength(1)
    expect(groups[0].stages).toEqual([])
    expect(groups[0].runIds).toEqual(['image-run'])
  })

  it('活跃对话沿用现有事件流，结束后保留对话及子任务入口', () => {
    const chat = { ...sample, runId: 'assistant' }
    expect(turnDetails(chat, true).map(item => item.id)).toEqual(['asset-run'])
    expect(turnDetails(chat, false).map(item => item.id)).toEqual(['assistant', 'asset-run'])
  })
})
