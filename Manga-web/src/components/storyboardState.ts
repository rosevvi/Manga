import type { BoardBeat, BoardImage, BoardView, StoryboardPlan } from '@/api/storyboardApi'

export function boardRunning(board: BoardView) {
  return [board.planning, board.directing].some(stage => stage?.status === 'PENDING' || stage?.status === 'RUNNING')
}

export function boardEntries(board: BoardView) {
  const scripts = new Map(board.scripts.map(item => [item.beatId, item]))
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

export function beatImages(beat: BoardBeat, images: BoardImage[]) {
  return images.filter(image => beat.assets.some(asset =>
    asset.assetId === image.assetId && (image.variantId == null || image.variantId === asset.variantId),
  ))
}

/** 编号由用户本次点选顺序确定，各段独立从 @图片1 开始。 */
export function toggleImage(ids: number[], id: number) {
  return ids.includes(id) ? ids.filter(item => item !== id) : [...ids, id]
}

export function directorConflict(beats: BoardBeat[], references: Record<string, number[]>, maxSeconds?: number, limit?: number) {
  for (const beat of beats) {
    if (maxSeconds != null && beat.durationSeconds > maxSeconds)
      return `《${beat.title}》需要 ${beat.durationSeconds} 秒。请调整时长上限或先编辑该段分镜。`
    if (limit != null && (references[beat.id]?.length ?? 0) > limit)
      return `《${beat.title}》已超出参考图上限，请减少选图或调整上限。`
  }
  return ''
}
