import { useState, type ReactNode } from 'react'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Brain, ChevronDown, Copy, FileText } from 'lucide-react'
import { getBoardOutputs, getProjectThoughts, type ProjectThought, type ProjectTurn } from '@/api/creativeConversationApi'
import { Button } from '@/components/ui/button'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { toast } from '@/stores/toastStore'
import { ConversationLoading } from './ConversationTimeline'
import { isProcessing, type TurnDetail } from './projectTaskTimeline'

interface ProjectRunDetailsProps {
  accessToken: string
  projectId: number
  turn: ProjectTurn
  expanded: TurnDetail[]
  children: (item: TurnDetail, thoughts: ReactNode) => ReactNode
}

/** 同一轮的多个章节共用一次读取。活动阶段结束时再读取一次，收起即停止轮询。 */
export default function ProjectRunDetails({ accessToken, projectId, turn, expanded, children }: ProjectRunDetailsProps) {
  const active = turn.stages.some(stage => isProcessing(stage.status))
  const query = useQuery({
    queryKey: ['projects', 'assistant-thoughts', projectId, turn.id, active],
    queryFn: ({ signal }) => getProjectThoughts(accessToken, projectId, turn.id, signal),
    enabled: expanded.some(item => item.stages.length > 0),
    placeholderData: keepPreviousData,
    refetchInterval: active ? 5000 : false,
    gcTime: 0,
  })

  return expanded.map(item => {
    if (!item.stages.length) return children(item, null)
    return children(item, (
      <>
        {(turn.kind === 'STORYBOARD' || turn.kind === 'DIRECTION') &&
          <BoardOutputViewer accessToken={accessToken} projectId={projectId} turn={turn} active={active} />}
        <section aria-label="模型思考" className="grid min-w-0 gap-2 rounded-xl bg-white/[0.03] p-3 text-xs text-zinc-400">
          <h4 className="flex items-center gap-1.5 font-medium text-zinc-200">
            <Brain size={14} aria-hidden="true" />模型思考
          </h4>
          {query.isPending && <ConversationLoading>正在读取…</ConversationLoading>}
          {query.isError && (
            <div role="alert" className="flex items-center gap-2">
              暂时无法读取模型思考
              <Button size="sm" variant="ghost" onClick={() => void query.refetch()}>重新读取</Button>
            </div>
          )}
          {query.data && <ThoughtViewer item={item} thoughts={query.data} />}
        </section>
      </>
    ))
  })
}

function BoardOutputViewer({ accessToken, projectId, turn, active }: Pick<ProjectRunDetailsProps, 'accessToken' | 'projectId' | 'turn'> & { active: boolean }) {
  const [open, setOpen] = useState(false)
  const [selected, setSelected] = useState<string>()
  const query = useQuery({
    queryKey: ['projects', 'assistant-outputs', projectId, turn.id, active],
    queryFn: ({ signal }) => getBoardOutputs(accessToken, projectId, turn.id, signal),
    enabled: open,
    refetchInterval: open && active ? 5000 : false,
    gcTime: 0,
  })
  const calls = query.data ?? []
  const current = calls[Number(selected)] ?? calls.at(-1)
  return (
    <section className="grid min-w-0 gap-2 rounded-xl bg-white/[0.03] p-3 text-xs text-zinc-400">
      <button type="button" className="flex cursor-pointer items-center gap-1.5 font-medium text-zinc-200"
        aria-expanded={open} onClick={() => setOpen(!open)}>
        <FileText size={14} />模型原始输出<ChevronDown size={13} className={open ? 'rotate-180' : ''} />
      </button>
      {open && (query.isPending ? <ConversationLoading>正在读取…</ConversationLoading>
        : query.isError ? <Button size="sm" variant="ghost" onClick={() => void query.refetch()}>读取失败，点击重试</Button>
        : !current ? <p>{active ? '等待模型返回正文…' : '本次任务没有可用的输出记录。'}</p>
        : <>
          <div className="flex min-w-0 items-center gap-2">
            {calls.length > 1 ? (
              <Select value={selected ?? String(calls.length - 1)} onValueChange={setSelected}>
                <SelectTrigger className="h-8 min-w-0 text-xs" aria-label="选择原始输出"><SelectValue /></SelectTrigger>
                <SelectContent className="max-w-[var(--radix-select-trigger-width)]">
                  {calls.map((call, i) => <SelectItem className="text-xs" key={i} value={String(i)}>{i + 1}. {call.label}</SelectItem>)}
                </SelectContent>
              </Select>
            ) : <span className="truncate">{current.label}</span>}
            <Button size="sm" variant="ghost" className="ml-auto shrink-0" onClick={async () => {
              try { await navigator.clipboard.writeText(current.content); toast.success('已复制原始输出') }
              catch { toast.error('无法写入剪贴板，请选中正文手动复制。') }
            }}><Copy size={13} />复制原文</Button>
          </div>
          <pre tabIndex={0} className="max-h-72 overflow-y-auto overscroll-contain rounded-lg bg-black/30 p-2.5 leading-5 whitespace-pre-wrap text-zinc-300 [overflow-wrap:anywhere]">{current.content}</pre>
        </>)}
    </section>
  )
}

function ThoughtViewer({ item, thoughts }: { item: TurnDetail; thoughts: ProjectThought[] }) {
  const [selected, setSelected] = useState<string>()
  const stages = new Map(item.stages.map(stage => [stage.id, stage]))
  const calls = thoughts.filter(call => stages.has(call.stageId))
  const current = calls.find(call => String(call.id) === selected) ?? calls.at(-1)
  if (!current) {
    return item.stages.some(stage => isProcessing(stage.status))
      ? <ConversationLoading>等待模型返回分析内容…</ConversationLoading>
      : <p>本次运行没有可展示的模型思考内容。</p>
  }
  const title = (call: ProjectThought) => [stages.get(call.stageId)?.agent, call.label].filter(Boolean).join(' · ')
  return (
    <>
      {calls.length > 1 ? (
        <Select value={String(current.id)} onValueChange={setSelected}>
          <SelectTrigger className="h-8 text-xs" aria-label="选择模型调用"><SelectValue /></SelectTrigger>
          <SelectContent className="max-w-[var(--radix-select-trigger-width)]">
            {calls.map((call, index) => (
              <SelectItem className="text-xs break-words" key={call.id} value={String(call.id)}>
                {index + 1}. {title(call)}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      ) : <p className="break-words">{title(current)}</p>}
      <div key={current.id} tabIndex={0}
        className="max-h-60 overflow-y-auto overscroll-contain pr-1 leading-5 whitespace-pre-wrap text-zinc-300 [overflow-wrap:anywhere]">
        {current.text}
      </div>
    </>
  )
}
