import { useEffect, useState } from 'react'
import { Bot, ChevronRight, ListTodo, RefreshCw } from 'lucide-react'
import { listProjectCreativeRuns, retryCreativeRun } from '@/api/creativeRunApi'
import { CREATIVE_OPERATION } from '@/constants/creative'
import { isRetryableCreativeRun } from './assistantActivitySummary'
import { CHAPTER_EXTRACTION_STARTED, RUN_STATUS_LABEL, creativeTaskName } from './creativeTaskEvents'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'

const TASK_REFRESH_INTERVAL_MS = 4000

interface ProjectTaskConversationProps {
  accessToken: string
  projectId: number | string
  onSelect: (runId: string) => void
  onRetried?: (run: any) => void
}

/** 项目任务会话按项目读取后台任务（严格保持 .project-task-icon 与 12px 标题中线对齐）。 */
export default function ProjectTaskConversation({
  accessToken,
  projectId,
  onSelect,
  onRetried,
}: ProjectTaskConversationProps) {
  const [recent, setRecent] = useState<any>(null)
  const [earlier, setEarlier] = useState<any>(null)
  const [loadingMore, setLoadingMore] = useState(false)
  const [retryingRunId, setRetryingRunId] = useState<string | null>(null)
  const [error, setError] = useState('')

  useEffect(() => {
    let active = true
    let timer: number | undefined
    async function refresh() {
      try {
        const page = await listProjectCreativeRuns(accessToken, projectId)
        if (active) { setRecent(page); setError('') }
      } catch (failure) {
        if (active) setError(failure instanceof Error ? failure.message : String(failure))
      } finally {
        if (active) timer = window.setTimeout(refresh, TASK_REFRESH_INTERVAL_MS)
      }
    }
    void refresh()
    return () => { active = false; window.clearTimeout(timer) }
  }, [accessToken, projectId])

  const cursor = earlier ? earlier.nextBeforeId : recent?.nextBeforeId
  async function loadMore() {
    if (loadingMore || !cursor) return
    setLoadingMore(true)
    try {
      const page = await listProjectCreativeRuns(accessToken, projectId, cursor)
      setEarlier((previous: any) => ({
        items: [...(previous?.items ?? []), ...page.items],
        nextBeforeId: page.nextBeforeId,
      }))
      setError('')
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setLoadingMore(false)
    }
  }

  const tasks = new Map<string, any>((earlier?.items ?? []).map((task: any) => [task.runId, task]))
  recent?.items?.forEach((task: any) => tasks.set(task.runId, task))
  if (recent?.activeRun) tasks.set(recent.activeRun.runId, recent.activeRun)
  const items = [...tasks.values()].sort((left, right) => right.id - left.id)

  async function retryTask(task: any) {
    if (retryingRunId) return
    setRetryingRunId(task.runId)
    setError('')
    try {
      const next = await retryCreativeRun(accessToken, task.runId)
      if (task.operationType === CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS) {
        window.dispatchEvent(new CustomEvent(CHAPTER_EXTRACTION_STARTED, {
          detail: { projectId: task.projectId ?? projectId, chapterId: task.targetId },
        }))
      }
      if (onRetried) onRetried(next)
      else onSelect(next.runId)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setRetryingRunId(null)
    }
  }

  return (
    <section aria-label="项目任务" className="space-y-3 p-1">
      <h2 className="flex items-center gap-2 text-sm font-semibold text-zinc-100">
        <ListTodo size={15} aria-hidden="true" className="text-zinc-400" />
        <span>项目任务</span>
      </h2>

      {error && (
        <p role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
          {error}
        </p>
      )}

      {items.length ? (
        <ul className="space-y-2">
          {items.map((task) => {
            const retryable = isRetryableCreativeRun(task)
            const retrying = retryingRunId === task.runId
            return (
              <li
                key={task.runId}
                className="flex items-center gap-2 rounded-xl border border-white/[0.08] bg-[#141418] px-3.5 py-2.5 transition-all duration-150 hover:border-white/[0.2] hover:bg-[#19191f]"
              >
                <button
                  type="button"
                  onClick={() => onSelect(task.runId)}
                  className="flex min-w-0 flex-1 cursor-pointer flex-col gap-1.5 text-left"
                >
                  <div className="flex w-full items-center gap-2.5">
                    <span
                      aria-hidden="true"
                      className="project-task-icon inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-white/[0.1] bg-[#1e1e24] text-zinc-100"
                    >
                      <Bot size={14} />
                    </span>
                    <strong className="min-w-0 flex-1 truncate text-[12px] font-medium leading-none text-zinc-100">
                      {creativeTaskName(task)}
                    </strong>
                    <Badge
                      variant={task.status === 'COMPLETED' ? 'success' : task.status === 'FAILED' ? 'destructive' : 'secondary'}
                      className="shrink-0 text-[10px]"
                    >
                      {(RUN_STATUS_LABEL as Record<string, string>)[task.status] ?? task.status}
                    </Badge>
                    <ChevronRight size={13} aria-hidden="true" className="shrink-0 text-zinc-500" />
                  </div>
                  {(task.createdAt || (task.childRunCount ?? 0) > 0) && (
                    <div className="flex flex-wrap items-center gap-2 pl-9 text-[11px] text-zinc-500">
                      {task.createdAt && (
                        <time dateTime={task.createdAt}>
                          {new Date(task.createdAt).toLocaleString()}
                        </time>
                      )}
                      {(task.childRunCount ?? 0) > 0 && (
                        <span
                          className={
                            (task.activeChildRunCount ?? 0) > 0
                              ? 'rounded-md border border-amber-400/25 bg-amber-500/10 px-1.5 py-0.5 text-[10px] text-amber-200'
                              : 'rounded-md border border-white/[0.08] bg-white/[0.04] px-1.5 py-0.5 text-[10px] text-zinc-400'
                          }
                        >
                          {(task.activeChildRunCount ?? 0) > 0
                            ? `子任务深化中 ${task.childRunCount - task.activeChildRunCount}/${task.childRunCount}`
                            : `含 ${task.childRunCount} 项深化子任务`}
                        </span>
                      )}
                    </div>
                  )}
                </button>
                {retryable && (
                  <Button
                    variant="secondary"
                    size="sm"
                    disabled={Boolean(retryingRunId)}
                    onClick={() => { void retryTask(task) }}
                    className="h-7 shrink-0 px-2.5 text-[11px]"
                  >
                    <RefreshCw size={11} className={retrying ? 'animate-spin' : undefined} />
                    <span>{retrying ? '重试中' : '重试'}</span>
                  </Button>
                )}
              </li>
            )
          })}
        </ul>
      ) : !error ? (
        <p className="py-8 text-center text-xs text-zinc-500">
          {recent ? '本项目暂无任务' : '正在读取任务…'}
        </p>
      ) : null}

      {cursor && (
        <Button variant="secondary" size="sm" disabled={loadingMore} onClick={() => { void loadMore() }} className="w-full">
          加载更早任务
        </Button>
      )}
    </section>
  )
}
