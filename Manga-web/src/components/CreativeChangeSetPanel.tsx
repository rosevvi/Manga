import { videoSummary } from './videoOutput'
import { useCallback, useEffect, useRef, useState } from 'react'
import { CheckCircle2, ChevronDown, ChevronUp, CircleAlert, ListChecks, RefreshCw } from 'lucide-react'
import { decideCreativeChangeSet, getCreativeChangeSet, listCreativeChangeSets } from '@/api/creativeChangeSetApi'
import {
  APPROVAL_DECISION,
  APPROVAL_POLL_MS,
  APPROVAL_STATUS,
  CHANGE_SET_KIND,
  CHANGE_SET_STATUS,
} from '@/constants/changeSet'
import { CREATIVE_OPERATION } from '@/constants/creative'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { cn } from '@/lib/utils'
import { summarizeChangeSet } from './assistantActivitySummary'
import { scriptDifferences } from './changeSetPreview'
import { formatMediaLabel } from './videoMediaReferences'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { CHAPTER_EXTRACTION_STARTED, creativeTaskName } from './creativeTaskEvents'
import ProjectTaskApprovalStatus from './ProjectTaskApprovalStatus'
import ProjectEditPreview from './ProjectEditPreview'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/textarea'

interface CreativeChangeSetPanelProps {
  accessToken: string
  conversationId?: string
  runId?: string
  onDecided?: () => void | Promise<void>
  onRegenerate?: (proposal: any) => void
  onOpenTask?: (runId: string) => void
  wakeSequence?: number
  historyOnly?: boolean
  terminal?: boolean
  /** 直接媒体生成任务失败时，避免把关联生成操作误标为绿色成功。 */
  mediaFailed?: boolean
}

/**
 * 紧凑操作摘要面板（仿 Codex / Antigravity 活动卡片）：
 * - 已执行或自动完成的变更默认折叠为单行摘要，点击单行可按需展开详情；
 * - 仅在对话显式需要确认（PENDING）时展示极简确认条，隐藏所有内部调试与审批冗余文案。
 */
