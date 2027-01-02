import { describe, expect, it } from 'vitest'
import type { BoardBeat, BoardImage, BoardView } from '@/api/storyboardApi'
import { beatImages, boardEntries, boardRunning, directingEntries, directionGroups, directorConflict, editBeat, toggleImage } from './storyboardState'

const first: BoardBeat = {
  id: 'a', joinPrevious: false, title: '问路', durationSeconds: 12, purpose: '追问行踪', summary: '男子打听小船去向。', blockIds: ['line'],
  assets: [{ assetId: 1, variantId: 17, kind: 'CHARACTER', name: '船夫' }],
}
const beats = [first, { ...first, joinPrevious: true, id: 'b', title: '沉默' }, { ...first, joinPrevious: true, id: 'c', title: '上船' }]
const plan = { chapterSummary: '码头问路', scenes: [{
  title: '码头', realityMode: 'PHYSICAL' as const, timeAndWeather: '晴', coreConflict: '隐瞒', emotionalArc: '疑虑', exclusions: [], beats,
}] }
const board: BoardView = {
  version: 2, ready: true, editable: true, stale: false, editionNumber: 1, plan, images: [], completed: 1, total: 1,
  scripts: ['a', 'c'].map(beatId => ({ beatIds: [beatId], durationSeconds: 12, artifactIds: [], script: '沉默', endState: '背对河水' })),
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
    expect(beatImages([first], options).map(item => item.artifactId)).toEqual([12, 8])
    const selected = toggleImage([8], 12)
    expect(selected).toEqual([8, 12])
    expect(toggleImage(selected, 8)).toEqual([12])
  })

  it('智能分组按连拍建议和时长上限分组，短段也可单独生成', () => {
    const [a, b, c] = boardEntries(board)
    const entries = [{ ...a, beat: { ...a.beat, durationSeconds: 3 } },
      { ...b, beat: { ...b.beat, durationSeconds: 4 } }, c]
    const merged = directionGroups(entries, 'smart', [], {}, 7)
    expect(merged.map(item => item.beatIds)).toEqual([['a', 'b'], ['c']])
    expect(merged.map(item => item.durationSeconds)).toEqual([7, 12])
    expect(directorConflict(merged, 7)).toContain('12 秒')
    expect(directionGroups(entries, 'single', [], {})).toHaveLength(3)
    const split = [a, { ...b, beat: { ...b.beat, joinPrevious: false } }, { ...c, sceneIndex: 1 }]
    expect(directionGroups(split, 'smart', [], {}).map(group => group.beatIds)).toEqual([['a'], ['b', 'c']])
    expect(directionGroups(split, 'manual', [], {}).map(group => group.beatIds)).toEqual([['a', 'b', 'c']])
    expect(directionGroups(split, 'manual', [], {}, undefined, undefined, new Set(['c'])).map(group => group.beatIds))
      .toEqual([['a', 'b'], ['c']])
  })

  it('同场不增加脚本数量的前提下均衡时长，避免最后只剩三秒', () => {
    const entries = boardEntries(board).map((entry, i) => ({
      ...entry, beat: { ...entry.beat, durationSeconds: [8, 5, 3][i] },
    }))
    const merged = directionGroups(entries, 'smart', [], {}, 15)
    expect(merged.map(group => group.beatIds)).toEqual([['a'], ['b', 'c']])
    expect(merged.map(group => group.durationSeconds)).toEqual([8, 8])
    expect(directionGroups(entries, 'smart', [], {}, 16)).toHaveLength(1)
  })

  it('合并时按顺序共用去重的图片，拆开时每条独立选图和校验', () => {
    const options = [2, 3].map(artifactId => ({ assetId: 1, artifactId, name: '人像', url: 'face.png' }))
    const entries = boardEntries(board)
    const refs = { a: [3], b: [3, 2] }
    const merged = directionGroups(entries, 'smart', options, refs)
    expect(merged[0].artifactIds).toEqual([3, 2])
    expect(directorConflict(merged, undefined, 1)).toContain('参考图上限')
    const single = directionGroups(entries, 'single', options, refs)
    expect(single[0].artifactIds).toEqual([3])
    expect(directorConflict(single, undefined, 2)).toBe('')
    expect(directorConflict(single, undefined, 0)).toContain('问路')
  })

  it('智能分组会按已选参考图上限拆开，手动合并则保留选择并提示', () => {
    const images = [2, 3].map(artifactId => ({ assetId: 1, artifactId, name: '人像', url: 'face.png' }))
    const entries = boardEntries(board)
    const refs = { a: [2], b: [3], c: [3] }
    const groups = directionGroups(entries, 'smart', images, refs, undefined, 1)
    expect(groups.map(group => group.artifactIds)).toEqual([[2], [3]])
    expect(directorConflict(directionGroups(entries, 'manual', images, refs), undefined, 1)).toContain('参考图上限')
  })

  it('同一条脚本的每个分镜均可查看，继续导演跳过已覆盖的所有段', () => {
    const script = { ...board.scripts[0], beatIds: ['a', 'b'] }
    const entries = boardEntries({ ...board, scripts: [script] })
    expect(entries[1].script).toBe(entries[0].script)
    expect(directingEntries(entries).map(entry => entry.beat.id)).toEqual(['c'])
  })

  it('恢复时可识别任一阶段的活动状态，失败后允许新提交', () => {
    const stage = { startedAt: null, finishedAt: null, error: null, model: null }
    expect(boardRunning({ ...board, planning: { ...stage, status: 'PENDING' } })).toBe(true)
    expect(boardRunning({ ...board, directing: { ...stage, status: 'RUNNING' } })).toBe(true)
    expect(boardRunning({ ...board, directing: { ...stage, status: 'FAILED' } })).toBe(false)
  })
})
