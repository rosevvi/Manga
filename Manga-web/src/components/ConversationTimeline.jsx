import { useEffect, useRef, useState } from 'react'
import { Ban, Bot, CheckCircle2, ChevronDown, ChevronRight, ChevronUp, CircleX, LoaderCircle, Wrench } from 'lucide-react'
import { CREATIVE_TOOL_LABEL, CREATIVE_TOOL_STATUS_LABEL } from '../constants/creative'
import { CREATIVE_STEP_STATUS_LABEL } from '../constants/collaboration'
import { buildConversationTimeline } from './conversationTimelineModel'
import ConversationMarkdown from './ConversationMarkdown'
import './conversation-activity.css'

const TOOL_STATUS_ICON = { RUNNING: LoaderCircle, SUCCESS: CheckCircle2, ERROR: CircleX, DENIED: Ban, INTERRUPTED: Ban }
const RESULT_PREVIEW_HEIGHT = 256
const THINK_TICK_MS = 100

/** Keep the empty streaming state aligned with the rest of the transcript. */
export function ConversationLoading({ children = '正在思考…' }) {
  return <span className="conversation-loading" role="status"><LoaderCircle size={14} aria-hidden="true" />{children}</span>
}

/** Open a live thought, follow its stream, and close it when the next activity starts. */
function ConversationThought({ item, compact }) {
  const [override, setOverride] = useState(null)
  const [now, setNow] = useState(Date.now)
  const viewport = useRef(null)
  const open = override?.streaming === item.streaming ? override.open : item.streaming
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
    if (!open || !item.streaming || !element) return undefined
    const content = element.firstElementChild
    const observer = new ResizeObserver(() => { element.scrollTop = element.scrollHeight })
    observer.observe(content)
    return () => observer.disconnect()
  }, [open, item.streaming])

  return <section className="conversation-thought" data-streaming={item.streaming || undefined}>
    <button type="button" className="conversation-thought-toggle" aria-expanded={open}
      onClick={() => setOverride({ streaming: item.streaming, open: !open })}>
      {item.streaming ? <LoaderCircle size={14} className="conversation-spinner" aria-hidden="true" /> : <CheckCircle2 size={14} aria-hidden="true" />}
      {label}{open ? <ChevronDown size={13} /> : <ChevronRight size={13} />}
    </button>
    <div className="conversation-disclosure" data-open={open || undefined} inert={!open}>
      <div className="conversation-disclosure-inner">
        <div className={`conversation-thought-scroll${compact ? ' compact' : ''}`} ref={viewport}>
          <ConversationMarkdown text={item.resultSummary} streaming={item.streaming} compact={compact} />
        </div>
      </div>
    </div>
  </section>
}

/** Long tool results keep an inline preview and expose a collapse control while expanded. */
function ConversationToolResult({ item, onOpenTask }) {
  const [expanded, setExpanded] = useState(false)
  const [canExpand, setCanExpand] = useState(false)
  const content = useRef(null)
  const result = useRef(null)
  const text = item.failureReason || item.resultSummary

  useEffect(() => {
    const element = content.current
    const measure = () => setCanExpand(element.scrollHeight > RESULT_PREVIEW_HEIGHT)
    const observer = new ResizeObserver(measure)
    observer.observe(element)
    return () => observer.disconnect()
  }, [])

  function collapse() {
    setExpanded(false)
    requestAnimationFrame(() => result.current?.scrollIntoView({ block: 'nearest' }))
  }

  return <div className="conversation-tool-result" ref={result} data-expanded={expanded || undefined} data-overflow={canExpand || undefined}>
    <div className="conversation-result-preview" style={{ '--result-preview-height': `${RESULT_PREVIEW_HEIGHT}px` }}>
      <div ref={content} className="conversation-result-content" role={item.failureReason ? 'alert' : undefined}>
        {text && <ConversationMarkdown text={text} />}
        {item.resourceLinks?.length > 0 && <ul className="conversation-result-links">{item.resourceLinks.map(({ href, label }) =>
          <li key={href}><a href={href}>{label}</a></li>)}</ul>}
      </div>
    </div>
    {canExpand && <div className="conversation-result-control">
      <button type="button" aria-expanded={expanded} onClick={expanded ? collapse : () => setExpanded(true)}>
        {expanded ? <ChevronUp size={14} /> : <ChevronDown size={14} />}
        {expanded ? '收起结果' : '展开工具结果'}
      </button>
    </div>}
    {item.target?.kind === 'PROJECT_TASK' && onOpenTask && <button type="button" className="workspace-secondary"
      onClick={() => onOpenTask(item.target.id)}>查看任务详情 <ChevronRight size={14} aria-hidden="true" /></button>}
  </div>
}

