import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Bot, CheckCircle2, ChevronDown, ChevronRight, LoaderCircle, Wrench } from 'lucide-react'
import { CREATIVE_STEP_STATUS_LABEL } from '@/constants/collaboration'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { CREATIVE_TOOL_LABEL } from '@/constants/creative'
import { isAgentActivity, orderedExecutionSections, timelineCards } from './creativeTimeline'
import AssistantMarkdown, { AssistantThinking } from './AssistantMarkdown'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'

const ACTIVE = new Set(['RUNNING', 'READY', 'WAITING_CHILDREN', 'WAITING_APPROVAL', 'WAITING_JOB', 'WAITING_REPAIR_CONFIRMATION'])
const TERMINAL_EVENTS = new Set(['RUN_COMPLETED', 'RUN_FAILED', 'RUN_CANCELLED'])
const TECHNICAL_LABEL: Record<string, string> = {
  RUN_ACCEPTED: '任务已受理', RUN_STARTED: '任务开始', PLAN_CREATED: '协作计划建立',
  STEP_CREATED: '步骤已建立', STEP_STARTED: '开始执行', STEP_COMPLETED: '步骤完成', STEP_FAILED: '步骤失败',
  RUN_COMPLETED: '任务完成', RUN_FAILED: '任务失败', RUN_CANCELLED: '任务结束', RUN_CANCEL_REQUESTED: '请求停止',
  REPAIR_CONFIRMATION_REQUIRED: '等待确认修订', REPAIR_CONFIRMATION_DECIDED: '修订确认已处理',
}

/** 展示任务调度、审批和作业记录，沿用已读取的执行事件。 */
export function CreativeTaskEventLog({ events }: { events: any[] }) {
  return (
    <ol className="space-y-1.5 font-mono text-[11px] text-zinc-400">
      {events.filter(({ type }) => !isAgentActivity(type)).map((item) => (
        <li key={item.id} className="leading-relaxed">
          <time className="text-zinc-500">{item.occurredAt?.slice(11, 19)}</time>{' '}
          <span className="text-zinc-200">{TECHNICAL_LABEL[item.type] || item.actionName || item.type}</span>
          {item.failureReason && <p role="alert" className="mt-0.5 text-red-300">{item.failureReason}</p>}
        </li>
      ))}
    </ol>
  )
}

interface CreativeExecutionTimelineProps {
  runId: string
  graph: any
  events: any[]
  run: any
  assistantFallback?: string
}

