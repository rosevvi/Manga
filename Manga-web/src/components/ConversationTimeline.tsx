import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react'
import {
  Ban,
  Bot,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  ChevronUp,
  CircleX,
  LoaderCircle,
  Wrench,
} from 'lucide-react'
import { CREATIVE_TOOL_LABEL, CREATIVE_TOOL_STATUS_LABEL } from '@/constants/creative'
import { CREATIVE_STEP_STATUS_LABEL } from '@/constants/collaboration'
import { groupTimelineRows } from './assistantActivitySummary'
import { buildConversationTimeline } from './conversationTimelineModel'
import ConversationMarkdown from './ConversationMarkdown'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

const TOOL_STATUS_ICON: Record<string, typeof Wrench> = {
  RUNNING: LoaderCircle,
  SUCCESS: CheckCircle2,
  ERROR: CircleX,
  DENIED: Ban,
  INTERRUPTED: Ban,
}
const RESULT_PREVIEW_HEIGHT = 256
const THINK_TICK_MS = 100

/** Keep the empty streaming state aligned with the rest of the transcript. */
export function ConversationLoading({ children = '正在思考…' }: { children?: ReactNode }) {
  return (
    <span className="inline-flex items-center gap-1.5 text-xs text-zinc-400" role="status">
      <LoaderCircle size={13} className="animate-spin" aria-hidden="true" />
      {children}
    </span>
  )
}

/** Open a live thought, follow its stream, and close it when the next activity starts. */
function ConversationThought({ item, compact }: { item: any; compact?: boolean }) {
  const [override, setOverride] = useState<{ streaming: boolean; open: boolean } | null>(null)
  const [now, setNow] = useState(Date.now)
  const viewport = useRef<HTMLDivElement>(null)
  const open = override && override.streaming === item.streaming ? override.open : Boolean(item.streaming)
  const start = Date.parse(item.occurredAt)
  const end = Date.parse(item.endedAt)
  const time = item.streaming ? now : end
  const duration = Number.isFinite(start) && Number.isFinite(time) ? Math.max(0, time - start) : null
  const label = duration !== null ? `思考 (${(duration / 1000).toFixed(1)}s)` : item.streaming ? '思考中' : '思考'

  useEffect(() => {
    if (!item.streaming || !Number.isFinite(start)) return undefined
    const tick = () => setNow(Date.now())
    tick()
    const timer = window.setInterval(tick, THINK_TICK_MS)
    return () => window.clearInterval(timer)
  }, [item.streaming, start])

  useEffect(() => {
    const element = viewport.current
    if (!open || !item.streaming || !element || !element.firstElementChild) return undefined
    const observer = new ResizeObserver(() => { element.scrollTop = element.scrollHeight })
    observer.observe(element.firstElementChild)
    return () => observer.disconnect()
  }, [open, item.streaming])

  return (
    <section className="conversation-thought animate-studio-fade" data-streaming={item.streaming || undefined}>
      <button
        type="button"
        aria-expanded={open}
        onClick={() => setOverride({ streaming: item.streaming, open: !open })}
        className="conversation-thought-toggle inline-flex h-7 cursor-pointer items-center gap-1.5 rounded-lg px-2 text-xs tabular-nums text-zinc-400 transition-colors hover:bg-white/[0.05] hover:text-zinc-100"
      >
        {item.streaming
          ? <LoaderCircle size={13} className="animate-spin text-zinc-300" aria-hidden="true" />
          : <CheckCircle2 size={13} className="text-zinc-400" aria-hidden="true" />}
        <span>{label}</span>
        {open ? <ChevronDown size={13} /> : <ChevronRight size={13} />}
      </button>

      <div className="conversation-disclosure" data-open={open || undefined} inert={!open}>
        <div className="conversation-disclosure-inner">
          <div
            ref={viewport}
            className={cn(
              'mt-1 ml-2.5 overflow-y-auto overscroll-contain border-l border-white/[0.1] pl-3 text-zinc-400',
              compact ? 'max-h-[88px]' : 'max-h-[160px]',
            )}
          >
            <ConversationMarkdown text={item.resultSummary} streaming={item.streaming} compact={compact} />
          </div>
        </div>
      </div>
    </section>
  )
}