export default function CreativeChangeSetPanel({
  accessToken,
  conversationId,
  runId,
  onDecided,
  onRegenerate,
  onOpenTask,
  wakeSequence = 0,
  historyOnly = false,
  terminal = false,
  mediaFailed = false,
}: CreativeChangeSetPanelProps) {
  const [proposals, setProposals] = useState<any[]>([])
  const [error, setError] = useState('')
  const [hasMore, setHasMore] = useState(false)
  const [loadingMore, setLoadingMore] = useState(false)
  const scope = useRef(0)
  const version = useRef(0)
  const earlierLoaded = useRef(false)
  const knownStatuses = useRef<Map<string, string>>(new Map())
  const terminalRef = useRef(terminal)
  terminalRef.current = terminal
  const hasPendingRef = useRef(false)

  const refresh = useCallback(async () => {
    const expectedScope = scope.current
    const requestVersion = ++version.current
    const page: any[] = await listCreativeChangeSets(accessToken, { conversationId, runId, beforeId: undefined })
    if (expectedScope !== scope.current || requestVersion !== version.current) return
    setError('')
    for (const proposal of page) {
      const previous = knownStatuses.current.get(proposal.changeSetId)
      if (previous !== CHANGE_SET_STATUS.APPLIED && proposal.status === CHANGE_SET_STATUS.APPLIED) {
        if (proposal.kind === CHANGE_SET_KIND.PROJECT_TASK) {
          if (previous) notifyChapterExtractionStarted(proposal)
        } else if (previous) {
          notifyCreativeProjectChanged(proposal.projectId)
        }
      }
      knownStatuses.current.set(proposal.changeSetId, proposal.status)
    }
    setProposals((current) => {
      const oldest = page.at(-1)?.id
      const previous = oldest ? current.filter((proposal) => proposal.id < oldest) : []
      const merged = [...new Map([...previous, ...page].map((proposal) => [proposal.changeSetId, proposal])).values()]
        .sort((left, right) => right.id - left.id)
      hasPendingRef.current = merged.some((proposal) => proposal.status === CHANGE_SET_STATUS.PENDING)
      return merged
    })
    if (!earlierLoaded.current) setHasMore(page.length === 100)
  }, [accessToken, conversationId, runId])

  useEffect(() => {
    const currentScope = ++scope.current
    earlierLoaded.current = false
    knownStatuses.current = new Map()
    hasPendingRef.current = false
    setProposals([]); setHasMore(false); setError('')
    if (!accessToken || (!conversationId && !runId)) return undefined
    let timer: number | undefined
    const update = async () => {
      try { await refresh() }
      catch (failure) { if (scope.current === currentScope) setError(failure instanceof Error ? failure.message : String(failure)) }
      finally {
        if (
          !historyOnly
          && scope.current === currentScope
          && (!terminalRef.current || hasPendingRef.current)
        ) {
          timer = window.setTimeout(update, APPROVAL_POLL_MS)
        }
      }
    }
    void update()
    return () => { scope.current += 1; window.clearTimeout(timer) }
  }, [accessToken, conversationId, runId, refresh, historyOnly])

  useEffect(() => {
    if (historyOnly || !wakeSequence || !accessToken || !runId) return
    const expected = scope.current
    void refresh().catch((failure: Error) => { if (scope.current === expected) setError(failure.message) })
  }, [accessToken, runId, wakeSequence, refresh, historyOnly])

  const loadMore = async () => {
    const expected = scope.current
    setLoadingMore(true)
    try {
      const page: any[] = await listCreativeChangeSets(accessToken, {
        conversationId, runId, beforeId: proposals.at(-1)?.id,
      })
      if (scope.current !== expected) return
      earlierLoaded.current = true
      setProposals((current) => [...new Map([...current, ...page].map((proposal) => [proposal.changeSetId, proposal])).values()]
        .sort((left, right) => right.id - left.id))
      setHasMore(page.length === 100)
    } catch (failure) {
      if (scope.current === expected) setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      if (scope.current === expected) setLoadingMore(false)
    }
  }

  const decide = async (proposal: any, decision: string, comment: string) => {
    const expected = scope.current
    const result = await decideCreativeChangeSet(accessToken, proposal.changeSetId, decision, comment)
    if (result.status === APPROVAL_STATUS.APPROVED) {
      if (proposal.kind === CHANGE_SET_KIND.PROJECT_TASK) notifyChapterExtractionStarted(proposal)
      else notifyCreativeProjectChanged(proposal.projectId)
    }
    if (scope.current !== expected) return
    if (result.status === APPROVAL_STATUS.APPROVED) knownStatuses.current.set(proposal.changeSetId, CHANGE_SET_STATUS.APPLIED)
    if (result.status === APPROVAL_STATUS.APPROVED && result.taskRunId) {
      setProposals((current) => current.map((value) => (value.changeSetId === proposal.changeSetId
        ? { ...value, status: CHANGE_SET_STATUS.APPLIED, taskRunId: result.taskRunId }
        : value)))
    }
    const latest = await getCreativeChangeSet(accessToken, proposal.changeSetId)
    if (scope.current !== expected) return
    setProposals((current) => current.map((value) => (value.changeSetId === latest.changeSetId ? latest : value)))
    await refresh()
    if (scope.current === expected) await onDecided?.()
  }

  const visible = historyOnly
    ? proposals.filter((proposal) => proposal.kind === CHANGE_SET_KIND.PROJECT_TASK || proposal.status === CHANGE_SET_STATUS.APPLIED)
    : proposals
  if (!visible.length && !error && !hasMore) return null

  const pendingProposals = visible.filter((proposal) => proposal.status === CHANGE_SET_STATUS.PENDING)
  const settledProposals = visible.filter((proposal) => proposal.status !== CHANGE_SET_STATUS.PENDING)

  return (
    <div className="space-y-2.5 text-xs">
      {pendingProposals.map((proposal) => (
        <PendingConfirmationCard
          key={proposal.changeSetId}
          proposal={proposal}
          accessToken={accessToken}
          onDecide={decide}
          onOpenTask={onOpenTask}
        />
      ))}

      {settledProposals.length > 0 && (
        <SettledActivityCard
          proposals={settledProposals}
          accessToken={accessToken}
          mediaFailed={mediaFailed}
          onRegenerate={onRegenerate}
          onOpenTask={onOpenTask}
        />
      )}

      {hasMore && (
        <Button variant="secondary" size="sm" onClick={() => { void loadMore() }} disabled={loadingMore}>
          更早记录
        </Button>
      )}
      {error && <p role="alert" className="text-red-300">{error}</p>}
    </div>
  )
}