/** 按计划、Agent 与工具组织服务端事实；手动折叠状态不会被增量更新覆盖。 */
export default function CreativeExecutionTimeline({
  runId,
  graph,
  events,
  run,
  assistantFallback,
}: CreativeExecutionTimelineProps) {
  const storageKey = `manga.execution-folds.${runId}`
  const [folds, setFolds] = useState<Record<string, boolean>>(() => {
    try { return JSON.parse(sessionStorage.getItem(storageKey) || '{}') }
    catch { return {} }
  })
  const [newContent, setNewContent] = useState(false)
  const anchor = useRef<HTMLDivElement>(null)
  const follow = useRef(true)
  const scroller = useRef<HTMLElement | null>(null)
  const observedHeight = useRef(0)

  const cards = timelineCards(events, true, run)
  const hasAssistantText = cards.some((item: any) => item.type === 'CONTENT_DELTA' && !item.parentStepId)
  const nodes = new Map<string, any>((graph?.nodes || []).filter((node: any) => node.profile).map((node: any) => [node.stepId, node]))
  for (const event of events) {
    if (event.stepId && !nodes.has(event.stepId) && (event.agentName || ['CONTENT_DELTA', 'REASONING_DELTA'].includes(event.type))) {
      nodes.set(event.stepId, {
        stepId: event.stepId, parentStepId: event.parentStepId, planId: event.planId,
        displayName: event.agentName || '创作 Agent', status: 'RUNNING', ownerEpoch: event.ownerEpoch,
      })
    }
  }
  const plans = [...(graph?.plans || [])]
  for (const event of events) {
    if (event.planId && !plans.some((plan) => plan.planId === event.planId)) {
      plans.push({ planId: event.planId, round: event.round, title: (event.type === 'PLAN_CREATED' && event.actionLabel) || '创作协作' })
    }
  }
  const sections = orderedExecutionSections([...nodes.values()].filter((node) => !node.planId), plans, cards)
  const terminal = CREATIVE_TERMINAL_STATUSES.has(run?.status) || events.some((item) => TERMINAL_EVENTS.has(item.type))

  const setExpanded = (id: string, open: boolean) => {
    setFolds((previous) => {
      const next = { ...previous, [id]: open }
      try { sessionStorage.setItem(storageKey, JSON.stringify(next)) } catch { /* ignore */ }
      return next
    })
  }

  const disclosure = (id: string, title: ReactNode, content: ReactNode, defaultOpen = false, className = '') => {
    const open = folds[id] ?? defaultOpen
    return (
      <section
        key={id}
        data-disclosure-id={id}
        className={cn('min-w-0 overflow-hidden rounded-xl border border-white/[0.08] bg-[#141418]', className)}
      >
        <button
          type="button"
          aria-expanded={open}
          onClick={() => setExpanded(id, !open)}
          className="flex w-full cursor-pointer items-center gap-2 px-3 py-2 text-left text-xs text-zinc-200 transition-colors hover:bg-white/[0.04]"
        >
          {open ? <ChevronDown size={14} className="shrink-0 text-zinc-400" /> : <ChevronRight size={14} className="shrink-0 text-zinc-500" />}
          {title}
        </button>
        {open && (
          <div className="space-y-2.5 border-t border-white/[0.06] px-3 py-2.5 text-xs text-zinc-300">
            {content}
          </div>
        )}
      </section>
    )
  }

  useEffect(() => {
    const element = anchor.current?.closest<HTMLElement>('.task-center-scroll')
    const detail = anchor.current?.closest<HTMLElement>('.task-detail')
    if (!element || !detail) return undefined
    scroller.current = element
    const onScroll = () => {
      follow.current = element.scrollHeight - element.scrollTop - element.clientHeight < 80
      if (follow.current) setNewContent(false)
    }
    element.addEventListener('scroll', onScroll, { passive: true })
    onScroll()
    const observer = new ResizeObserver(() => {
      const height = detail.getBoundingClientRect().height
      if (height > observedHeight.current) {
        if (follow.current) element.scrollTop = element.scrollHeight
        else if (observedHeight.current) setNewContent(true)
      }
      observedHeight.current = height
    })
    observer.observe(detail)
    return () => { observer.disconnect(); element.removeEventListener('scroll', onScroll) }
  }, [])

  useEffect(() => {
    if (!events.length) return undefined
    if (follow.current) {
      const frame = requestAnimationFrame(() => { if (scroller.current) scroller.current.scrollTop = scroller.current.scrollHeight })
      return () => cancelAnimationFrame(frame)
    }
    setNewContent(true)
    return undefined
  }, [events])

  const renderCard = (item: any, latestToolId: string | undefined, streaming: boolean) => {
    if (item.type === 'CONTENT_DELTA') {
      return (
        <div key={item.id}>
          <AssistantMarkdown text={item.resultSummary} streaming={streaming} />
        </div>
      )
    }
    if (item.type === 'REASONING_DELTA') {
      return disclosure(
        `reasoning:${item.id}`,
        <><Bot size={13} className="text-zinc-400" /><strong className="font-medium text-zinc-200">供应商分析</strong></>,
        <AssistantMarkdown text={item.resultSummary} streaming={streaming} />,
        streaming,
        'bg-[#111114]',
      )
    }
    const working = item.status === 'RUNNING'
    const toolId = `tool:${item.stepId}:${item.ownerEpoch}:${item.actionId}`
    return disclosure(
      toolId,
      <>
        {working ? <LoaderCircle size={13} className="animate-spin text-zinc-200" /> : <Wrench size={13} className="text-zinc-400" />}
        <strong className="min-w-0 flex-1 truncate font-medium text-zinc-100">
          {item.actionLabel || (CREATIVE_TOOL_LABEL as Record<string, string>)[item.actionName] || item.actionName}
        </strong>
        {item.callCount > 1 && <small className="text-[11px] text-zinc-500">第 {item.callCount} 次调用</small>}
        {item.reused && <small className="text-[11px] text-zinc-500">复用结果</small>}
        <Badge variant={item.status === 'ERROR' ? 'destructive' : item.status === 'SUCCESS' ? 'success' : 'secondary'}>
          {working ? '执行中' : item.status === 'SUCCESS' ? '成功' : item.status === 'ERROR' ? '失败' : '已中断'}
        </Badge>
      </>,
      <>
        {item.inputSummary && <p className="text-zinc-400">目标 · {item.inputSummary}</p>}
        {item.resultSummary && <p className="whitespace-pre-wrap text-zinc-200">{item.resultSummary}</p>}
        {item.failureReason && <p role="alert" className="text-red-300">{item.failureReason}</p>}
        <small className="block font-mono text-[10px] text-zinc-500">
          {item.startedAt?.replace('T', ' ')}{item.finishedAt && ` → ${item.finishedAt.replace('T', ' ')}`}
        </small>
        {!item.inputSummary && !item.resultSummary && !item.failureReason && (
          <small className="text-zinc-500">执行中时显示状态，完成后更新结果。</small>
        )}
      </>,
      working || item.id === latestToolId,
      item.status === 'ERROR' ? 'border-red-500/30' : '',
    )
  }

  const renderAgent = (
    node: any,
    items = cards.filter((item: any) => item.stepId === node.stepId && isAgentActivity(item.type)),
    id = `agent:${node.stepId}`,
    current = true,
  ) => {
    const lastStatus = [...events].reverse().find(
      (item) => item.stepId === node.stepId && ['STEP_STARTED', 'STEP_COMPLETED', 'STEP_FAILED'].includes(item.type),
    )
    const statusMap: Record<string, string> = { STEP_STARTED: 'RUNNING', STEP_COMPLETED: 'COMPLETED', STEP_FAILED: 'FAILED' }
    const status = lastStatus && (graph?.throughSequence || 0) < lastStatus.sequence
      ? statusMap[lastStatus.type]
      : node.status
    const active = current && ACTIVE.has(status)
    const latestToolId = items.findLast((item: any) => item.type.startsWith('TOOL_'))?.id
    const renderedItems = items.map((item: any, index: number) => renderCard(
      item,
      latestToolId,
      !terminal && current && status === 'RUNNING' && index === items.length - 1,
    ))
    const directorHasOutput = !node.parentStepId && items.some((item: any) => item.type === 'CONTENT_DELTA')

    return disclosure(
      id,
      <>
        {current && status === 'RUNNING'
          ? <LoaderCircle size={14} className="animate-spin text-zinc-200" />
          : status === 'COMPLETED'
            ? <CheckCircle2 size={14} className="text-emerald-400" />
            : <Bot size={14} className="text-zinc-400" />}
        <strong className="truncate font-semibold text-zinc-100">{node.displayName || node.profileId || '创作 Agent'}</strong>
        <Badge variant="secondary" className="ml-auto">
          {current ? ((CREATIVE_STEP_STATUS_LABEL as Record<string, string>)[status] || status) : '已交给协作 Agent'}
        </Badge>
      </>,
      <>
        {renderedItems}
        {!items.length && (status === 'RUNNING'
          ? <AssistantThinking />
          : <p className="text-zinc-500">{node.waitingReason || (active ? '正在准备执行…' : '该步骤未输出额外过程文字。')}</p>)}
        {current && node.resultSummary && disclosure(
          `result:${node.stepId}`,
          <strong className="font-medium text-zinc-100">最终结果</strong>,
          <>
            <AssistantMarkdown text={node.resultSummary} />
            {node.verdict && <p className="text-zinc-300">评审：{node.verdict === 'PASS' ? '通过' : '需要修订'}</p>}
            {!!node.issues?.length && (
              <ul className="list-disc pl-4 text-zinc-400">
                {node.issues.map((issue: string, index: number) => <li key={index}>{issue}</li>)}
              </ul>
            )}
          </>,
        )}
        {current && node.errorMessage && <p role="alert" className="text-red-300">{node.errorMessage}</p>}
        {current && disclosure(
          `meta:${node.stepId}`,
          <span className="text-zinc-400">执行信息</span>,
          <small className="font-mono text-[11px] text-zinc-500">
            步骤 {node.stepId} · {node.profileId} · v{node.profileVersion} · 当前代次 {node.ownerEpoch}
          </small>,
        )}
      </>,
      active || directorHasOutput,
      'bg-[#121215]',
    )
  }

  return (
    <div ref={anchor} className="space-y-3">
      <div className="flex items-center justify-between gap-2">
        <strong className="text-xs font-semibold text-zinc-300">执行过程</strong>
        <Button
          variant="secondary"
          size="sm"
          onClick={() => {
            const next = { ...folds }
            for (const node of nodes.values()) next[`agent:${node.stepId}`] = false
            for (const section of sections) next[section.id] = false
            next.technical = false
            setFolds(next)
            try { sessionStorage.setItem(storageKey, JSON.stringify(next)) } catch { /* ignore */ }
          }}
        >
          全部收起
        </Button>
      </div>

      {sections.map(({ id, plan, node, items, current }: any) => {
        if (node) return renderAgent(node, items, id, current)
        const workers = [...nodes.values()].filter((item) => item.planId === plan.planId)
        return disclosure(
          id,
          <strong className="font-semibold text-zinc-100">
            {plan.round ? `第 ${plan.round} 轮 · ` : ''}{plan.title}
          </strong>,
          <div className="space-y-2.5">{workers.map((worker) => renderAgent(worker))}</div>,
          workers.some((item) => ACTIVE.has(item.status)),
          'bg-[#111114]',
        )
      })}

      {assistantFallback && !hasAssistantText && (
        <div><AssistantMarkdown text={assistantFallback} /></div>
      )}

      {disclosure('technical', <span className="text-zinc-400">任务与调度记录</span>, <CreativeTaskEventLog events={events} />)}

      {newContent && (
        <Button
          variant="secondary"
          size="sm"
          onClick={() => {
            follow.current = true
            setNewContent(false)
            if (scroller.current) scroller.current.scrollTop = scroller.current.scrollHeight
          }}
        >
          有新内容 · 回到最新
        </Button>
      )}
    </div>
  )
}
