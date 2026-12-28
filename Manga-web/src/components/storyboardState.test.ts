import { describe, expect, it } from 'vitest'
import type { BoardBeat, BoardImage, BoardView } from '@/api/storyboardApi'
import { beatImages, boardEntries, boardRunning, directingEntries, directorConflict, editBeat, toggleImage } from './storyboardState'

const first: BoardBeat = {
  id: 'a', title: '问路', durationSeconds: 12, purpose: '追问行踪', summary: '男子打听小船去向。', blockIds: ['line'],
  assets: [{ assetId: 1, variantId: 17, kind: 'CHARACTER', name: '船夫' }],
}
const beats = [first, { ...first, id: 'b', title: '沉默' }, { ...first, id: 'c', title: '上船' }]
const plan = { chapterSummary: '码头问路', scenes: [{
  title: '码头', realityMode: 'PHYSICAL' as const, timeAndWeather: '晴', coreConflict: '隐瞒', emotionalArc: '疑虑', exclusions: [], beats,
}] }
const board: BoardView = {
  version: 2, ready: true, editable: true, stale: false, editionNumber: 1, plan, images: [], completed: 1, total: 1,
  scripts: ['a', 'c'].map(beatId => ({ beatId, durationSeconds: 12, artifactIds: [], script: '沉默', endState: '背对河水' })),
}

describe('剧情段和导演脚本', () => {
  it('整章续作从第一段缺失脚本开始，含后续独立试做的段落', () => {
    const entries = boardEntries(board)
    expect(directingEntries(entries).map(item => item.beat.id)).toEqual(['b', 'c'])
    expect(directingEntries(entries, 'a').map(item => item.beat.id)).toEqual(['a'])
    expect(directingEntries(entries.slice(0, 1))).toEqual([])
  })

  it('编辑分镜不修改查询快照，保留片段与出场资产', () => {
    const next = editBeat(plan, { ...first, title: '询问' })
    expect(next.scenes[0].beats[0]).toEqual({ ...first, title: '询问' })
    expect(next.scenes[0].beats[1]).toBe(beats[1])
    expect(plan.scenes[0].beats[0].title).toBe('问路')
  })

  it('只显示本段匹配形态和通用图，取消后其余编号顺延', () => {
    const image: BoardImage = { assetId: 1, artifactId: 12, name: '正面', url: 'front.png' }
    const options = [image, { ...image, variantId: 17, artifactId: 8 }, { ...image, variantId: 21, artifactId: 25 },
      { ...image, assetId: 3, artifactId: 16 }]
    expect(beatImages(first, options).map(item => item.artifactId)).toEqual([12, 8])
    const selected = toggleImage([8], 12)
    expect(selected).toEqual([8, 12])
    expect(toggleImage(selected, 8)).toEqual([12])
  })

  it('时长和参考图上限按段检查，未选择时可用无图模型', () => {
    expect(directorConflict(beats, {}, 12, 0)).toBe('')
    expect(directorConflict(beats, { b: [3] }, undefined, 0)).toContain('沉默')
    expect(directorConflict(beats, { b: [3], a: [3] }, undefined, 1)).toBe('')
    expect(directorConflict(beats, {}, 5)).toContain('12 秒')
  })

  it('恢复时可识别任一阶段的活动状态，失败后允许新提交', () => {
    const stage = { startedAt: null, finishedAt: null, error: null, model: null }
    expect(boardRunning({ ...board, planning: { ...stage, status: 'PENDING' } })).toBe(true)
    expect(boardRunning({ ...board, directing: { ...stage, status: 'RUNNING' } })).toBe(true)
    expect(boardRunning({ ...board, directing: { ...stage, status: 'FAILED' } })).toBe(false)
  })
})