function notifyChapterExtractionStarted(proposal: any) {
  if (proposal.proposed?.operationType !== CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS) return
  window.dispatchEvent(new CustomEvent(CHAPTER_EXTRACTION_STARTED, {
    detail: { projectId: proposal.projectId, chapterId: proposal.proposed.resourceId },
  }))
}

/** 紧凑折叠活动卡片：默认展示单行动作列表，点击行可查看详情，底部支持整体收起/展开。 */
function SettledActivityCard({
  proposals,
  accessToken,
  mediaFailed = false,
  onRegenerate,
  onOpenTask,
}: {
  proposals: any[]
  accessToken: string
  mediaFailed?: boolean
  onRegenerate?: (proposal: any) => void
  onOpenTask?: (runId: string) => void
}) {
  const [listOpen, setListOpen] = useState(true)
  const [expandedId, setExpandedId] = useState<string | null>(null)

  return (
    <section
      aria-label="执行摘要"
      className="overflow-hidden rounded-xl border border-white/[0.08] bg-[#131317]"
    >
      <div className="flex items-center justify-between gap-2 px-3 py-2">
        <div className="flex items-center gap-2 text-zinc-200">
          <span className="inline-flex h-5 w-5 items-center justify-center rounded-md border border-white/[0.08] bg-white/[0.04] text-zinc-400">
            <ListChecks size={12} aria-hidden="true" />
          </span>
          <span className="text-xs font-medium">
            {proposals.length === 1 ? '已执行 1 项操作' : `已执行 ${proposals.length} 项操作`}
          </span>
        </div>
      </div>

      {listOpen && (
        <div className="divide-y divide-white/[0.05] border-t border-white/[0.06]">
          {proposals.map((proposal) => {
            const summary = summarizeChangeSet(proposal, { mediaFailed })
            const open = expandedId === proposal.changeSetId
            const retryable = [
              CHANGE_SET_STATUS.CONFLICTED,
              CHANGE_SET_STATUS.REJECTED,
              CHANGE_SET_STATUS.EXPIRED,
            ].includes(proposal.status)
            const canRetry = retryable
              && proposal.kind !== CHANGE_SET_KIND.PROJECT_TASK
              && proposal.kind !== CHANGE_SET_KIND.PROJECT_EDIT
              && Boolean(onRegenerate)

            return (
              <div key={proposal.changeSetId} className="min-w-0">
                <button
                  type="button"
                  aria-expanded={open}
                  onClick={() => setExpandedId(open ? null : proposal.changeSetId)}
                  className="flex w-full cursor-pointer items-center gap-2.5 px-3 py-2 text-left transition-colors hover:bg-white/[0.03]"
                >
                  <span
                    className={cn(
                      'inline-flex shrink-0 items-center justify-center rounded border px-1.5 py-0.5 text-[10px] font-medium leading-none',
                      summary.statusTone === 'failed'
                        ? 'border-amber-500/30 bg-amber-500/10 text-amber-300'
                        : 'border-white/[0.1] bg-white/[0.04] text-zinc-300',
                    )}
                  >
                    {summary.badge}
                  </span>
                  <span className="min-w-0 flex-1 truncate text-xs text-zinc-100">
                    {summary.title}
                  </span>
                  {summary.meta && (
                    <span className="hidden max-w-[42%] shrink-0 truncate font-mono text-[11px] text-zinc-500 sm:inline">
                      {summary.meta}
                    </span>
                  )}
                  {summary.statusTone === 'failed' ? (
                    <CircleAlert size={13} className="shrink-0 text-amber-300" aria-hidden="true" />
                  ) : (
                    <CheckCircle2 size={13} className="shrink-0 text-emerald-400/80" aria-hidden="true" />
                  )}
                </button>

                {open && (
                  <div className="space-y-2.5 border-t border-white/[0.05] bg-[#0f0f13] px-3 py-2.5">
                    <ProposalDetailBody
                      proposal={proposal}
                      accessToken={accessToken}
                      onOpenTask={onOpenTask}
                    />
                    {proposal.status === CHANGE_SET_STATUS.CONFLICTED && (
                      <p role="alert" className="text-[11px] text-amber-300">
                        项目内容已更新，该操作未写入。请基于最新内容重新执行。
                      </p>
                    )}
                    {canRetry && (
                      <Button variant="secondary" size="sm" onClick={() => onRegenerate?.(proposal)}>
                        <RefreshCw size={12} />
                        <span>重新执行</span>
                      </Button>
                    )}
                  </div>
                )}
              </div>
            )
          })}
        </div>
      )}

      <div className="border-t border-white/[0.06] px-3 py-1.5">
        <button
          type="button"
          aria-expanded={listOpen}
          onClick={() => setListOpen((prev) => !prev)}
          className="inline-flex cursor-pointer items-center gap-1 text-[11px] text-zinc-400 transition-colors hover:text-zinc-200"
        >
          <span>{listOpen ? '收起记录' : `展开记录（${proposals.length}）`}</span>
          {listOpen ? <ChevronUp size={12} aria-hidden="true" /> : <ChevronDown size={12} aria-hidden="true" />}
        </button>
      </div>
    </section>
  )
}

