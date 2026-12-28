import type { ChapterProduction, ScreenplayStage } from '@/api/screenplayApi'

export const stageLabels = {
  PENDING: '等待中',
  RUNNING: '进行中',
  COMPLETED: '已完成',
  FAILED: '失败',
  STALE: '待更新',
  SKIPPED: '已跳过',
  BLOCKED: '等待前章',
}

/** 前一阶段停止时，编剧的 PENDING 不代表工作流仍在执行。 */
export function screenplayStatus(state: ChapterProduction): ScreenplayStage['status'] {
  const stages = [state.analysis.status, state.writing.status]
  return stages.find(status => status === 'RUNNING' || status === 'FAILED' || status === 'STALE')
    ?? (state.ready ? 'COMPLETED' : stages.find(status => status === 'BLOCKED' || status === 'PENDING'))
    ?? state.writing.status
}

export function screenplayPolling(state?: ChapterProduction) {
  if (!state) return false
  const status = screenplayStatus(state)
  if (status === 'BLOCKED') return 8000
  return status === 'RUNNING' || status === 'PENDING' ? 2500 : false
}

export function stageDuration(stage: Pick<ScreenplayStage, 'startedAt' | 'finishedAt' | 'status'>, now: number) {
  const end = stage.finishedAt ? Date.parse(stage.finishedAt) : stage.status === 'RUNNING' ? now : NaN
  if (!stage.startedAt || !Number.isFinite(end)) return ''
  const elapsed = Math.max(0, Math.floor((end - Date.parse(stage.startedAt)) / 1000))
  if (!Number.isFinite(elapsed)) return ''
  return [Math.floor(elapsed / 60), elapsed % 60].map(n => String(n).padStart(2, '0')).join(':')
}