/** Long tool results keep an inline preview and expose a collapse control while expanded. */
function ConversationToolResult({ item, onOpenTask }: { item: any; onOpenTask?: (id: string) => void }) {
  const [expanded, setExpanded] = useState(false)
  const [canExpand, setCanExpand] = useState(false)
  const content = useRef<HTMLDivElement>(null)
  const result = useRef<HTMLDivElement>(null)
  const text = item.failureReason || item.resultSummary

  useEffect(() => {
    const element = content.current
    if (!element) return undefined
    const measure = () => setCanExpand(element.scrollHeight > RESULT_PREVIEW_HEIGHT)
    const observer = new ResizeObserver(measure)
    observer.observe(element)
    measure()
    return () => observer.disconnect()
  }, [])

  function collapse() {
    setExpanded(false)
    requestAnimationFrame(() => result.current?.scrollIntoView({ block: 'nearest' }))
  }

  return (
    <div
      ref={result}
      data-expanded={expanded || undefined}
      data-overflow={canExpand || undefined}
      className="space-y-2 border-t border-white/[0.06] px-3 py-2.5"
    >
      <div
        style={{ '--result-preview-height': `${RESULT_PREVIEW_HEIGHT}px` } as CSSProperties}
        className={cn(!expanded && canExpand && 'max-h-[var(--result-preview-height)] overflow-hidden [mask-image:linear-gradient(#000_78%,transparent)]')}
      >
        <div ref={content} role={item.failureReason ? 'alert' : undefined} className={cn(item.failureReason && 'text-red-300')}>
          {text && <ConversationMarkdown text={text} />}
          {item.resourceLinks?.length > 0 && (
            <ul className="mt-2 flex flex-wrap gap-2 text-xs">
              {item.resourceLinks.map(({ href, label }: any) => (
                <li key={href}>
                  <a href={href} className="text-zinc-200 underline underline-offset-4 hover:text-white">{label}</a>
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>

      {canExpand && (
        <div>
          <button
            type="button"
            aria-expanded={expanded}
            onClick={expanded ? collapse : () => setExpanded(true)}
            className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-white/[0.1] bg-white/[0.04] px-2.5 py-1 text-[11px] text-zinc-300 transition-colors hover:border-white/[0.2] hover:text-white"
          >
            {expanded ? <ChevronUp size={13} /> : <ChevronDown size={13} />}
            <span>{expanded ? '收起结果' : '展开工具结果'}</span>
          </button>
        </div>
      )}

      {item.target?.kind === 'PROJECT_TASK' && onOpenTask && (
        <Button variant="secondary" size="sm" onClick={() => onOpenTask(item.target.id)}>
          <span>查看任务详情</span>
          <ChevronRight size={13} aria-hidden="true" />
        </Button>
      )}
    </div>
  )
}

function ConversationToolGroup({
  items,
  onOpenTask,
}: {
  items: any[]
  onOpenTask?: (id: string) => void
}) {
  const [listOpen, setListOpen] = useState(true)
  const [expandedId, setExpandedId] = useState<string | null>(null)
  const runningCount = items.filter((item) => item.status === 'RUNNING').length
  const title = runningCount > 0
    ? `正在执行操作（${items.length}）`
    : items.length === 1
      ? '已执行 1 项操作'
      : `已执行 ${items.length} 项操作`

  return (
    <section className="overflow-hidden rounded-xl border border-white/[0.08] bg-[#131317] text-xs">
      <div className="flex items-center gap-2 px-3 py-2 text-zinc-200">
        <span className="inline-flex h-5 w-5 items-center justify-center rounded-md border border-white/[0.08] bg-white/[0.04] text-zinc-400">
          {runningCount > 0 ? (
            <LoaderCircle size={12} className="animate-spin text-zinc-200" aria-hidden="true" />
          ) : (
            <Wrench size={12} aria-hidden="true" />
          )}
        </span>
        <span className="font-medium">{title}</span>
      </div>

      {listOpen && (
        <div className="divide-y divide-white/[0.05] border-t border-white/[0.06]">
          {items.map((item) => {
            const Icon = TOOL_STATUS_ICON[item.status] || Wrench
            const working = item.status === 'RUNNING'
            const label = item.actionLabel
              || (CREATIVE_TOOL_LABEL as Record<string, string>)[item.actionName]
              || item.actionName
            const hasDetail = Boolean(
              item.failureReason
                || item.resultSummary
                || item.resourceLinks?.length > 0
                || item.target?.kind === 'PROJECT_TASK',
            )
            const open = expandedId === item.id
            const statusText = (CREATIVE_TOOL_STATUS_LABEL as Record<string, string>)[item.status] || ''
            const rightMeta = item.inputSummary
              || (item.failureReason ? '执行失败' : statusText)

            return (
              <div key={item.id} className="min-w-0">
                <div className="flex items-center gap-2 px-3 py-2 transition-colors hover:bg-white/[0.03]">
                  <button
                    type="button"
                    disabled={!hasDetail}
                    aria-expanded={hasDetail ? open : undefined}
                    onClick={() => { if (hasDetail) setExpandedId(open ? null : item.id) }}
                    className={cn(
                      'flex min-w-0 flex-1 items-center gap-2.5 text-left',
                      hasDetail ? 'cursor-pointer' : 'cursor-default',
                    )}
                  >
                    <span
                      className={cn(
                        'inline-flex shrink-0 items-center justify-center rounded border px-1.5 py-0.5 text-[10px] font-medium leading-none',
                        item.status === 'ERROR'
                          ? 'border-red-500/30 bg-red-500/10 text-red-300'
                          : 'border-white/[0.1] bg-white/[0.04] text-zinc-300',
                      )}
                    >
                      {working ? '执行中' : item.status === 'ERROR' ? '失败' : '操作'}
                    </span>
                    <span title={label} className="min-w-0 flex-1 truncate text-xs text-zinc-100">
                      {label}
                    </span>
                    {rightMeta && (
                      <span className="hidden max-w-[38%] shrink-0 truncate font-mono text-[11px] text-zinc-500 sm:inline">
                        {rightMeta}
                      </span>
                    )}
                    <Icon
                      size={13}
                      className={cn(
                        'shrink-0',
                        working
                          ? 'animate-spin text-zinc-200'
                          : item.status === 'ERROR'
                            ? 'text-red-400'
                            : item.status === 'SUCCESS'
                              ? 'text-emerald-400/80'
                              : 'text-zinc-500',
                      )}
                      aria-hidden="true"
                    />
                  </button>

                  {item.target?.kind === 'PROJECT_TASK' && onOpenTask && (
                    <button
                      type="button"
                      onClick={() => onOpenTask(item.target.id)}
                      className="shrink-0 cursor-pointer rounded-md border border-white/[0.1] bg-white/[0.04] px-2 py-0.5 text-[10px] text-zinc-200 transition-colors hover:bg-white/[0.1]"
                    >
                      查看
                    </button>
                  )}
                </div>

                {open && hasDetail && (
                  <div className="bg-[#0f0f13]">
                    <ConversationToolResult item={item} onOpenTask={onOpenTask} />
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
          <span>{listOpen ? '收起操作' : `展开操作（${items.length}）`}</span>
          {listOpen ? <ChevronUp size={12} aria-hidden="true" /> : <ChevronDown size={12} aria-hidden="true" />}
        </button>
      </div>
    </section>
  )
}

function ConversationWorker({ item, onOpenTask }: { item: any; onOpenTask?: (id: string) => void }) {
  const [expanded, setExpanded] = useState(false)
  const viewport = useRef<HTMLDivElement>(null)
  const open = Boolean(item.active || expanded)
  const toolCount = item.children.filter((child: any) => child.type.startsWith('TOOL_')).length
  const summary = item.step.resultSummary
  const lastText = item.children.findLast((child: any) => child.type === 'CONTENT_DELTA')?.resultSummary
  const showResult = !item.active && summary && summary.trim() !== lastText?.trim()
  const Icon = item.active ? LoaderCircle : item.status === 'COMPLETED' ? CheckCircle2 : item.status === 'FAILED' ? CircleX : Ban

  useEffect(() => {
    const element = viewport.current
    if (!item.active || !element || !element.firstElementChild) return undefined
    const observer = new ResizeObserver(() => { element.scrollTop = element.scrollHeight })
    observer.observe(element.firstElementChild)
    return () => observer.disconnect()
  }, [item.active])

  return (
    <section
      data-status={item.active ? 'running' : item.status?.toLowerCase()}
      className="min-w-0 overflow-hidden rounded-xl border border-white/[0.09] bg-[#131317]"
    >
      <button
        type="button"
        aria-expanded={open}
        aria-disabled={item.active || undefined}
        onClick={() => { if (!item.active) setExpanded(!expanded) }}
        className="conversation-worker-heading flex w-full cursor-pointer items-center gap-2 px-3 py-2.5 text-left text-xs text-zinc-200 transition-colors hover:bg-white/[0.04]"
      >
        <Icon size={13} className={item.active ? 'animate-spin text-zinc-200' : 'text-zinc-400'} aria-hidden="true" />
        <Bot size={13} aria-hidden="true" className="text-zinc-400" />
        <strong className="truncate font-medium text-zinc-100">
          {item.step.displayName || item.step.profileId || '协作 Agent'}
        </strong>
        {toolCount > 0 && <small className="text-[11px] text-zinc-500">{toolCount} 步</small>}
        <span className="ml-auto text-[11px] text-zinc-400">
          {(CREATIVE_STEP_STATUS_LABEL as Record<string, string>)[item.status] || (item.active ? '运行中' : '已停止')}
        </span>
        {open ? <ChevronDown size={13} className="text-zinc-500" /> : <ChevronRight size={13} className="text-zinc-500" />}
      </button>

      <div className="conversation-disclosure" data-open={open || undefined} inert={!open}>
        <div className="conversation-disclosure-inner">
          <div ref={viewport} className="max-h-[360px] overflow-y-auto border-t border-white/[0.06] px-3 py-2.5">
            <div className="grid min-w-0 gap-3 [&>*]:min-w-0">
              <ConversationRows items={item.children} compact onOpenTask={onOpenTask} />
              {showResult && <ConversationMarkdown text={summary} compact />}
              {item.step.errorMessage && <p role="alert" className="text-xs text-red-300">{item.step.errorMessage}</p>}
              {item.active && !item.children.length && <ConversationLoading />}
            </div>
          </div>
        </div>
      </div>
    </section>
  )
}

function ConversationRows({
  items,
  compact = false,
  onOpenTask,
}: {
  items: any[]
  compact?: boolean
  onOpenTask?: (id: string) => void
}) {
  const blocks = groupTimelineRows(items)
  return (
    <>
      {blocks.map((block) => {
        if (block.kind === 'TOOL_GROUP' && block.items) {
          return <ConversationToolGroup key={block.id} items={block.items} onOpenTask={onOpenTask} />
        }
        const item = block.item
        switch (item.type) {
          case 'REASONING_DELTA':
            return <ConversationThought key={item.id} item={item} compact={compact} />
          case 'SUB_AGENT':
            return <ConversationWorker key={item.id} item={item} onOpenTask={onOpenTask} />
          case 'CONTENT_DELTA':
            return <ConversationMarkdown key={item.id} text={item.resultSummary} streaming={item.streaming} compact={compact} />
          default:
            return null
        }
      })}
    </>
  )
}

/** Render live and persisted turns through one timeline with the same ordering and controls. */
export default function ConversationTimeline(props: any) {
  const { items, active } = buildConversationTimeline(props)
  if (!items.length && !active) return null
  return (
    <div className="grid min-w-0 gap-3 [&>*]:min-w-0">
      <ConversationRows items={items} onOpenTask={props.onOpenTask} />
      {active && !items.length && <ConversationLoading>{props.loadingText}</ConversationLoading>}
    </div>
  )
}