/** Display the result already returned by a tool immediately below its status line. */
function ConversationTool({ item, onOpenTask }) {
  const Icon = TOOL_STATUS_ICON[item.status] || Wrench
  const working = item.status === 'RUNNING'
  return <section className="conversation-tool" data-status={item.status?.toLowerCase()}>
    <header className="conversation-tool-heading">
      <Wrench size={16} aria-hidden="true" />
      <h3 title={item.actionLabel}>{item.actionLabel || CREATIVE_TOOL_LABEL[item.actionName] || item.actionName}</h3>
      <span className="conversation-tool-status"><Icon size={14} className={working ? 'conversation-spinner' : undefined} aria-hidden="true" />
        {CREATIVE_TOOL_STATUS_LABEL[item.status] || '等待状态'}</span>
    </header>
    {(item.failureReason || item.resultSummary || item.resourceLinks?.length > 0 || item.target?.kind === 'PROJECT_TASK')
      && <ConversationToolResult item={item} onOpenTask={onOpenTask} />}
  </section>
}

/** A child agent opens while active and folds into its status row on completion. */
function ConversationWorker({ item, onOpenTask }) {
  const [expanded, setExpanded] = useState(false)
  const viewport = useRef(null)
  const open = item.active || expanded
  const toolCount = item.children.filter((child) => child.type.startsWith('TOOL_')).length
  const summary = item.step.resultSummary
  const lastText = item.children.findLast((child) => child.type === 'CONTENT_DELTA')?.resultSummary
  const showResult = !item.active && summary && summary.trim() !== lastText?.trim()
  const Icon = item.active ? LoaderCircle : item.status === 'COMPLETED' ? CheckCircle2 : item.status === 'FAILED' ? CircleX : Ban

  useEffect(() => {
    const element = viewport.current
    if (!item.active || !element) return undefined
    const observer = new ResizeObserver(() => {
      element.scrollTop = element.scrollHeight
    })
    observer.observe(element.firstElementChild)
    return () => observer.disconnect()
  }, [item.active])

  return <section className="conversation-worker" data-status={item.active ? 'running' : item.status?.toLowerCase()}>
    <button type="button" className="conversation-worker-heading" aria-expanded={open} aria-disabled={item.active || undefined}
      onClick={() => { if (!item.active) setExpanded(!expanded) }}>
      <Icon size={14} className={item.active ? 'conversation-spinner' : undefined} aria-hidden="true" />
      <Bot size={14} aria-hidden="true" /><strong>{item.step.displayName || item.step.profileId || '协作 Agent'}</strong>
      {toolCount > 0 && <small>{toolCount} 步</small>}
      <span>{CREATIVE_STEP_STATUS_LABEL[item.status] || (item.active ? '运行中' : '已停止')}</span>
      {open ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
    </button>
    <div className="conversation-disclosure" data-open={open || undefined} inert={!open}>
      <div className="conversation-disclosure-inner">
        <div className="conversation-worker-scroll" ref={viewport}>
          <div className="conversation-timeline">
            <ConversationRows items={item.children} compact onOpenTask={onOpenTask} />
            {showResult && <ConversationMarkdown text={summary} compact />}
            {item.step.errorMessage && <p role="alert" className="conversation-worker-error">{item.step.errorMessage}</p>}
            {item.active && !item.children.length && <ConversationLoading />}
          </div>
        </div>
      </div>
    </div>
  </section>
}

function ConversationRows({ items, compact = false, onOpenTask }) {
  return items.map((item) => {
    switch (item.type) {
      case 'REASONING_DELTA': return <ConversationThought key={item.id} item={item} compact={compact} />
      case 'SUB_AGENT': return <ConversationWorker key={item.id} item={item} onOpenTask={onOpenTask} />
      case 'CONTENT_DELTA': return <ConversationMarkdown key={item.id} text={item.resultSummary} streaming={item.streaming} compact={compact} />
      default: return <ConversationTool key={item.id} item={item} onOpenTask={onOpenTask} />
    }
  })
}

/** Render live and persisted turns through one timeline with the same ordering and controls. */
export default function ConversationTimeline(props) {
  const { items, active } = buildConversationTimeline(props)
  return <div className="conversation-timeline">
    <ConversationRows items={items} onOpenTask={props.onOpenTask} />
    {active && !items.length && <ConversationLoading>{props.loadingText}</ConversationLoading>}
  </div>
}
