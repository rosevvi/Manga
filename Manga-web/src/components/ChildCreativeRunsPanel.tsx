import { useEffect, useRef, useState } from 'react'
import {
  AlertCircle,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  CircleX,
  LoaderCircle,
  Sparkles,
} from 'lucide-react'
import { listChildCreativeRuns } from '@/api/creativeRunApi'
import { getPromptDraft } from '@/api/promptDraftApi'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { CREATIVE_OPERATION } from '@/constants/creative'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { RUN_STATUS_LABEL, creativeTaskName } from './creativeTaskEvents'
import { ConversationLoading } from './ConversationTimeline'
import StructuredTaskResultCard from './StructuredTaskResultCard'
import { formatRunDuration } from './structuredTaskResult'
import { cn } from '@/lib/utils'

const CHILD_RUN_POLL_INTERVAL_MS = 3000

interface ChildCreativeRunsPanelProps {
  accessToken: string
  runId: string
  projectId?: number | string | null
  parentTerminal: boolean
}

/** Codex / Antigravity 风格的父任务下挂子任务折叠组（如章节提取触发的美术概念深化子任务）。 */
export default function ChildCreativeRunsPanel({
  accessToken,
  runId,
  projectId,
  parentTerminal,
}: ChildCreativeRunsPanelProps) {
  const [children, setChildren] = useState<any[]>([])
  const [groupOpen, setGroupOpen] = useState(true)
  const [expandedIds, setExpandedIds] = useState<Record<string, boolean>>({})
  const prevCompletedRef = useRef<{ runId: string; count: number } | null>(null)

  useEffect(() => {
    setChildren([])
    setExpandedIds({})
    prevCompletedRef.current = null
  }, [runId])

  useEffect(() => {
    if (!accessToken || !runId) return undefined
    let active = true
    let timer: number | undefined
    const controller = new AbortController()

    const fetchChildren = async () => {
      try {
        const list = await listChildCreativeRuns(accessToken, runId, controller.signal)
        if (!active || controller.signal.aborted) return
        const rows = Array.isArray(list) ? list : []
        setChildren(rows)
        const nextCompleted = rows.filter((item: any) => item.status === 'COMPLETED').length
        const prev = prevCompletedRef.current
        if (!prev || prev.runId !== runId) {
          prevCompletedRef.current = { runId, count: nextCompleted }
        } else if (nextCompleted > prev.count) {
          prevCompletedRef.current = { runId, count: nextCompleted }
          if (projectId != null) {
            notifyCreativeProjectChanged(projectId)
          }
        }
        const hasActiveChild = rows.some((item: any) => !CREATIVE_TERMINAL_STATUSES.has(item.status))
        if (!parentTerminal || hasActiveChild) {
          timer = window.setTimeout(() => { void fetchChildren() }, CHILD_RUN_POLL_INTERVAL_MS)
        }
      } catch {
        if (!active || controller.signal.aborted) return
        if (!parentTerminal) {
          timer = window.setTimeout(() => { void fetchChildren() }, CHILD_RUN_POLL_INTERVAL_MS)
        }
      }
    }

    void fetchChildren()
    return () => {
      active = false
      controller.abort()
      window.clearTimeout(timer)
    }
  }, [accessToken, runId, projectId, parentTerminal])

  if (children.length === 0) return null

  const totalCount = children.length
  const completedCount = children.filter((item) => item.status === 'COMPLETED').length
  const failedCount = children.filter((item) => item.status === 'FAILED' || item.status === 'CANCELLED').length
  const activeCount = totalCount - completedCount - failedCount
  const allAssetConcept = children.every((item) => item.operationType === CREATIVE_OPERATION.ENHANCE_ASSET_CONCEPT)
  const hasWorldBible = children.some((item) => item.operationType === CREATIVE_OPERATION.GENERATE_WORLD_BIBLE)
  const groupTitle = allAssetConcept
    ? '美术概念深化子任务'
    : hasWorldBible
      ? '美术概念深化与圣经子任务'
      : '下挂子任务'

  const summaryParts = [`${completedCount}/${totalCount} 已完成`]
  if (activeCount > 0) summaryParts.push(`${activeCount} 进行中`)
  if (failedCount > 0) summaryParts.push(`${failedCount} 未完成`)

  const toggleChild = (childRunId: string) => {
    setExpandedIds((prev) => ({ ...prev, [childRunId]: !prev[childRunId] }))
  }

  return (
    <section
      aria-label={groupTitle}
      className="overflow-hidden rounded-2xl border border-white/[0.08] bg-[#121216]"
    >
      <button
        type="button"
        aria-expanded={groupOpen}
        onClick={() => setGroupOpen((prev) => !prev)}
        className="flex w-full cursor-pointer items-center justify-between gap-2 bg-white/[0.02] px-3.5 py-2.5 text-left transition-colors hover:bg-white/[0.04]"
      >
        <div className="flex min-w-0 items-center gap-2">
          {activeCount > 0 ? (
            <LoaderCircle size={14} className="shrink-0 animate-spin text-amber-300" aria-hidden="true" />
          ) : failedCount > 0 ? (
            <AlertCircle size={14} className="shrink-0 text-amber-300" aria-hidden="true" />
          ) : (
            <CheckCircle2 size={14} className="shrink-0 text-emerald-400" aria-hidden="true" />
          )}
          <span className="truncate text-xs font-semibold text-zinc-100">{groupTitle}</span>
          <span className="shrink-0 rounded-md border border-white/[0.08] bg-white/[0.04] px-2 py-0.5 text-[10.5px] tabular-nums text-zinc-400">
            {summaryParts.join(' · ')}
          </span>
        </div>
        {groupOpen ? (
          <ChevronDown size={14} className="shrink-0 text-zinc-500" aria-hidden="true" />
        ) : (
          <ChevronRight size={14} className="shrink-0 text-zinc-500" aria-hidden="true" />
        )}
      </button>

      {groupOpen && (
        <ul className="divide-y divide-white/[0.06] border-t border-white/[0.07]">
          {children.map((child) => {
            const expanded = Boolean(expandedIds[child.runId])
            const isCompleted = child.status === 'COMPLETED'
            const isFailed = child.status === 'FAILED' || child.status === 'CANCELLED'
            const isActive = !CREATIVE_TERMINAL_STATUSES.has(child.status)
            const isFieldDraft = child.operationType === CREATIVE_OPERATION.ENHANCE_ASSET_CONCEPT
              || child.operationType === CREATIVE_OPERATION.GENERATE_WORLD_BIBLE
              || child.operationType === CREATIVE_OPERATION.GENERATE_PROMPT_DRAFT
              || child.operationType === CREATIVE_OPERATION.GENERATE_SHOT_STAGING
            const canExpand = (isCompleted && isFieldDraft) || Boolean(isFailed && child.errorMessage)
            const duration = formatRunDuration(child.startedAt, child.finishedAt)
            const title = child.targetLabel?.trim() || creativeTaskName(child)

            return (
              <li key={child.runId} className="bg-transparent">
                <button
                  type="button"
                  disabled={!canExpand}
                  aria-expanded={canExpand ? expanded : undefined}
                  onClick={() => { if (canExpand) toggleChild(child.runId) }}
                  className={cn(
                    'flex w-full items-center gap-2.5 px-3.5 py-2 text-left text-xs transition-colors',
                    canExpand ? 'cursor-pointer hover:bg-white/[0.03]' : 'cursor-default',
                  )}
                >
                  {isActive ? (
                    <LoaderCircle size={13} className="shrink-0 animate-spin text-amber-300" aria-hidden="true" />
                  ) : isCompleted ? (
                    <CheckCircle2 size={13} className="shrink-0 text-emerald-400" aria-hidden="true" />
                  ) : (
                    <CircleX size={13} className="shrink-0 text-red-400" aria-hidden="true" />
                  )}

                  <span className="min-w-0 flex-1 truncate font-medium text-zinc-100">
                    {title}
                  </span>

                  {allAssetConcept && (
                    <span className="hidden items-center gap-1 text-[10.5px] text-zinc-500 sm:inline-flex">
                      <Sparkles size={10} aria-hidden="true" />
                      <span>美术概念设计师</span>
                    </span>
                  )}

                  {duration && (
                    <span className="shrink-0 text-[10.5px] tabular-nums text-zinc-500">{duration}</span>
                  )}

                  <span
                    className={cn(
                      'shrink-0 rounded-md px-1.5 py-0.5 text-[10px] font-medium',
                      isCompleted
                        ? 'bg-emerald-500/10 text-emerald-300'
                        : isFailed
                          ? 'bg-red-500/12 text-red-300'
                          : 'bg-amber-500/12 text-amber-200',
                    )}
                  >
                    {(RUN_STATUS_LABEL as Record<string, string>)[child.status] ?? child.status}
                  </span>

                  {canExpand && (
                    expanded ? (
                      <ChevronDown size={13} className="shrink-0 text-zinc-500" aria-hidden="true" />
                    ) : (
                      <ChevronRight size={13} className="shrink-0 text-zinc-500" aria-hidden="true" />
                    )
                  )}
                </button>

                {expanded && canExpand && (
                  <div className="border-t border-white/[0.05] bg-[#0d0d10]/70 px-3.5 py-3">
                    {isCompleted && isFieldDraft ? (
                      <InlineChildDraftResult
                        accessToken={accessToken}
                        projectId={child.projectId ?? projectId}
                        runId={child.runId}
                        operationType={child.operationType}
                      />
                    ) : child.errorMessage ? (
                      <p role="alert" className="text-xs leading-relaxed text-red-300">
                        {child.errorMessage}
                      </p>
                    ) : null}
                  </div>
                )}
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )
}

function InlineChildDraftResult({
  accessToken,
  projectId,
  runId,
  operationType,
}: {
  accessToken: string
  projectId?: number | string | null
  runId: string
  operationType?: string | null
}) {
  const [result, setResult] = useState<any>(null)
  const [error, setError] = useState('')

  useEffect(() => {
    if (!projectId) return undefined
    const controller = new AbortController()
    getPromptDraft(accessToken, projectId, runId, controller.signal)
      .then((value) => { if (!controller.signal.aborted) setResult(value) })
      .catch((failure: Error) => { if (!controller.signal.aborted) setError(failure.message) })
    return () => controller.abort()
  }, [accessToken, projectId, runId])

  if (error) return <p role="alert" className="text-xs text-red-300">{error}</p>
  if (!result) return <ConversationLoading>正在加载深化结果…</ConversationLoading>
  return (
    <StructuredTaskResultCard
      operationType={operationType}
      value={result.value}
      valueZh={result.valueZh}
      compact
    />
  )
}
