import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import {
  ArrowLeft,
  Bot,
  ChevronDown,
  ChevronRight,
  Folder,
  Hand,
  ListTodo,
  MessageSquare,
  Plus,
  Send,
  ShieldAlert,
  ShieldCheck,
  Square,
  SquarePen,
  X,
} from 'lucide-react'
import { cancelCreativeRun, createConversationRun } from '@/api/creativeRunApi'
import { getCreativeConversationHistory, listCreativeConversations } from '@/api/creativeConversationApi'
import { listAssistantModels } from '@/api/agentProfileApi'
import { CREATIVE_MESSAGE_ROLE, CREATIVE_PERMISSION } from '@/constants/creative'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { creativeTaskName, OPEN_CREATIVE_TASK } from './creativeTaskEvents'
import CreativeRunDetails, { ConversationTurnHistory } from './CreativeRunDetails'
import { ConversationLoading } from './ConversationTimeline'
import { ConversationUserTurn } from './ConversationTurns'
import ConversationViewport from './ConversationViewport'
import WorkspaceSelect from './WorkspaceSelect'
import ProjectTaskConversation from './ProjectTaskConversation'
import useCreativeTaskActivity from './useCreativeTaskActivity'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

const SELECTION_STORAGE_PREFIX = 'manga.creative.conversation.'
const APPROVAL_MODE = { ASK: 'ASK', ASSISTED: 'ASSISTED', FULL: 'FULL' } as const
const DEFAULT_APPROVAL_MODE = APPROVAL_MODE.FULL
const APPROVAL_OPTIONS = [
  { value: APPROVAL_MODE.ASK, label: '请求批准', icon: Hand, description: '保存章节、分镜或提交生成前始终询问' },
  { value: APPROVAL_MODE.ASSISTED, label: '帮我批准', icon: ShieldCheck, description: '新增内容自动应用，覆盖章节或媒体生成时询问' },
  {
    value: APPROVAL_MODE.FULL,
    label: '完全访问权限',
    icon: ShieldAlert,
    danger: true,
    description: '自动应用项目提案并提交媒体生成。删除、可见范围变更、采用生成图和修订仍需确认',
  },
]

interface MangaAssistantProps {
  accessToken?: string | null
  userId?: number | string
  projectId?: number | null
  projects?: any[]
  onOpened?: () => void | Promise<unknown>
}

