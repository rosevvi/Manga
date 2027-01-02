import { useEffect, useRef, useState } from 'react'
import { Check, ChevronDown, Circle, CircleAlert, LoaderCircle, MessageSquareText, Minus } from 'lucide-react'
import type { ProjectTurn, ProjectTurnStage } from '@/api/creativeConversationApi'
import { getErrorMessage } from '@/lib/errors'
import { cn } from '@/lib/utils'
import { Button } from '@/components/ui/button'
import { ConversationAssistantTurn, ConversationUserTurn } from './ConversationTurns'
import { ConversationLoading } from './ConversationTimeline'
import ConversationMarkdown from './ConversationMarkdown'
import CreativeRunDetails from './CreativeRunDetails'
import { RUN_STATUS_LABEL } from './creativeTaskEvents'
import { hasRun, isProcessing, projectTurns, turnDetails, type TurnDetail, type useProjectTimeline } from './projectTaskTimeline'
import ProjectRunDetails from './ProjectRunDetails'
import { stageDuration } from './screenplayState'

const turnNames: Record<ProjectTurn['kind'], string> = {
  IMPORT: '导入剧本',
  CHAPTER: '新增章节',
  RENDER: '剧本优化',
  EDIT: '更新剧本',
  STYLE_REVIEW: '画风对比',
  IMAGE_PROMPT: '生成图片提示词',
  ASSISTANT_CHAT: '项目管理助手',
  EXTRACT_CHAPTER_ASSETS: '识别章节资产',
  GENERATE_ASSET_IMAGE: '生成资产图片',
  STORYBOARD: '剧本分镜',
  DIRECTION: '演出导演',
}

interface ProjectTaskConversationProps {
  projectId: number
  accessToken: string
  timeline: ReturnType<typeof useProjectTimeline>
  selectedRunId: string | null
  pending: { runId: string | null; content: string } | null
  onSelect: (runId: string | null) => void
  onRetried: (run: any) => void
  onRegenerate: (prompt: string) => void
}

