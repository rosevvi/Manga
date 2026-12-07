import { CREATIVE_OPERATION } from '@/constants/creative'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'

export interface CreativeManualRunSummary {
  id?: number | null
  runId?: string | null
  operationType?: string | null
  targetId?: number | string | null
  status?: string | null
}

export interface CreativeManualRunPageSnapshot {
  items?: CreativeManualRunSummary[] | null
  activeRun?: CreativeManualRunSummary | null
}

export interface ChapterStoryboardRun {
  runId: string
  chapterId: string
  status: string
  id?: number | null
}

export interface StoryboardRunDisplayMeta {
  label: string
  headerLabel: string
  emptyTitle: (chapterTitle?: string | null) => string
  emptyDescription: string
  emptyActionLabel: string
  spinning: boolean
  tone: 'active' | 'waiting'
}

function collectRunSummaries(page?: CreativeManualRunPageSnapshot | null): CreativeManualRunSummary[] {
  const collected: CreativeManualRunSummary[] = []
  if (Array.isArray(page?.items)) {
    collected.push(...page.items)
  }
  if (page?.activeRun) {
    collected.push(page.activeRun)
  }
  return collected
}

/** 从项目手动任务快照中提取每个章节当前未结束的分镜生成任务（同章节保留最新一条）。 */
export function extractActiveChapterStoryboardRuns(
  page?: CreativeManualRunPageSnapshot | null,
): Record<string, ChapterStoryboardRun> {
  const byChapter: Record<string, ChapterStoryboardRun> = {}
  for (const item of collectRunSummaries(page)) {
    if (
      item?.operationType !== CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD
      || item.targetId == null
      || !item.runId
      || !item.status
      || CREATIVE_TERMINAL_STATUSES.has(item.status)
    ) {
      continue
    }
    const chapterId = String(item.targetId)
    const existing = byChapter[chapterId]
    const nextId = typeof item.id === 'number' ? item.id : null
    const existingId = typeof existing?.id === 'number' ? existing.id : null
    if (!existing || (nextId !== null && (existingId === null || nextId > existingId))) {
      byChapter[chapterId] = {
        runId: item.runId,
        chapterId,
        status: item.status,
        id: nextId,
      }
    }
  }
  return byChapter
}

/** 当服务端快照已包含某个乐观登记的任务（无论仍在运行还是已终态）或该章节已有服务端活跃任务时，移出本地乐观态。 */
export function pruneObservedOptimisticRuns(
  optimistic: Record<string, ChapterStoryboardRun>,
  page?: CreativeManualRunPageSnapshot | null,
): Record<string, ChapterStoryboardRun> {
  const entries = Object.entries(optimistic)
  if (entries.length === 0) return optimistic

  const observedIds = new Set<string>()
  for (const item of collectRunSummaries(page)) {
    if (item?.runId) observedIds.add(item.runId)
  }
  const serverActive = extractActiveChapterStoryboardRuns(page)

  let changed = false
  const next: Record<string, ChapterStoryboardRun> = {}
  for (const [chapterId, run] of entries) {
    if (observedIds.has(run.runId) || Boolean(serverActive[chapterId])) {
      changed = true
      continue
    }
    next[chapterId] = run
  }
  return changed ? next : optimistic
}

/** 合并服务端活跃章节分镜任务与尚未被轮询确认的乐观任务（服务端状态优先）。 */
export function mergeChapterStoryboardRuns(
  serverRuns: Record<string, ChapterStoryboardRun>,
  optimisticRuns: Record<string, ChapterStoryboardRun>,
): Record<string, ChapterStoryboardRun> {
  const optimisticEntries = Object.entries(optimisticRuns)
  if (optimisticEntries.length === 0) return serverRuns
  const merged: Record<string, ChapterStoryboardRun> = { ...serverRuns }
  for (const [chapterId, run] of optimisticEntries) {
    if (!merged[chapterId]) {
      merged[chapterId] = run
    }
  }
  return merged
}

/** 识别刚从活跃态收敛为 COMPLETED 的分镜生成任务，用于触发分镜列表自动刷新。 */
export function findCompletedStoryboardRunIds(
  previousActive: Record<string, ChapterStoryboardRun>,
  nextActive: Record<string, ChapterStoryboardRun>,
  page?: CreativeManualRunPageSnapshot | null,
): string[] {
  const previousList = Object.values(previousActive)
  if (previousList.length === 0) return []

  const nextRunIds = new Set(Object.values(nextActive).map((item) => item.runId))
  const statusByRunId = new Map<string, string>()
  for (const item of collectRunSummaries(page)) {
    if (item?.runId && item.status) {
      statusByRunId.set(item.runId, item.status)
    }
  }

  const completed: string[] = []
  for (const prev of previousList) {
    if (nextRunIds.has(prev.runId)) continue
    if (statusByRunId.get(prev.runId) === 'COMPLETED') {
      completed.push(prev.runId)
    }
  }
  return completed
}

/** 将章节分镜任务状态映射为目录行、顶部按钮与空画布的展示文案与动画策略。 */
export function storyboardRunDisplay(status?: string | null): StoryboardRunDisplayMeta {
  const chapterName = (chapterTitle?: string | null) => (chapterTitle ? `《${chapterTitle}》` : '当前章节')
  switch (status) {
    case 'QUEUED':
      return {
        label: '排队解析镜头…',
        headerLabel: '排队解析中…',
        emptyTitle: (title) => `正在排队解析${chapterName(title)}镜头…`,
        emptyDescription: '分镜解析任务已排队，马上开始拆解剧本内容并规划镜头。',
        emptyActionLabel: '查看解析进度',
        spinning: true,
        tone: 'active',
      }
    case 'CANCEL_REQUESTED':
      return {
        label: '正在停止解析…',
        headerLabel: '正在停止…',
        emptyTitle: (title) => `正在停止${chapterName(title)}分镜解析…`,
        emptyDescription: '已请求停止当前解析任务，请稍候片刻。',
        emptyActionLabel: '查看任务详情',
        spinning: true,
        tone: 'active',
      }
    case 'WAITING':
      return {
        label: '分镜提案待确认',
        headerLabel: '确认分镜提案',
        emptyTitle: (title) => `${chapterName(title)}分镜提案待确认`,
        emptyDescription: 'AI 已生成分镜提案，确认批准后会自动写入当前章节。',
        emptyActionLabel: '查看并确认提案',
        spinning: false,
        tone: 'waiting',
      }
    case 'ACTIVE':
    default:
      return {
        label: '正在解析镜头…',
        headerLabel: '正在解析分镜…',
        emptyTitle: (title) => `正在解析${chapterName(title)}镜头…`,
        emptyDescription: 'AI 正在拆解剧本内容并规划镜头，完成后会自动保存到当前章节。',
        emptyActionLabel: '查看解析进度',
        spinning: true,
        tone: 'active',
      }
  }
}