/** 项目管理助手按项目组织会话，执行详情、审批与产物都在同一对话框里（Obsidian 纯黑浮窗）。 */
export default function MangaAssistant({
  accessToken,
  userId,
  projectId,
  projects = [],
  onOpened,
}: MangaAssistantProps) {
  const token = accessToken ?? ''
  const [open, setOpen] = useState(false)
  const [instruction, setInstruction] = useState('')
  const [conversations, setConversations] = useState<any[]>([])
  const [hasMore, setHasMore] = useState(false)
  const [conversationId, setConversationId] = useState<string | null>(null)
  const [workspace, setWorkspace] = useState<number | null | undefined>(undefined)
  const [taskProjectId, setTaskProjectId] = useState<number | string | null>(null)
  const [activityVersion, setActivityVersion] = useState(0)
  const [lastRunId, setLastRunId] = useState<string | null>(null)
  const [linkedRunId, setLinkedRunId] = useState<string | null>(null)
  const [linkedSnapshot, setLinkedSnapshot] = useState<any>(null)
  const [messages, setMessages] = useState<any[]>([])
  const [nextBeforeId, setNextBeforeId] = useState<number | null>(null)
  const [activeRun, setActiveRun] = useState<any>(null)
  const [submitting, setSubmitting] = useState(false)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [modelOptions, setModelOptions] = useState<any[]>([])
  const [selectedModel, setSelectedModel] = useState('')
  const [approvalMode, setApprovalMode] = useState<string>(DEFAULT_APPROVAL_MODE)
  const [stopRequested, setStopRequested] = useState<string | null>(null)
  const [pendingUserTurn, setPendingUserTurn] = useState<{
    conversationId: string | null
    runId: string | null
    content: string
  } | null>(null)

  const selectedRef = useRef<string | null>(null)
  const pagingMessages = useRef(false)
  const scopeRef = useRef(0)
  const historyVersion = useRef(0)
  const lastReportedRunRef = useRef<string | null>(null)
  const modelLoadedTokenRef = useRef('')
  const dialogRef = useRef<HTMLElement>(null)
  const selectionKey = SELECTION_STORAGE_PREFIX + userId
  const hasBackgroundTasks = useCreativeTaskActivity(token, activityVersion)
  const conversation = conversations.find((item) => item.conversationId === conversationId)
  const linkedRun = linkedSnapshot?.runId === linkedRunId ? linkedSnapshot : null
  const workspaceId = linkedRun
    ? linkedRun.projectId
    : conversation
      ? conversation.projectId
      : workspace === undefined ? projectId : workspace
  const focusedRun = linkedRunId ? linkedRun : activeRun
  const executing = Boolean(focusedRun && !CREATIVE_TERMINAL_STATUSES.has(focusedRun.status))
  const busy = submitting || executing || Boolean(linkedRunId && !linkedRun)

  const selectConversation = useCallback((id: string | null, boundProject?: number | null) => {
    selectedRef.current = id
    pagingMessages.current = false
    historyVersion.current += 1
    lastReportedRunRef.current = null
    setConversationId(id)
    setTaskProjectId(null)
    if (boundProject !== undefined) setWorkspace(boundProject)
    setLinkedRunId(null)
    setLastRunId(null)
    setMessages([])
    setActiveRun(null)
    setPendingUserTurn(null)
    setNextBeforeId(null)
    setApprovalMode(DEFAULT_APPROVAL_MODE)
    setLoading(false)
    setError('')
    try {
      sessionStorage.removeItem(`${selectionKey}.operation`)
      sessionStorage.removeItem(`${selectionKey}.projectTasks`)
      if (id) sessionStorage.setItem(selectionKey, id)
      else sessionStorage.removeItem(selectionKey)
    } catch { /* ignore */ }
  }, [selectionKey])

  const showOperation = useCallback((id: string | null) => {
    setLinkedRunId(id)
    try {
      if (id) sessionStorage.setItem(`${selectionKey}.operation`, id)
      else sessionStorage.removeItem(`${selectionKey}.operation`)
    } catch { /* ignore */ }
  }, [selectionKey])

  const openProjectTasks = useCallback((id: number | string, runId?: string | null) => {
    selectConversation(null, Number(id))
    setTaskProjectId(id)
    try { sessionStorage.setItem(`${selectionKey}.projectTasks`, String(id)) } catch { /* ignore */ }
    if (runId) showOperation(runId)
  }, [selectConversation, selectionKey, showOperation])

  useEffect(() => {
    const show = (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (detail?.projectId != null) openProjectTasks(detail.projectId, detail.runId)
      else {
        selectConversation(null)
        if (detail?.runId) showOperation(detail.runId)
      }
      setOpen(true)
    }
    window.addEventListener(OPEN_CREATIVE_TASK, show)
    return () => window.removeEventListener(OPEN_CREATIVE_TASK, show)
  }, [openProjectTasks, selectConversation, showOperation])

  const refreshList = useCallback(async (beforeId?: number) => {
    const scope = scopeRef.current
    const page: any[] = await listCreativeConversations(token, null, beforeId)
    if (scope !== scopeRef.current) return
    setConversations((current) => [...new Map([...current, ...page].map((item) => [item.conversationId, item])).values()]
      .sort((left, right) => right.id - left.id))
    setHasMore(page.length > 0)
  }, [token])

  useEffect(() => {
    if (!open || !token) return undefined
    const scope = ++scopeRef.current
    void onOpened?.()
    void refreshList().catch((failure: Error) => { if (scope === scopeRef.current) setError(failure.message) })
    if (modelLoadedTokenRef.current !== token) {
      void listAssistantModels(token).then((items: any[]) => {
        if (scope !== scopeRef.current) return
        modelLoadedTokenRef.current = token
        setModelOptions(items)
        setSelectedModel((value) => (items.some((model) => String(model.configId) === value) ? value : ''))
      }).catch((failure: Error) => { if (scope === scopeRef.current) setError(failure.message) })
    }
    return () => { scopeRef.current += 1 }
  }, [token, onOpened, open, refreshList])

  const toggle = () => {
    if (!open && !selectedRef.current && !linkedRunId && workspace === undefined) {
      let restored = false
      try {
        const operation = sessionStorage.getItem(`${selectionKey}.operation`)
        const savedProject = sessionStorage.getItem(`${selectionKey}.projectTasks`)
        const saved = sessionStorage.getItem(selectionKey)
        if (savedProject) openProjectTasks(savedProject, operation)
        else {
          if (saved) selectConversation(saved)
          if (operation) showOperation(operation)
        }
        restored = Boolean(savedProject || saved || operation)
      } catch { /* ignore */ }
      if (!restored && projectId) openProjectTasks(projectId)
    }
    setOpen(!open)
  }

  useEffect(() => {
    if (!open) return undefined
    const previous = document.activeElement as HTMLElement | null
    const dialog = dialogRef.current
    dialog?.focus()
    const keydown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpen(false)
      if (event.key !== 'Tab' || !dialog) return
      const targets = [...dialog.querySelectorAll<HTMLElement>('button:not(:disabled):not([tabindex="-1"]),textarea:not(:disabled),a[href],summary')]
        .filter((item) => item.getClientRects().length)
      const first = targets[0]
      const last = targets.at(-1)
      if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus() }
      else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus() }
    }
    document.addEventListener('keydown', keydown)
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => {
      document.removeEventListener('keydown', keydown)
      document.body.style.overflow = overflow
      previous?.focus()
    }
  }, [open])

  const refreshHistory = useCallback(async (id: string, beforeId?: number) => {
    const version = historyVersion.current
    const snapshot = await getCreativeConversationHistory(token, id, beforeId)
    if (selectedRef.current !== id || version !== historyVersion.current) return
    setMessages((current) => [...new Map([...current, ...snapshot.messages].map((item) => [item.projectionKey, item])).values()]
      .sort((left, right) => left.id - right.id))
    setPendingUserTurn((current) => {
      if (!current?.runId) return current
      const projected = snapshot.messages.some(
        (item: any) => item.role === CREATIVE_MESSAGE_ROLE.USER && item.runId === current.runId,
      )
      return projected ? null : current
    })
    if (beforeId) {
      pagingMessages.current = true
      setNextBeforeId(snapshot.nextBeforeId)
    } else {
      if (!pagingMessages.current) setNextBeforeId(snapshot.nextBeforeId)
      setActiveRun(snapshot.activeRun)
      setConversations((current) => [snapshot.conversation, ...current.filter((item) => item.conversationId !== id)])
    }
  }, [token])

  useEffect(() => {
    if (!open || !conversationId) return
    setLoading(true)
    refreshHistory(conversationId)
      .catch((failure: Error) => { if (selectedRef.current === conversationId) setError(failure.message) })
      .finally(() => { if (selectedRef.current === conversationId) setLoading(false) })
  }, [conversationId, open, refreshHistory])

  const newConversation = (boundProject: number | null) => {
    selectConversation(null, boundProject)
    setInstruction('')
    setLoading(false)
  }

  const chooseWorkspace = (value: string | number) => {
    const next = String(value)
    if (String(workspaceId ?? '') === next) return
    newConversation(next ? Number(next) : null)
  }

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    const prompt = instruction.trim()
    if (!prompt || !token || busy || loading) return
    const scope = scopeRef.current
    const selected = selectedRef.current
    setSubmitting(true); setError('')
    setPendingUserTurn({ conversationId: selected, runId: null, content: prompt })
    try {
      const autoApplyChanges = Boolean(workspaceId) && approvalMode !== APPROVAL_MODE.ASK
      const run = await createConversationRun(token, {
        requestId: globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`,
        instruction: prompt,
        projectId: workspaceId,
        conversationId,
        modelConfigId: selectedModel ? Number(selectedModel) : null,
        permissionPolicy: workspaceId ? CREATIVE_PERMISSION.PROPOSE_CHANGES : CREATIVE_PERMISSION.READ_ONLY,
        autoApplyChanges,
        autoApproveRiskyChanges: autoApplyChanges && approvalMode === APPROVAL_MODE.FULL,
      })
      setActivityVersion((value) => value + 1)
      if (scope !== scopeRef.current || selected !== selectedRef.current) return
      setInstruction('')
      if (selected !== run.conversationId) selectConversation(run.conversationId, run.projectId)
      setPendingUserTurn({ conversationId: run.conversationId, runId: run.runId, content: prompt })
      setLinkedRunId(null)
      try { sessionStorage.removeItem(`${selectionKey}.operation`) } catch { /* ignore */ }
      setLastRunId(run.runId)
      setActiveRun(run)
      setApprovalMode(DEFAULT_APPROVAL_MODE)
      await Promise.all([refreshHistory(run.conversationId), refreshList()])
    } catch (failure) {
      if (scope === scopeRef.current) {
        setPendingUserTurn(null)
        setError(failure instanceof Error ? failure.message : String(failure))
      }
    } finally {
      setSubmitting(false)
    }
  }

  const stop = async () => {
    if (!executing || stopRequested === focusedRun.runId) return
    setStopRequested(focusedRun.runId); setError('')
    try { await cancelCreativeRun(token, focusedRun.runId) }
    catch (failure) { setError(failure instanceof Error ? failure.message : String(failure)); setStopRequested(null) }
  }

  const handleRunRetried = useCallback((nextRun: any) => {
    if (!nextRun?.runId) return
    setActivityVersion((value) => value + 1)
    setError('')
    if (linkedRunId || taskProjectId) {
      showOperation(nextRun.runId)
      return
    }
    const targetConversationId = nextRun.conversationId || selectedRef.current
    if (targetConversationId) {
      lastReportedRunRef.current = null
      setLinkedRunId(null)
      setLastRunId(nextRun.runId)
      setActiveRun(nextRun)
      void Promise.all([refreshHistory(targetConversationId), refreshList()]).catch((failure: Error) => {
        if (selectedRef.current === targetConversationId) setError(failure.message)
      })
      return
    }
    showOperation(nextRun.runId)
  }, [linkedRunId, taskProjectId, showOperation, refreshHistory, refreshList])

  const detailRunId = linkedRunId || activeRun?.runId || lastRunId || messages.at(-1)?.runId
  const taskView = Boolean(linkedRunId)
  const showConversation = !taskProjectId && !taskView
  const assistantFallback = messages
    .filter((message) => message.runId === detailRunId && message.role === CREATIVE_MESSAGE_ROLE.ASSISTANT)
    .map((message) => message.content)
    .filter(Boolean)
    .join('\n\n')
  const originalInstruction = messages.find(
    (message) => message.runId === detailRunId && message.role === CREATIVE_MESSAGE_ROLE.USER,
  )?.content || (pendingUserTurn?.runId === detailRunId ? pendingUserTurn?.content : undefined)
  const pendingUserVisible = Boolean(
    showConversation
      && pendingUserTurn
      && (pendingUserTurn.conversationId ?? null) === (conversationId ?? null)
      && (!pendingUserTurn.runId
        || !messages.some(
          (message) => message.role === CREATIVE_MESSAGE_ROLE.USER && message.runId === pendingUserTurn.runId,
        )),
  )
  const pendingUserBeforeDetail = Boolean(pendingUserVisible && pendingUserTurn?.runId && pendingUserTurn.runId === detailRunId)
  const pendingUserAtBottom = Boolean(pendingUserVisible && !pendingUserBeforeDetail)

  const workspaceOptions = [
    { value: '', label: '绑定项目', icon: Folder },
    ...projects.map((project) => ({ value: String(project.id), label: project.name, icon: Folder })),
  ]
  if (workspaceId && !workspaceOptions.some((option) => option.value === String(workspaceId))) {
    workspaceOptions.push({ value: String(workspaceId), label: `项目 #${workspaceId}`, icon: Folder })
  }

  const stopping = executing && (stopRequested === focusedRun.runId || focusedRun.status === 'CANCEL_REQUESTED')
  if (!token) return null

  return (
    <aside className={cn('manga-assistant', open && 'open')}>
      <button
        type="button"
        data-running={hasBackgroundTasks || undefined}
        onClick={toggle}
        aria-expanded={open}
        aria-label={hasBackgroundTasks ? '打开项目管理助手，有后台任务运行中' : '打开项目管理助手'}
        className={cn(
          'assistant-toggle fixed bottom-5 right-5 z-50 inline-flex h-12 w-12 cursor-pointer items-center justify-center rounded-full border shadow-[0_12px_36px_rgba(0,0,0,0.65)] transition-all duration-150 hover:scale-105 active:scale-95',
          hasBackgroundTasks
            ? 'border-emerald-400/60 bg-white text-zinc-950 ring-4 ring-emerald-400/20'
            : 'border-white/[0.16] bg-[#16161a] text-zinc-100 hover:border-white/30 hover:bg-[#1f1f25]',
        )}
      >
        {hasBackgroundTasks && !open && (
          <>
            <span
              aria-hidden="true"
              className="pointer-events-none absolute -inset-1 rounded-full border border-emerald-400/45 animate-ping [animation-duration:2s]"
            />
            <span
              aria-hidden="true"
              className="pointer-events-none absolute -inset-[3px] rounded-full border-2 border-transparent border-t-emerald-400 border-r-emerald-400/50 animate-spin [animation-duration:1.4s]"
            />
            <span
              aria-hidden="true"
              className="pointer-events-none absolute -right-0.5 -top-0.5 flex h-3 w-3 items-center justify-center"
            >
              <span className="absolute inline-flex h-full w-full rounded-full bg-emerald-400 opacity-75 animate-ping" />
              <span className="relative inline-flex h-2 w-2 rounded-full bg-emerald-400 ring-2 ring-[#09090b]" />
            </span>
          </>
        )}
        {open ? <X size={19} /> : <Bot size={21} className={cn(hasBackgroundTasks && 'animate-pulse')} />}
      </button>

      {open && (
        <div
          onMouseDown={(event) => { if (event.target === event.currentTarget) setOpen(false) }}
          className="fixed inset-0 z-[110] flex items-center justify-center bg-black/75 p-2 backdrop-blur-sm sm:p-4 animate-studio-overlay"
        >
          <section
            ref={dialogRef}
            role="dialog"
            aria-modal="true"
            aria-labelledby="task-center-title"
            tabIndex={-1}
            className="task-center flex h-[min(92dvh,860px)] w-full max-w-[1160px] flex-col overflow-hidden rounded-2xl border border-white/[0.11] bg-[#0e0e11] text-zinc-100 shadow-[0_30px_100px_rgba(0,0,0,0.85)] focus:outline-none animate-studio-fade"
          >
            <header className="flex shrink-0 items-center justify-between gap-3 border-b border-white/[0.08] bg-[#111114] px-4 py-3">
              <div className="flex items-center gap-3">
                <span className="inline-flex h-9 w-9 items-center justify-center rounded-xl border border-white/[0.12] bg-[#1a1a1f] text-zinc-100">
                  <Bot size={18} />
                </span>
                <div>
                  <h1 id="task-center-title" className="text-sm font-semibold text-zinc-50">项目管理助手</h1>
                  <small className="block text-[11px] text-zinc-400">
                    {taskView
                      ? (linkedRun ? creativeTaskName(linkedRun) : '项目任务')
                      : taskProjectId
                        ? '项目任务'
                        : conversation?.title || '新会话'}
                  </small>
                </div>
              </div>
              <Button variant="ghost" size="icon" aria-label="关闭助手" onClick={() => setOpen(false)}>
                <X size={18} />
              </Button>
            </header>

            <div className="grid min-h-0 flex-1 grid-cols-1 md:grid-cols-[248px_minmax(0,1fr)]">
              <nav
                aria-label="项目会话"
                className="hidden min-h-0 flex-col gap-2 overflow-y-auto border-r border-white/[0.07] bg-[#0b0b0d] p-3 md:flex"
              >
                <ProjectConversationDirectory
                  projects={projects}
                  conversations={conversations}
                  workspaceId={workspaceId}
                  taskProjectId={taskProjectId}
                  onProjectTasks={openProjectTasks}
                  conversationId={conversationId}
                  disabled={submitting}
                  onNew={newConversation}
                  onSelect={(item) => selectConversation(item.conversationId, item.projectId)}
                />
                {hasMore && (
                  <Button
                    variant="ghost"
                    size="sm"
                    disabled={loading || !conversations.length}
                    onClick={() => {
                      const oldest = Math.min(...conversations.map((item) => item.id))
                      setLoading(true)
                      void refreshList(oldest).catch((f: Error) => setError(f.message)).finally(() => setLoading(false))
                    }}
                  >
                    加载更早会话
                  </Button>
                )}
              </nav>

              <main className="flex min-h-0 min-w-0 flex-col bg-[#0e0e11]">
                {taskView && (taskProjectId || conversationId) && (
                  <div className="shrink-0 border-b border-white/[0.07] px-4 py-2">
                    <Button variant="secondary" size="sm" onClick={() => showOperation(null)}>
                      <ArrowLeft size={14} />
                      <span>{taskProjectId ? '返回项目任务' : '返回当前轮'}</span>
                    </Button>
                  </div>
                )}

                <ConversationViewport enabled={showConversation || taskView} conversationKey={linkedRunId || conversationId}>
                  {taskProjectId && !linkedRunId && (
                    <ProjectTaskConversation
                      key={taskProjectId}
                      accessToken={token}
                      projectId={taskProjectId}
                      onSelect={showOperation}
                      onRetried={handleRunRetried}
                    />
                  )}

                  {showConversation && nextBeforeId && (
                    <Button
                      variant="ghost"
                      size="sm"
                      disabled={loading}
                      onClick={() => {
                        setLoading(true)
                        void refreshHistory(conversationId!, nextBeforeId)
                          .catch((f: Error) => setError(f.message))
                          .finally(() => setLoading(false))
                      }}
                    >
                      加载更早消息
                    </Button>
                  )}

                  {showConversation && !messages.length && !detailRunId && !pendingUserVisible && (
                    <div className="flex flex-col items-center justify-center gap-2.5 py-20 text-center">
                      <span className="inline-flex h-12 w-12 items-center justify-center rounded-2xl border border-white/[0.1] bg-[#16161a] text-zinc-200">
                        <Bot size={24} />
                      </span>
                      <h2 className="text-base font-semibold text-zinc-100">今天要创作什么？</h2>
                      <p className="text-xs text-zinc-400">
                        {loading ? '正在恢复会话…' : '选择项目后，可以直接在这里创作。'}
                      </p>
                    </div>
                  )}

                  {showConversation && messages
                    .filter((message) => message.role !== CREATIVE_MESSAGE_ROLE.TOOL
                      && (message.role !== CREATIVE_MESSAGE_ROLE.ASSISTANT || message.runId !== detailRunId))
                    .map((message) => {
                      if (message.role !== CREATIVE_MESSAGE_ROLE.ASSISTANT) {
                        return <ConversationUserTurn key={message.projectionKey} text={message.content} />
                      }
                      return (
                        <ConversationTurnHistory
                          key={message.projectionKey}
                          accessToken={token}
                          runId={message.runId}
                          answer={message.content}
                          onOpenTask={showOperation}
                          onRetried={handleRunRetried}
                        />
                      )
                    })}

                  {pendingUserBeforeDetail && pendingUserTurn && (
                    <ConversationUserTurn key={`pending-user-${pendingUserTurn.runId}`} text={pendingUserTurn.content} />
                  )}

                  {detailRunId && (
                    <CreativeRunDetails
                      key={detailRunId}
                      accessToken={token}
                      runId={detailRunId}
                      assistantFallback={assistantFallback}
                      originalInstruction={originalInstruction}
                      conversationView={Boolean(conversationId) && showConversation}
                      taskView={taskView}
                      stopInComposer={showConversation}
                      onChanged={(run) => {
                        if (linkedRunId) setLinkedSnapshot(run)
                        else if (selectedRef.current === conversationId && conversationId) {
                          const isTerminal = CREATIVE_TERMINAL_STATUSES.has(run.status)
                          if (isTerminal) setLastRunId(run.runId)
                          setActiveRun(isTerminal ? null : run)
                          const signature = `${run.runId}:${run.status}`
                          if (lastReportedRunRef.current !== signature) {
                            const previous = lastReportedRunRef.current
                            lastReportedRunRef.current = signature
                            if (previous !== null || (isTerminal && !assistantFallback)) {
                              void refreshHistory(conversationId).catch((f: Error) => {
                                if (selectedRef.current === conversationId) setError(f.message)
                              })
                            }
                          }
                        }
                      }}
                      onRunChanged={showOperation}
                      onRetried={handleRunRetried}
                      onRegenerate={setInstruction}
                      onOpenTask={showOperation}
                    />
                  )}

                  {pendingUserAtBottom && pendingUserTurn && (
                    <>
                      <ConversationUserTurn key="pending-user-submitting" text={pendingUserTurn.content} />
                      <ConversationLoading>正在提交…</ConversationLoading>
                    </>
                  )}
                </ConversationViewport>

                {showConversation && (
                  <form onSubmit={submit} className="shrink-0 space-y-2 border-t border-white/[0.08] bg-[#111114] p-3">
                    <div className="w-52">
                      <WorkspaceSelect
                        label="绑定项目"
                        value={String(workspaceId ?? '')}
                        options={workspaceId
                          ? workspaceOptions.map((item) => (item.value ? item : { ...item, label: '解除项目绑定' }))
                          : workspaceOptions}
                        onChange={chooseWorkspace}
                        disabled={busy || loading}
                      />
                    </div>
                    <div className="space-y-2 rounded-xl border border-white/[0.1] bg-[#16161a] p-2.5 focus-within:border-white/25">
                      <textarea
                        aria-label="创作需求"
                        value={instruction}
                        onChange={(event) => setInstruction(event.target.value)}
                        rows={3}
                        maxLength={12000}
                        onKeyDown={(event) => {
                          if (event.key !== 'Enter' || event.shiftKey || event.nativeEvent.isComposing || event.keyCode === 229) return
                          event.preventDefault()
                          if (!busy && !loading && instruction.trim()) event.currentTarget.form?.requestSubmit()
                        }}
                        placeholder="随心输入"
                        className="w-full resize-none border-0 bg-transparent p-1 text-[13px] text-zinc-100 placeholder:text-zinc-500 focus:outline-none"
                      />
                      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/[0.06] pt-2">
                        <div className="w-44">
                          <WorkspaceSelect
                            label="审批方式"
                            disabled={busy || loading || !workspaceId}
                            value={approvalMode}
                            onChange={(val) => setApprovalMode(String(val))}
                            options={APPROVAL_OPTIONS}
                          />
                        </div>
                        <div className="flex items-center gap-2">
                          <div className="w-44">
                            <WorkspaceSelect
                              label="对话模型"
                              disabled={busy || loading}
                              value={selectedModel}
                              onChange={(val) => setSelectedModel(String(val))}
                              options={[
                                { value: '', label: '默认模型' },
                                ...modelOptions.map((model) => ({
                                  value: String(model.configId),
                                  label: model.model,
                                  description: model.name,
                                })),
                              ]}
                            />
                          </div>
                          {executing ? (
                            <Button size="sm" onClick={() => { void stop() }} disabled={stopping}>
                              <Square size={12} fill="currentColor" />
                              <span>{stopping ? '正在停止' : '停止'}</span>
                            </Button>
                          ) : (
                            <Button type="submit" size="sm" disabled={!instruction.trim() || busy || loading}>
                              <Send size={13} />
                              <span>{submitting ? '发送中' : '发送'}</span>
                            </Button>
                          )}
                        </div>
                      </div>
                    </div>
                  </form>
                )}

                {error && (
                  <div role="alert" className="mx-3 mb-3 rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
                    {error}
                  </div>
                )}
              </main>
            </div>
          </section>
        </div>
      )}
    </aside>
  )
}

function ProjectConversationDirectory({
  projects,
  conversations,
  workspaceId,
  taskProjectId,
  conversationId,
  disabled,
  onNew,
  onSelect,
  onProjectTasks,
}: {
  projects: any[]
  conversations: any[]
  workspaceId: any
  taskProjectId: any
  conversationId: string | null
  disabled: boolean
  onNew: (boundProject: number | null) => void
  onSelect: (item: any) => void
  onProjectTasks: (projectId: number | string) => void
}) {
  const [collapsed, setCollapsed] = useState<Record<string, boolean>>({})
  const groups = new Map<string, any>(projects.map((project) => [String(project.id), { ...project, conversations: [] }]))
  for (const conversation of conversations) {
    const key = String(conversation.projectId ?? '')
    if (!groups.has(key)) groups.set(key, { id: conversation.projectId, name: key ? `项目 #${key}` : '未绑定项目', conversations: [] })
    groups.get(key).conversations.push(conversation)
  }
  if (taskProjectId && !groups.has(String(taskProjectId))) {
    groups.set(String(taskProjectId), { id: taskProjectId, name: `项目 #${taskProjectId}`, conversations: [] })
  }

  return (
    <div className="space-y-2">
      <div className="flex items-center justify-between px-1">
        <strong className="text-xs font-semibold text-zinc-400">项目</strong>
        <Button
          variant="ghost"
          size="icon"
          aria-label="新建会话"
          title="新建会话"
          disabled={disabled}
          onClick={() => onNew(workspaceId ?? null)}
          className="h-7 w-7"
        >
          <SquarePen size={14} />
        </Button>
      </div>

      {[...groups].map(([id, group]) => {
        const visible = !collapsed[id]
        const selected = id === String(workspaceId ?? '')
        return (
          <section key={id} className="space-y-1">
            <div
              className={cn(
                'flex items-center gap-1 rounded-xl border px-2 py-1.5 text-xs transition-colors',
                selected
                  ? 'border-white/[0.14] bg-white/[0.06] text-zinc-100'
                  : 'border-transparent text-zinc-400 hover:bg-white/[0.04] hover:text-zinc-200',
              )}
            >
              <button
                type="button"
                aria-expanded={visible}
                onClick={() => setCollapsed((current) => ({ ...current, [id]: visible }))}
                className="flex min-w-0 flex-1 cursor-pointer items-center gap-1.5 text-left"
              >
                {visible ? <ChevronDown size={12} /> : <ChevronRight size={12} />}
                <Folder size={13} className="shrink-0" />
                <span className="truncate font-medium">{group.name}</span>
              </button>
              <button
                type="button"
                disabled={disabled}
                aria-label={`在${group.name}新建会话`}
                title="新建会话"
                onClick={() => {
                  setCollapsed((current) => ({ ...current, [id]: false }))
                  onNew(group.id ?? null)
                }}
                className="inline-flex h-6 w-6 shrink-0 cursor-pointer items-center justify-center rounded-md text-zinc-400 hover:bg-white/[0.08] hover:text-white"
              >
                <Plus size={14} />
              </button>
            </div>

            {visible && (
              <div className="space-y-0.5 pl-4">
                {group.id != null && (
                  <button
                    type="button"
                    disabled={disabled}
                    onClick={() => onProjectTasks(group.id)}
                    className={cn(
                      'flex w-full cursor-pointer items-center gap-2 rounded-lg px-2.5 py-1.5 text-left text-xs transition-colors',
                      String(taskProjectId) === id
                        ? 'bg-white/[0.11] font-medium text-white'
                        : 'text-zinc-400 hover:bg-white/[0.04] hover:text-zinc-100',
                    )}
                  >
                    <ListTodo size={13} className="shrink-0" />
                    <strong className="truncate font-medium">项目任务</strong>
                  </button>
                )}

                {group.conversations.map((item: any) => (
                  <button
                    key={item.conversationId}
                    type="button"
                    disabled={disabled}
                    onClick={() => onSelect(item)}
                    className={cn(
                      'flex w-full cursor-pointer items-center gap-2 rounded-lg px-2.5 py-1.5 text-left text-xs transition-colors',
                      conversationId === item.conversationId
                        ? 'bg-white/[0.11] font-medium text-white'
                        : 'text-zinc-400 hover:bg-white/[0.04] hover:text-zinc-100',
                    )}
                  >
                    <MessageSquare size={12} className="shrink-0 opacity-75" />
                    <strong className="truncate font-medium">{item.title}</strong>
                  </button>
                ))}

                {!group.conversations.length && (
                  <small className="block px-2.5 py-1 text-[11px] text-zinc-600">暂无聊天</small>
                )}
              </div>
            )}
          </section>
        )
      })}
    </div>
  )
}