/** 仅用于对话中显式等待确认（PENDING）时的极简确认卡片。 */
function PendingConfirmationCard({
  proposal,
  accessToken,
  onDecide,
  onOpenTask,
}: {
  proposal: any
  accessToken: string
  onDecide: (proposal: any, decision: string, comment: string) => Promise<void>
  onOpenTask?: (runId: string) => void
}) {
  const [comment, setComment] = useState('')
  const [showDetails, setShowDetails] = useState(
    proposal.kind === CHANGE_SET_KIND.PROJECT_EDIT || proposal.kind === CHANGE_SET_KIND.ASSET_EDIT,
  )
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const summary = summarizeChangeSet(proposal)
  const projectTask = proposal.kind === CHANGE_SET_KIND.PROJECT_TASK
  const taskName = projectTask ? creativeTaskName({ operationType: proposal.proposed?.operationType }) : ''

  const decide = async (decision: string) => {
    setBusy(true); setError('')
    try { await onDecide(proposal, decision, comment) }
    catch (failure) { setError(failure instanceof Error ? failure.message : String(failure)) }
    finally { setBusy(false) }
  }

  return (
    <article className="overflow-hidden rounded-xl border border-amber-400/25 bg-[#141418] text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2 px-3 py-2.5">
        <div className="flex min-w-0 items-center gap-2">
          <span className="inline-flex shrink-0 rounded border border-amber-400/30 bg-amber-500/10 px-1.5 py-0.5 text-[10px] font-medium text-amber-200">
            {summary.badge}
          </span>
          <strong className="truncate font-medium text-zinc-100">
            {projectTask ? `确认启动「${taskName}」？` : summary.title}
          </strong>
        </div>
        <button
          type="button"
          onClick={() => setShowDetails((prev) => !prev)}
          className="inline-flex cursor-pointer items-center gap-1 text-[11px] text-zinc-400 hover:text-zinc-200"
        >
          <span>{showDetails ? '收起详情' : '查看详情'}</span>
          {showDetails ? <ChevronUp size={12} /> : <ChevronDown size={12} />}
        </button>
      </div>

      {showDetails && (
        <div className="border-t border-white/[0.06] bg-[#101014] px-3 py-2.5">
          <ProposalDetailBody proposal={proposal} accessToken={accessToken} onOpenTask={onOpenTask} />
        </div>
      )}

      <div className="space-y-2 border-t border-white/[0.06] px-3 py-2.5">
        <details className="text-zinc-400">
          <summary className="cursor-pointer text-[11px] hover:text-zinc-200">添加备注（可选）</summary>
          <Textarea
            aria-label="确认备注"
            maxLength={2000}
            rows={2}
            value={comment}
            onChange={(event) => setComment(event.target.value)}
            disabled={busy}
            className="mt-1.5"
          />
        </details>
        <div className="flex flex-wrap items-center gap-2">
          <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void decide(APPROVAL_DECISION.REJECT) }}>
            取消
          </Button>
          <Button size="sm" disabled={busy} onClick={() => { void decide(APPROVAL_DECISION.APPROVE) }}>
            {busy ? '处理中…' : '确认执行'}
          </Button>
        </div>
        {error && <p role="alert" className="text-red-300">{error}</p>}
      </div>
    </article>
  )
}

