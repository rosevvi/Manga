import type { BoardBeat, BoardImage, BoardView, StoryboardPlan } from '@/api/storyboardApi'

export function boardRunning(board: BoardView) {
  return [board.planning, board.directing].some(stage => stage?.status === 'PENDING' || stage?.status === 'RUNNING')
}

export function boardEntries(board: BoardView) {
  const scripts = new Map(board.scripts.flatMap(script => script.beatIds.map(id => [id, script] as const)))
  return board.plan?.scenes.flatMap((scene, sceneIndex) =>
    scene.beats.map((beat, index) => ({ scene, sceneIndex, beat, index, script: scripts.get(beat.id) })),
  ) ?? []
}

export type BoardEntry = ReturnType<typeof boardEntries>[number]

/** 补齐前段后，后面的试做段需按新的结束状态重排。 */
export function directingEntries(entries: BoardEntry[], beatId?: string) {
  if (beatId) return entries.filter(item => item.beat.id === beatId)
  const index = entries.findIndex(item => !item.script)
  return index < 0 ? [] : entries.slice(index)
}

export function editBeat(plan: StoryboardPlan, beat: BoardBeat): StoryboardPlan {
  return {
    ...plan,
    scenes: plan.scenes.map(scene => ({
      ...scene, beats: scene.beats.map(item => item.id === beat.id ? beat : item),
    })),
  }
}

export function beatImages(beats: BoardBeat[], images: BoardImage[]) {
  const assets = beats.flatMap(beat => beat.assets)
  return images.filter(image => assets.some(asset =>
    asset.assetId === image.assetId && (image.variantId == null || image.variantId === asset.variantId),
  ))
}

/** 编号由用户本次点选顺序确定，各条脚本独立从 @图片1 开始。 */
export function toggleImage(ids: number[], id: number) {
  return ids.includes(id) ? ids.filter(item => item !== id) : [...ids, id]
}

export type Grouping = 'smart' | 'manual' | 'single'

/** 保留分镜师建议的断点。连拍段超出平台限制时，优先少拆，再均衡时长。 */
function recommendedCuts(entries: BoardEntry[], selected: number[][], maxSeconds?: number, limit?: number) {
  const cuts = [{ start: 0, count: 0, cost: 0 }]
  for (const [i, entry] of entries.entries()) {
    let seconds = entry.beat.durationSeconds
    const images = new Set(selected[i])
    let best = { start: i, count: cuts[i].count + 1, cost: cuts[i].cost + seconds ** 2 }
    for (let j = i - 1; j >= 0 && entries[j + 1].beat.joinPrevious; j--) {
      seconds += entries[j].beat.durationSeconds
      selected[j].forEach(id => images.add(id))
      if ((maxSeconds != null && seconds > maxSeconds) || (limit != null && images.size > limit)) break
      const count = cuts[j].count + 1
      const cost = cuts[j].cost + seconds ** 2
      if (count < best.count || (count === best.count && cost < best.cost)) best = { start: j, count, cost }
    }
    cuts.push(best)
  }
  const starts = new Set<string>()
  for (let end = entries.length; end > 0; end = cuts[end].start) {
    starts.add(entries[cuts[end].start].beat.id)
  }
  return starts
}

export function directionGroups(entries: BoardEntry[], mode: Grouping, images: BoardImage[],
                                references: Record<string, number[]>, maxSeconds?: number, limit?: number,
                                manualCuts = new Set<string>()) {
  const cuts = mode === 'smart'
    ? recommendedCuts(entries, entries.map(({ beat }) => beatImages([beat], images)
      .filter(image => references[beat.id]?.includes(image.artifactId)).map(image => image.artifactId)), maxSeconds, limit)
    : manualCuts
  const groups: BoardEntry[][] = []
  for (const item of entries) {
    const last = groups.at(-1)
    if (!last || mode === 'single' || cuts.has(item.beat.id)) groups.push([item])
    else last.push(item)
  }
  return groups.map(group => {
    const beats = group.map(item => item.beat)
    const durationSeconds = beats.reduce((n, beat) => n + beat.durationSeconds, 0)
    const options = beatImages(beats, images)
    const beatIds = beats.map(beat => beat.id)
    const chosen = new Set(beatIds.flatMap(id => references[id] ?? []))
    const artifactIds = [...chosen].filter(id => options.some(item => item.artifactId === id))
    const first = group[0]
    const last = group[group.length - 1]
    const sceneLabel = first.sceneIndex === last.sceneIndex
      ? `第 ${first.sceneIndex + 1} 场 · ${first.scene.title}`
      : `跨场 · ${first.scene.title} → ${last.scene.title}`
    return { first, beats, beatIds, sceneLabel, durationSeconds, options, artifactIds }
  })
}

export function directorConflict(groups: ReturnType<typeof directionGroups>, maxSeconds?: number, limit?: number) {
  for (const { first, durationSeconds, artifactIds } of groups) {
    if (maxSeconds != null && durationSeconds > maxSeconds)
      return `《${first.beat.title}》所在组需要 ${durationSeconds} 秒。请缩小合并范围、调整上限或编辑分镜。`
    if (limit != null && artifactIds.length > limit)
      return `《${first.beat.title}》所在组已超出参考图上限，请减少选图或调整上限。`
  }
  return ''
}
