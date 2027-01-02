import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import {
  ArrowLeft,
  Bot,
  Folder,
  Hand,
  MessageSquare,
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
import { useQuery } from '@tanstack/react-query'
import { queryKeys } from '@/lib/queryClient'
import { CREATIVE_MESSAGE_ROLE, CREATIVE_PERMISSION } from '@/constants/creative'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { creativeTaskName, OPEN_CREATIVE_TASK } from './creativeTaskEvents'
import CreativeRunDetails, { ConversationTurnHistory } from './CreativeRunDetails'
import { ConversationLoading } from './ConversationTimeline'
import { ConversationUserTurn } from './ConversationTurns'
import ConversationViewport from './ConversationViewport'
import WorkspaceSelect from './WorkspaceSelect'
import ProjectTaskConversation from './ProjectTaskConversation'
import { useProjectTimeline } from './projectTaskTimeline'
import useCreativeTaskActivity from './useCreativeTaskActivity'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

const SELECTION_STORAGE_PREFIX = 'manga.creative.conversation.'
const APPROVAL_MODE = { ASK: 'ASK', ASSISTED: 'ASSISTED', FULL: 'FULL' } as const
const DEFAULT_APPROVAL_MODE = APPROVAL_MODE.FULL
const APPROVAL_OPTIONS = [
  { value: APPROVAL_MODE.ASK, label: '请求批准', icon: Hand, description: '保存章节、编辑资产或提交生成前始终询问' },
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
  const [taskProjectId, setTaskProjectId] = useState<number | null>(null)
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
  const { data: modelOptions = [], error: modelError } = useQuery({
    queryKey: queryKeys.aiProviders.assistantModels(token),
    queryFn: () => listAssistantModels(token),
    enabled: open && !!token,
  })
  const assistantModel = modelOptions.find(model => model.assistantDefault)
  const [modelChoice, setModelChoice] = useState('')
  const selectedModel = modelOptions.some(model => String(model.configId) === modelChoice) ? modelChoice : ''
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
  const dialogRef = useRef<HTMLElement>(null)
  const selectionKey = SELECTION_STORAGE_PREFIX + userId
  const hasBackgroundTasks = useCreativeTaskActivity(token, activityVersion)
  const conversation = conversations.find((item) => item.conversationId === conversationId)
  const linkedRun = linkedSnapshot?.runId === linkedRunId ? linkedSnapshot : null
  const timeline = useProjectTimeline(token, userId, taskProjectId, open)
  const projectChat = timeline.data?.pages[0]
  const focusedRun = taskProjectId
    ? projectChat?.activeRun || (pendingUserTurn?.runId ? activeRun : null)
    : linkedRunId ? linkedRun : activeRun
  const executing = Boolean(focusedRun && !CREATIVE_TERMINAL_STATUSES.has(focusedRun.status))
  const busy = submitting || executing || Boolean(taskProjectId ? timeline.isPending : linkedRunId && !linkedRun)

  const selectConversation = useCallback((id: string | null, boundProject: number | null = null) => {
    selectedRef.current = id
    pagingMessages.current = false
    historyVersion.current += 1
    lastReportedRunRef.current = null
    setConversationId(id)
    setTaskProjectId(boundProject)
    setInstruction('')
    setLinkedSnapshot(null)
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
      if (boundProject) sessionStorage.setItem(selectionKey + '.projectTasks', String(boundProject))
      else sessionStorage.removeItem(selectionKey + '.projectTasks')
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
    const target = Number(id)
    if (target !== taskProjectId) selectConversation(null, target)
    if (runId || target === taskProjectId) showOperation(runId ?? null)
  }, [selectConversation, showOperation, taskProjectId])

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
    return () => { scopeRef.current += 1 }
  }, [token, onOpened, open, refreshList])

  const routeProject = useRef(projectId)
  useEffect(() => {
    if (projectId && routeProject.current !== projectId && open) openProjectTasks(projectId)
    routeProject.current = projectId
  }, [projectId, open, openProjectTasks])

  const toggle = () => {
    if (!open && projectId && projectId !== taskProjectId) {
      openProjectTasks(projectId)
    } else if (!open && !projectId && !selectedRef.current && !linkedRunId && !taskProjectId) {
      try {
        const operation = sessionStorage.getItem(selectionKey + '.operation')
        const savedProject = sessionStorage.getItem(selectionKey + '.projectTasks')
        const saved = sessionStorage.getItem(selectionKey)
        if (savedProject) openProjectTasks(savedProject, operation)
        else {
          if (saved) selectConversation(saved)
          if (operation) showOperation(operation)
        }
      } catch { /* ignore */ }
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
    if (snapshot.conversation?.projectId) {
      openProjectTasks(snapshot.conversation.projectId)
      return
    }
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
  }, [token, openProjectTasks])

  useEffect(() => {
    if (!open || !conversationId) return
    setLoading(true)
    refreshHistory(conversationId)
      .catch((failure: Error) => { if (selectedRef.current === conversationId) setError(failure.message) })
      .finally(() => { if (selectedRef.current === conversationId) setLoading(false) })
  }, [conversationId, open, refreshHistory])

  const chooseWorkspace = (value: string | number) => {
    const next = Number(value) || null
    if (taskProjectId === next) return
    selectConversation(null, next)
  }

  useEffect(() => {
    if (taskProjectId && pendingUserTurn?.runId && projectChat?.items.some(item => item.runId === pendingUserTurn.runId)) {
      setPendingUserTurn(null)
      setActiveRun(null)
    }
  }, [taskProjectId, pendingUserTurn, projectChat])

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    const prompt = instruction.trim()
    if (!prompt || !token || busy || loading) return
    let version = historyVersion.current
    const selected = selectedRef.current
    setSubmitting(true); setError('')
    setPendingUserTurn({ conversationId: selected, runId: null, content: prompt })
    try {
      const autoApplyChanges = Boolean(taskProjectId) && approvalMode !== APPROVAL_MODE.ASK
      const run = await createConversationRun(token, {
        requestId: globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`,
        instruction: prompt,
        projectId: taskProjectId,
        conversationId: taskProjectId ? projectChat?.conversationId : conversationId,
        modelConfigId: selectedModel ? Number(selectedModel) : null,
        permissionPolicy: taskProjectId ? CREATIVE_PERMISSION.PROPOSE_CHANGES : CREATIVE_PERMISSION.READ_ONLY,
        autoApplyChanges,
        autoApproveRiskyChanges: autoApplyChanges && approvalMode === APPROVAL_MODE.FULL,
      })
      setActivityVersion((value) => value + 1)
      if (version !== historyVersion.current) return
      setInstruction('')
      setModelChoice('')
      if (!taskProjectId && selected !== run.conversationId) {
        selectConversation(run.conversationId)
        version = historyVersion.current
      }
      setPendingUserTurn({ conversationId: run.conversationId, runId: run.runId, content: prompt })
      if (!taskProjectId) showOperation(null)
      if (!taskProjectId) setLastRunId(run.runId)
      setActiveRun(run)
      setApprovalMode(DEFAULT_APPROVAL_MODE)
      if (taskProjectId) void timeline.refetch()
      else await Promise.all([refreshHistory(run.conversationId), refreshList()])
    } catch (failure) {
      if (version === historyVersion.current) {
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

  const refreshTimeline = timeline.refetch
  const handleRunRetried = useCallback((nextRun: any) => {
    if (!nextRun?.runId) return
    setActivityVersion((value) => value + 1)
    setError('')
    if (linkedRunId || taskProjectId) {
      if (taskProjectId) void refreshTimeline()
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
  }, [linkedRunId, taskProjectId, showOperation, refreshHistory, refreshList, refreshTimeline])

  const detailRunId = taskProjectId ? null : linkedRunId || activeRun?.runId || lastRunId || messages.at(-1)?.runId
  const taskView = Boolean(!taskProjectId && linkedRunId)
  const showConversation = !taskProjectId && !taskView
  const assistantFallback = messages
    .filter((message) => message.runId === detailRunId && message.role === CREATIVE_MESSAGE_ROLE.ASSISTANT)
    .map((message) => message.content)
    .filter(Boolean)
    .join('\n\n')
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

  const availableProjects = new Map<number, string>(projects.map(project => [Number(project.id), project.name]))
  for (const item of conversations) {
    const id = Number(item.projectId)
    if (id && !availableProjects.has(id)) availableProjects.set(id, '项目 #' + id)
  }
  if (taskProjectId && !availableProjects.has(taskProjectId)) {
    availableProjects.set(taskProjectId, '项目 #' + taskProjectId)
  }
  const workspaceOptions = [
    { value: '', label: '未绑定项目', icon: MessageSquare },
    ...[...availableProjects].map(([id, name]) => ({ value: String(id), label: name, icon: Folder })),
  ]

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
              <div className="flex min-w-0 items-center gap-3">
                <span className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-xl border border-white/[0.12] bg-[#1a1a1f] text-zinc-100">
                  <Bot size={18} />
                </span>
                <div className="min-w-0">
                  <h1 id="task-center-title" className="text-sm font-semibold text-zinc-50">项目管理助手</h1>
                  <small className="block truncate text-[11px] text-zinc-400">
                    {taskView
                      ? (linkedRun ? creativeTaskName(linkedRun) : '项目任务')
                      : taskProjectId
                        ? availableProjects.get(taskProjectId) + ' · 项目任务'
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
                  projects={availableProjects}
                  conversations={conversations.filter(item => !item.projectId)}
                  taskProjectId={taskProjectId}
                  conversationId={conversationId}
                  disabled={submitting}
                  onProjectTasks={openProjectTasks}
                  onSelect={selectConversation}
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
                {taskView && conversationId && (
                  <div className="shrink-0 border-b border-white/[0.07] px-4 py-2">
                    <Button variant="secondary" size="sm" onClick={() => showOperation(null)}>
                      <ArrowLeft size={14} />
                      <span>返回当前轮</span>
                    </Button>
                  </div>
                )}

                <ConversationViewport enabled conversationKey={taskProjectId ? 'project-' + taskProjectId + '-' + activityVersion : linkedRunId || conversationId}>
                  {taskProjectId && (
                    <ProjectTaskConversation
                      key={taskProjectId}
                      projectId={taskProjectId}
                      accessToken={token}
                      timeline={timeline}
                      selectedRunId={linkedRunId}
                      pending={pendingUserTurn}
                      onSelect={showOperation}
                      onRetried={handleRunRetried}
                      onRegenerate={setInstruction}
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

                {!taskView && (
                  <form onSubmit={submit} className="@container shrink-0 border-t border-white/[0.08] bg-[#111114] p-3">
                    <div className="space-y-2 rounded-xl border border-white/[0.1] bg-[#16161a] p-2.5 focus-within:border-white/25">
                      <textarea
                        aria-label="创作需求"
                        value={instruction}
                        onChange={(event) => setInstruction(event.target.value)}
                        rows={2}
                        maxLength={12000}
                        onKeyDown={(event) => {
                          if (event.key !== 'Enter' || event.shiftKey || event.nativeEvent.isComposing || event.keyCode === 229) return
                          event.preventDefault()
                          if (!busy && !loading && instruction.trim()) event.currentTarget.form?.requestSubmit()
                        }}
                        placeholder={taskProjectId ? '输入本项目的创作需求…' : '随心输入'}
                        className="w-full resize-none border-0 bg-transparent p-1 text-[13px] text-zinc-100 placeholder:text-zinc-500 focus:outline-none"
                      />
                      <div className="grid grid-cols-2 items-center gap-2 border-t border-white/[0.06] pt-2 @min-[600px]:grid-cols-[minmax(0,1fr)_minmax(0,1fr)_minmax(0,1.5fr)]">
                        <div className="min-w-0">
                          <WorkspaceSelect
                            label="当前项目"
                            value={String(taskProjectId ?? '')}
                            options={workspaceOptions}
                            onChange={chooseWorkspace}
                            disabled={submitting}
                          />
                        </div>
                        <div className="min-w-0">
                          <WorkspaceSelect
                            label="审批方式"
                            disabled={busy || loading || !taskProjectId}
                            value={approvalMode}
                            onChange={(val) => setApprovalMode(String(val))}
                            options={APPROVAL_OPTIONS}
                          />
                        </div>
                        <div className="col-span-full flex min-w-0 items-center justify-end gap-2 @min-[600px]:col-span-1">
                          <div className="min-w-0 flex-1">
                            <WorkspaceSelect
                              label="对话模型"
                              disabled={busy || loading}
                              value={selectedModel}
                              onChange={(val) => setModelChoice(String(val))}
                              options={[
                                { value: '', label: assistantModel ? '跟随设置 · ' + assistantModel.model : '跟随 Agent 设置' },
                                ...modelOptions.map((model) => ({
                                  value: String(model.configId),
                                  label: model.model,
                                  description: model.name + ' · 仅本次使用',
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

                {(error || modelError) && (
                  <div role="alert" className="mx-3 mb-3 rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
                    {error || modelError?.message}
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
  projects, conversations, taskProjectId, conversationId, disabled, onSelect, onProjectTasks,
}: {
  projects: Map<number, string>
  conversations: Array<{ conversationId: string; title: string }>
  taskProjectId: number | null
  conversationId: string | null
  disabled: boolean
  onSelect: (id: string | null) => void
  onProjectTasks: (id: number) => void
}) {
  const itemClass = (selected: boolean) => cn(
    'flex w-full cursor-pointer items-center gap-2 rounded-lg px-2.5 py-2 text-left text-xs',
    selected ? 'bg-white/[0.11] font-medium text-white' : 'text-zinc-400 hover:bg-white/[0.04] hover:text-zinc-100',
  )
  return (
    <div className="space-y-4">
      <section className="space-y-1">
        <h2 className="mb-2 px-1 text-xs font-medium text-zinc-400">项目任务</h2>
        {[...projects].map(([id, name]) => (
          <button key={id} type="button" disabled={disabled} onClick={() => onProjectTasks(id)}
            aria-label={name + ' · 项目任务'} aria-current={id === taskProjectId || undefined}
            className={itemClass(id === taskProjectId)}>
            <Folder size={14} className="shrink-0" />
            <span className="truncate">{name}</span>
          </button>
        ))}
        {!projects.size && <p className="px-1 text-xs text-zinc-500">暂无项目</p>}
      </section>
      <section className="space-y-1 border-t border-white/[0.07] pt-3">
        <div className="flex items-center justify-between pl-1">
          <h2 className="text-xs font-medium text-zinc-400">未绑定项目</h2>
          <Button variant="ghost" size="icon" aria-label="新建会话" title="新建会话" className="h-7 w-7"
            disabled={disabled} onClick={() => onSelect(null)}>
            <SquarePen size={14} />
          </Button>
        </div>
        {conversations.map(item => (
          <button key={item.conversationId} type="button" disabled={disabled} onClick={() => onSelect(item.conversationId)}
            aria-current={conversationId === item.conversationId || undefined} className={itemClass(conversationId === item.conversationId)}>
            <MessageSquare size={13} className="shrink-0" />
            <span className="truncate">{item.title}</span>
          </button>
        ))}
      </section>
    </div>
  )
}
