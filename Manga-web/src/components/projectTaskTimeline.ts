import { useInfiniteQuery } from '@tanstack/react-query'
import { getProjectTimeline, type ProjectTimeline, type ProjectTurn, type ProjectTurnStage } from '@/api/creativeConversationApi'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { isStoryAgent } from '@/constants/agentProfile'

export function projectTurns(pages: ProjectTimeline[] = []) {
  // 首页最新，页内从旧到新。以提交记录为单位合并，防止翻页和轮询交界处重复。
  const turns = new Map<number, ProjectTurn>()
  for (const page of pages) {
    for (const item of page.items) {
      if (!turns.has(item.id)) turns.set(item.id, item)
    }
  }
  return [...turns.values()].sort((left, right) => left.id - right.id)
}

export function hasRun(turn: ProjectTurn, runId?: string | null) {
  return !!runId && (turn.runId === runId || turn.stages.some(stage => stage.runId === runId))
}

export function isProcessing(status: string) {
  return !CREATIVE_TERMINAL_STATUSES.has(status) && !['SKIPPED', 'STALE', 'BLOCKED', 'UNKNOWN'].includes(status)
}

export interface TurnDetail {
  id: string
  name: string
  runIds: string[]
  stages: ProjectTurnStage[]
}

/** 同章解析、编剧和随后的资产任务共用一个入口，交接给新任务时保持展开。 */
export function turnDetails(turn: ProjectTurn, liveChat: boolean) {
  const groups = new Map<string, TurnDetail>()
  for (const stage of turn.stages) {
    const modelStage = isStoryAgent(stage.stageKey || '') || stage.stageKey === 'review'
    if (!modelStage && !stage.runId) continue
    const id = modelStage ? turn.id + ':chapter:' + stage.chapterId : stage.runId!
    const detail: TurnDetail = groups.get(id) ?? {
      id, name: stage.chapterTitle || stage.agent, runIds: [], stages: [],
    }
    if (modelStage) detail.stages.push(stage)
    if (stage.runId && !detail.runIds.includes(stage.runId)) detail.runIds.push(stage.runId)
    groups.set(id, detail)
  }
  const details = [...groups.values()]
  const primary = turn.runId
  if (primary && !liveChat && !details.some(detail => detail.runIds.includes(primary))) {
    details.unshift({ id: primary, name: '', runIds: [primary], stages: [] })
  }
  return details
}

export function useProjectTimeline(token: string, userId: number | string | undefined, projectId: number | null, open: boolean) {
  return useInfiniteQuery({
    queryKey: ['projects', 'assistant', userId, projectId],
    queryFn: ({ pageParam, signal }) => getProjectTimeline(token, projectId!, pageParam, signal),
    enabled: Boolean(token && open && projectId),
    initialPageParam: undefined as number | undefined,
    getNextPageParam: page => page.nextBeforeId,
    refetchOnMount: 'always',
    staleTime: 0,
    refetchInterval: query => {
      const pages = query.state.data?.pages
      const active = pages?.[0]?.activeRun || pages?.some(page => page.items.some(turn =>
        isProcessing(turn.status) || turn.stages.some(stage => isProcessing(stage.status)),
      ))
      return active ? 2500 : 10000
    },
  })
}