/** 一次提交对应一轮消息。后台协作直接读阶段记录，仅活动对话和手动展开的详情订阅事件流。 */
export default function ProjectTaskConversation({
  projectId, accessToken, timeline, selectedRunId, pending, onSelect, onRetried, onRegenerate,
}: ProjectTaskConversationProps) {
  const [opened, setOpened] = useState<string[]>([])
  const pages = timeline.data?.pages
  const turns = projectTurns(pages)
  const activeId = pages?.[0]?.activeRun?.runId
  const selected = useRef<HTMLDivElement>(null)
  const selectedTurn = turns.find(turn => hasRun(turn, selectedRunId))
  const showPending = pending && !turns.some(turn => hasRun(turn, pending.runId))
  function isExpanded(detail: TurnDetail) {
    return opened.includes(detail.id) || !!selectedRunId && detail.runIds.includes(selectedRunId)
  }
  function toggle(detail: TurnDetail) {
    if (selectedRunId && detail.runIds.includes(selectedRunId)) onSelect(null)
    setOpened(ids => isExpanded(detail) ? ids.filter(item => item !== detail.id) : [...ids, detail.id])
  }

  const externalId = selectedRunId && !selectedTurn && !timeline.isPending ? selectedRunId : null
  const liveId = activeId && !turns.some(turn => hasRun(turn, activeId)) ? activeId : showPending ? pending.runId : null

  useEffect(() => {
    if (!selectedRunId) return
    const id = requestAnimationFrame(() => selected.current?.scrollIntoView({ block: 'nearest' }))
    return () => cancelAnimationFrame(id)
  }, [selectedRunId, selectedTurn?.id, externalId])

  function details(runId: string, turn?: ProjectTurn) {
    const chat = turn?.kind === 'ASSISTANT_CHAT' && turn.runId === runId || runId === activeId || runId === pending?.runId
    return (
      <CreativeRunDetails
        key={runId} embedded accessToken={accessToken} runId={runId}
        conversationView={chat} stopInComposer={chat} taskView={!chat}
        awaitingVerification={turn?.stages.some(stage => stage.runId === runId && stage.status === 'UNKNOWN')}
        expandThoughts={chat && !!turn && !isProcessing(turn.status)}
        assistantFallback={chat ? turn?.answer : undefined} onRegenerate={onRegenerate}
        onOpenTask={onSelect} onRetried={onRetried}
        onChanged={run => {
          if (!isProcessing(run.status) && (!turn || isProcessing(turn.status) || turn.status === 'UNKNOWN')) void timeline.refetch()
        }}
      />
    )
  }

  return (
    <section aria-label="项目任务" className="grid min-w-0 gap-6 [&>*]:min-w-0">
      {timeline.hasNextPage && (
        <Button size="sm" variant="ghost" className="justify-self-center" disabled={timeline.isFetchingNextPage}
          onClick={() => void timeline.fetchNextPage()}>
          {timeline.isFetchingNextPage ? '正在读取…' : '加载更早消息'}
        </Button>
      )}
      {timeline.isError && (
        <p role="alert" className="flex items-center gap-2 text-xs text-red-300">
          {getErrorMessage(timeline.error)}
          <Button variant="ghost" size="sm" onClick={() => void timeline.refetch()}>重新读取</Button>
        </p>
      )}
      {timeline.isPending && <ConversationLoading>正在读取项目任务…</ConversationLoading>}
      {!turns.length && !pending && !activeId && !selectedRunId && timeline.isSuccess && (
        <div className="grid justify-items-center gap-2 py-16 text-center">
          <MessageSquareText size={24} className="mb-1 text-zinc-400" />
          <h2 className="text-sm font-semibold text-zinc-100">项目任务</h2>
          <p className="max-w-md text-xs leading-5 text-zinc-400">导入剧本或在下方发送需求后，这里会展示各个 Agent 的执行过程和结果。</p>
        </div>
      )}

      {turns.map(turn => {
        const chat = turn.kind === 'ASSISTANT_CHAT'
        const live = chat && turn.runId && (turn.runId === activeId || isProcessing(turn.status))
        const focused = turn === selectedTurn
        const groups = turnDetails(turn, !!live)
        const expanded = groups.filter(isExpanded)
        const duplicateError = turn.stages.some(stage => stage.errorMessage === turn.errorMessage)
        return (
          <section key={turn.id} className="grid min-w-0 gap-3 [&>*]:min-w-0">
            <ConversationUserTurn text={turn.content} />
            <ConversationAssistantTurn>
              <div className="space-y-2.5">
                <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-xs">
                  <strong className="font-medium text-zinc-200">{turnNames[turn.kind]}</strong>
                  <StatusText status={turn.status} />
                  <time dateTime={turn.createdAt} className="text-[11px] tabular-nums text-zinc-500">
                    {new Date(turn.createdAt).toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' })}
                  </time>
                </div>
                {turn.stages.length > 0 && <AgentStages stages={turn.stages} />}
                {!live && !expanded.length && turn.errorMessage && !duplicateError && (
                  <p className="text-xs leading-relaxed break-words text-red-300">{turn.errorMessage}</p>
                )}
                {turn.answer && !(chat && (live || expanded.some(item => item.id === turn.runId))) && <ConversationMarkdown text={turn.answer} />}
                {live && turn.runId && (
                  <div ref={focused && selectedRunId === turn.runId ? selected : undefined}>{details(turn.runId, turn)}</div>
                )}
                {groups.length > 0 && (
                  <div className="flex flex-wrap gap-1">
                    {groups.map(item => (
                      <Button key={item.id} variant="ghost" size="sm" aria-expanded={isExpanded(item)}
                        className="h-7 gap-1 rounded-lg border border-white/[0.09] bg-white/[0.025] px-2 text-[11px] text-zinc-300"
                        onClick={() => toggle(item)}>
                        {groups.length > 1 && <span className="max-w-40 truncate">{item.name || turnNames[turn.kind]}</span>}
                        {isExpanded(item) ? '收起详情' : '运行详情'}
                        <ChevronDown size={12} className={cn(isExpanded(item) && 'rotate-180')} />
                      </Button>
                    ))}
                  </div>
                )}
                {expanded.length > 0 && (
                  <ProjectRunDetails accessToken={accessToken} projectId={projectId} turn={turn} expanded={expanded}>
                    {(item, thoughts) => (
                      <div key={item.id} ref={focused && selectedRunId && item.runIds.includes(selectedRunId) ? selected : undefined}
                        className="space-y-2 border-l border-white/[0.09] pl-3">
                        {groups.length > 1 && <h3 className="text-xs text-zinc-400">{item.name || turnNames[turn.kind]}</h3>}
                        {thoughts}
                        {item.runIds.map(id => details(id, turn))}
                      </div>
                    )}
                  </ProjectRunDetails>
                )}
              </div>
            </ConversationAssistantTurn>
          </section>
        )
      })}

      {showPending && <ConversationUserTurn text={pending.content} />}
      {showPending && !pending.runId && <ConversationLoading>正在提交…</ConversationLoading>}
      {liveId && <ConversationAssistantTurn>{details(liveId)}</ConversationAssistantTurn>}
      {externalId && externalId !== liveId && externalId !== pending?.runId && (
        <div ref={selected} className="space-y-2">
          <Button size="sm" variant="ghost" onClick={() => onSelect(null)}>收起详情</Button>
          <ConversationAssistantTurn>{details(externalId)}</ConversationAssistantTurn>
        </div>
      )}
    </section>
  )
}

function StatusText({ status }: { status: string }) {
  return (
    <span className={cn('text-[11px] text-zinc-400', status === 'FAILED' && 'text-red-300',
      status === 'COMPLETED' && 'text-emerald-300', (isProcessing(status) || status === 'UNKNOWN') && 'text-amber-200')}>
      {RUN_STATUS_LABEL[status] || status}
    </span>
  )
}

function AgentStages({ stages }: { stages: ProjectTurnStage[] }) {
  const [now, setNow] = useState(Date.now)
  const active = stages.some(stage => stage.startedAt && isProcessing(stage.status))
  useEffect(() => {
    if (!active) return
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [active])

  return (
    <ol aria-label="执行过程" className="rounded-xl border border-white/[0.08] bg-white/[0.025] px-3 py-3">
      {stages.map((stage, index) => {
        const running = isProcessing(stage.status) && !!stage.startedAt
        const Icon = running ? LoaderCircle : stage.status === 'COMPLETED' ? Check :
          ['FAILED', 'UNKNOWN'].includes(stage.status) ? CircleAlert : isProcessing(stage.status) ? Circle : Minus
        const duration = stageDuration({
          startedAt: stage.startedAt ?? null, finishedAt: stage.finishedAt ?? null,
          status: running ? 'RUNNING' : 'COMPLETED',
        }, now)
        return (
          <li key={stage.id} className="relative grid grid-cols-[18px_minmax(0,1fr)] gap-2 pb-3 last:pb-0">
            {index < stages.length - 1 && <span className="absolute top-5 bottom-0 left-[8px] w-px bg-white/10" />}
            <Icon size={14} aria-hidden="true" className={cn('mt-0.5 ml-0.5 text-zinc-500',
              running && 'animate-spin text-amber-200', stage.status === 'COMPLETED' && 'text-emerald-300',
              stage.status === 'UNKNOWN' && 'text-amber-200', stage.status === 'FAILED' && 'text-red-300')} />
            <div className="min-w-0 space-y-1 text-xs">
              <div className="flex flex-wrap items-center gap-x-2 gap-y-1 leading-5">
                <strong className="font-medium text-zinc-100">{stage.agent}</strong>
                <StatusText status={stage.status} />
                {stage.chapterTitle && <span className="min-w-0 truncate text-zinc-400" title={stage.chapterTitle}>{stage.chapterTitle}</span>}
                {stage.model && <span title={stage.model} className="min-w-0 truncate text-[11px] text-zinc-400">{stage.model}</span>}
                {duration && <span className="ml-auto text-[11px] tabular-nums text-zinc-400">{running ? '已等待' : '耗时'} {duration}</span>}
              </div>
              {stage.summary && <p className="leading-relaxed break-words whitespace-pre-line text-zinc-300">{stage.summary}</p>}
              {stage.errorMessage && <p className="leading-relaxed break-words text-red-300">{stage.errorMessage}</p>}
            </div>
          </li>
        )
      })}
    </ol>
  )
}