/** 单条操作按需展开后的干净内容视图（不含审批说教与内部调试元数据）。 */
function ProposalDetailBody({
  proposal,
  accessToken,
  onOpenTask,
}: {
  proposal: any
  accessToken: string
  onOpenTask?: (runId: string) => void
}) {
  const video = proposal.kind === CHANGE_SET_KIND.VIDEO_GENERATION
  const media = video || proposal.kind === CHANGE_SET_KIND.IMAGE_GENERATION

  if (proposal.kind === CHANGE_SET_KIND.PROJECT_TASK) {
    return (
      <div className="space-y-2 text-zinc-300">
        {proposal.taskRunId ? (
          <ProjectTaskApprovalStatus
            key={proposal.taskRunId}
            accessToken={accessToken}
            taskRunId={proposal.taskRunId}
            projectId={proposal.projectId}
            onOpenTask={onOpenTask}
          />
        ) : (
          <p className="text-zinc-400">
            目标：{proposal.proposed?.chapterTitle || `#${proposal.proposed?.resourceId}`}
          </p>
        )}
      </div>
    )
  }

  if (proposal.kind === CHANGE_SET_KIND.PROJECT_EDIT || proposal.kind === CHANGE_SET_KIND.ASSET_EDIT) {
    return <ProjectEditPreview proposed={proposal.proposed} before={proposal.before} />
  }

  if (proposal.kind === CHANGE_SET_KIND.SCRIPT) {
    return (
      <div className="space-y-2">
        {scriptDifferences(proposal.before, proposal.proposed).map((difference: any) => (
          <details key={difference.field} open={difference.changed} className="rounded-lg border border-white/[0.07] bg-[#131317] p-2">
            <summary className="cursor-pointer font-medium text-zinc-200">
              {difference.label} · {difference.changed ? '已变更' : '未变更'}
            </summary>
            <div className="mt-2 grid grid-cols-1 gap-2 sm:grid-cols-2">
              <div>
                <small className="text-[10px] text-zinc-500">原内容</small>
                <pre className="mt-1 overflow-x-auto whitespace-pre-wrap rounded-lg bg-black/40 p-2 text-zinc-400">
                  {difference.previous || '（空）'}
                </pre>
              </div>
              <div>
                <small className="text-[10px] text-zinc-500">新内容</small>
                <pre className="mt-1 overflow-x-auto whitespace-pre-wrap rounded-lg bg-[#16161b] p-2 text-zinc-100">
                  {difference.next || '（空）'}
                </pre>
              </div>
            </div>
          </details>
        ))}
      </div>
    )
  }

  if (media) {
    return (
      <div className="space-y-2.5 text-zinc-300">
        {video && proposal.proposed && (
          <p className="text-xs leading-relaxed text-zinc-300">{videoSummary(proposal.proposed)}</p>
        )}
        {proposal.proposed?.prompt && (
          <div className="space-y-1">
            <span className="text-[10px] font-medium text-zinc-500">提示词</span>
            <p className="max-h-40 overflow-y-auto whitespace-pre-wrap rounded-lg border border-white/[0.06] bg-[#141418] px-2.5 py-2 text-[11px] leading-relaxed text-zinc-200">
              {proposal.proposed.prompt}
            </p>
          </div>
        )}

        {video && (proposal.proposed?.firstFrameImage || proposal.proposed?.lastFrameImage) && (
          <div className="grid max-w-sm grid-cols-2 gap-2">
            {proposal.proposed.firstFrameImage && (
              <div className="space-y-1">
                <span className="text-[10px] text-zinc-500">首帧图</span>
                <img
                  src={resolveMediaUrl(proposal.proposed.firstFrameImage)}
                  alt="首帧图"
                  className="aspect-video w-full rounded-lg border border-white/[0.08] object-cover"
                />
              </div>
            )}
            {proposal.proposed.lastFrameImage && (
              <div className="space-y-1">
                <span className="text-[10px] text-zinc-500">尾帧图</span>
                <img
                  src={resolveMediaUrl(proposal.proposed.lastFrameImage)}
                  alt="尾帧图"
                  className="aspect-video w-full rounded-lg border border-white/[0.08] object-cover"
                />
              </div>
            )}
          </div>
        )}

        {video && (proposal.proposed?.referenceImages?.length > 0 || proposal.proposed?.referenceAudios?.length > 0) && (
          <div className="space-y-2">
            {proposal.proposed.referenceImages?.length > 0 && (
              <div className="flex flex-wrap gap-1.5">
                {proposal.proposed.referenceImages.map((src: string, index: number) => (
                  <div key={`${src}-${index}`} className="w-16 space-y-0.5">
                    <img
                      src={resolveMediaUrl(src)}
                      alt={`参考图 ${index + 1}`}
                      className="aspect-square w-full rounded-md border border-white/[0.08] object-cover"
                    />
                    <span className="block text-center font-mono text-[9px] text-zinc-500">{`<Picture ${index + 1}>`}</span>
                  </div>
                ))}
              </div>
            )}
            {proposal.proposed.referenceAudios?.length > 0 && (
              <ul className="space-y-1">
                {proposal.proposed.referenceAudios.map((src: string, index: number) => (
                  <li key={`${src}-${index}`} className="flex items-center gap-1.5 text-[11px] text-zinc-300">
                    <span className="rounded bg-white/[0.08] px-1.5 py-0.5 font-mono text-[10px]">
                      {`<Audio ${index + 1}>`}
                    </span>
                    <span className="truncate">{formatMediaLabel(src, `音频 ${index + 1}`)}</span>
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}
      </div>
    )
  }

  return (
    <div className="space-y-1.5 text-zinc-300">
      {(proposal.proposed?.shots ?? []).map((shot: any, index: number) => (
        <div
          key={index}
          className="flex items-center justify-between gap-2 rounded-lg border border-white/[0.06] bg-[#141418] px-2.5 py-1.5 text-[11px]"
        >
          <span className="truncate text-zinc-100">
            {index + 1}. {shot.title || '未命名镜头'}
          </span>
          <span className="shrink-0 text-[10px] text-zinc-500">
            {[shot.sceneName, shot.shotType, shot.durationSeconds != null ? `${shot.durationSeconds}秒` : null]
              .filter(Boolean)
              .join(' · ')}
          </span>
        </div>
      ))}
    </div>
  )
}
