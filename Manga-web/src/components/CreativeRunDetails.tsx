import { useEffect, useRef, useState } from 'react'
import { Clock3, Square } from 'lucide-react'
import { cancelCreativeRun, createConversationRun, createManualRun } from '@/api/creativeRunApi'
import { getPromptDraft } from '@/api/promptDraftApi'
import { CHANGE_SET_KIND, CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { CREATIVE_OPERATION, CREATIVE_TRIGGER } from '@/constants/creative'
import { AGENT_PROFILE_LABEL, CREATIVE_STEP_STATUS_LABEL } from '@/constants/collaboration'
import { CHAPTER_EXTRACTION_STARTED, RUN_STATUS_LABEL, creativeTaskName } from './creativeTaskEvents'
import CreativeChangeSetPanel from './CreativeChangeSetPanel'
import GenerationJobsPanel from './GenerationJobsPanel'
import CreativeExecutionTimeline, { CreativeTaskEventLog } from './CreativeExecutionTimeline'
import ConversationTimeline, { ConversationLoading } from './ConversationTimeline'
import ConversationMarkdown from './ConversationMarkdown'
import { ConversationAssistantTurn } from './ConversationTurns'
import CreativeRepairPanel from './CreativeRepairPanel'
import useCreativeRunActivity from './useCreativeRunActivity'
import { imageProposalInstruction, imageRegenerationRequest, regenerationInstruction, shotImageRunRequest } from './changeSetPreview'
import { taskActionSequences } from './creativeTimeline'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'

interface ConversationTurnHistoryProps {
  accessToken: string
  runId: string
  answer?: string
  onOpenTask?: (runId: string) => void
}

/** 还原当前可见历史轮次的事件和正文，避免加载整段会话时并发拉取所有运行。 */
export function ConversationTurnHistory({ accessToken, runId, answer, onOpenTask }: ConversationTurnHistoryProps) {
  const [visible, setVisible] = useState(false)
  const marker = useRef<HTMLElement>(null)

  useEffect(() => {
    const element = marker.current
    if (!element) return undefined
    const observer = new IntersectionObserver(
      ([entry]) => {
        if (entry.isIntersecting) {
          setVisible(true)
          observer.disconnect()
        }
      },
      { root: element.closest('.task-center-scroll'), rootMargin: '240px 0px' },
    )
    observer.observe(element)
    return () => observer.disconnect()
  }, [])

  return (
    <ConversationAssistantTurn ref={marker}>
      {visible ? (
        <RestoredConversationTurn accessToken={accessToken} runId={runId} answer={answer} onOpenTask={onOpenTask} />
      ) : (
        <ConversationTimeline events={[]} persistedAnswer={answer} historyOnly />
      )}
    </ConversationAssistantTurn>
  )
}

function RestoredConversationTurn({ accessToken, runId, answer, onOpenTask }: ConversationTurnHistoryProps) {
  const { run, graph, events, error, refreshRef } = useCreativeRunActivity(accessToken, runId, { historyOnly: true })
  return (
    <div className="space-y-3">
      <ConversationTimeline events={events} graph={graph} run={run} persistedAnswer={answer} onOpenTask={onOpenTask} historyOnly />
      <CreativeChangeSetPanel accessToken={accessToken} runId={runId} onOpenTask={onOpenTask} historyOnly />
      {run?.errorMessage && <p role="alert" className="text-xs text-red-300">{run.errorMessage}</p>}
      {error && (
        <p role="alert" className="flex items-center gap-2 rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
          <span>{error}</span>
          <button
            type="button"
            onClick={() => { void refreshRef.current?.() }}
            className="cursor-pointer underline underline-offset-4 hover:text-white"
          >
            重试读取
          </button>
        </p>
      )}
    </div>
  )
}

function PromptDraftTaskResult({ accessToken, projectId, runId }: { accessToken: string; projectId: number | string; runId: string }) {
  const [result, setResult] = useState<any>(null)
  const [error, setError] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    getPromptDraft(accessToken, projectId, runId, controller.signal)
      .then((value) => { if (!controller.signal.aborted) setResult(value) })
      .catch((failure: Error) => { if (!controller.signal.aborted) setError(failure.message) })
    return () => controller.abort()
  }, [accessToken, projectId, runId])

  if (error) return <p role="alert" className="text-xs text-red-300">{error}</p>
  if (!result) return <ConversationLoading>正在读取草稿…</ConversationLoading>
  return <ConversationMarkdown text={result.value || '此字段留空'} />
}

interface CreativeRunDetailsProps {
  accessToken: string
  runId: string
  assistantFallback?: string
  originalInstruction?: string
  onRunChanged?: (runId: string) => void
  onChanged?: (run: any) => void
  onRegenerate?: (prompt: string) => void
  conversationView?: boolean
  taskView?: boolean
  stopInComposer?: boolean
  onOpenTask?: (runId: string) => void
}

/** 对话与项目任务共用回复、工具结果和业务操作，任务详情同时展示任务状态。 */
export default function CreativeRunDetails({
  accessToken,
  runId,
  assistantFallback,
  originalInstruction,
  onRunChanged,
  onChanged,
  onRegenerate,
  conversationView = false,
  taskView = false,
  stopInComposer = false,
  onOpenTask,
}: CreativeRunDetailsProps) {
  const [busy, setBusy] = useState(false)
  const [clock, setClock] = useState(Date.now())
  const callbacks = useRef({ onRunChanged, onRegenerate })
  callbacks.current = { onRunChanged, onRegenerate }

  const { run, graph, events, repairs, error, setError, appliedSequence, refreshRef } = useCreativeRunActivity(
    accessToken,
    runId,
    { onChanged },
  )
  const terminal = CREATIVE_TERMINAL_STATUSES.has(run?.status)

  useEffect(() => {
    if (conversationView || terminal) return undefined
    const timer = window.setInterval(() => setClock(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [conversationView, terminal])

  const current = ['RUNNING', 'WAITING_REPAIR_CONFIRMATION', 'WAITING_APPROVAL', 'WAITING_JOB', 'READY', 'WAITING_CHILDREN']
    .map((status) => graph?.nodes?.find((node: any) => node.status === status))
    .find(Boolean)
  const stage = current
    ? `${current.displayName || (AGENT_PROFILE_LABEL as Record<string, string>)[current.profileId] || '创作步骤'} · ${(CREATIVE_STEP_STATUS_LABEL as Record<string, string>)[current.status]}`
    : (RUN_STATUS_LABEL as Record<string, string>)[run?.status]
  const chatOutput = conversationView || taskView

  const stop = async () => {
    setBusy(true)
    try { await cancelCreativeRun(accessToken, runId); await refreshRef.current?.() }
    catch (failure) { setError(failure instanceof Error ? failure.message : String(failure)) }
    finally { setBusy(false) }
  }

  const regenerate = async (proposal?: any) => {
    if (!run || busy || !CREATIVE_TERMINAL_STATUSES.has(run.status)) return
    setBusy(true)
    try {
      const conversational = run.triggerSource === CREATIVE_TRIGGER.CONVERSATION
      if (!conversational && run.operationType === CREATIVE_OPERATION.GENERATE_SHOT_IMAGE
        && proposal?.kind === CHANGE_SET_KIND.IMAGE_GENERATION && proposal.proposed?.shotId != null) {
        const next = await createManualRun(accessToken, shotImageRunRequest(run.projectId, globalThis.crypto.randomUUID(), {
          ...proposal.proposed, shotId: run.targetId,
        }))
        callbacks.current.onRunChanged?.(next.runId)
        return
      }
      const prompt = run.operationType === CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS
        ? '重新识别当前章节资产并登记。'
        : run.operationType === CREATIVE_OPERATION.GENERATE_ASSET_IMAGE
          ? '生成资产图片'
          : run.operationType === CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD
            ? '重新为当前章节生成分镜并自动保存。'
            : proposal?.kind === CHANGE_SET_KIND.VIDEO_GENERATION
          ? JSON.stringify(proposal.proposed)
          : proposal?.kind === CHANGE_SET_KIND.IMAGE_GENERATION && proposal.proposed.shotId != null
            ? imageProposalInstruction(proposal.proposed)
            : proposal
              ? regenerationInstruction(proposal)
              : conversational
                ? originalInstruction
                : `重新执行${creativeTaskName(run)}。读取当前目标的最新内容，生成提案并等待审批。`
      if (!prompt?.trim()) return
      if (conversational && callbacks.current.onRegenerate) { callbacks.current.onRegenerate(prompt); return }
      const request = {
        requestId: globalThis.crypto.randomUUID(),
        projectId: run.projectId,
        operationType: run.operationType,
        target: { resourceType: run.targetType, resourceId: run.targetId },
        conversationId: run.conversationId,
        permissionPolicy: run.permissionPolicy,
        instruction: prompt,
      }
      const next = conversational
        ? await createConversationRun(accessToken, request)
        : await createManualRun(accessToken, request)
      if (run.operationType === CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS) {
        window.dispatchEvent(new CustomEvent(CHAPTER_EXTRACTION_STARTED, {
          detail: { projectId: run.projectId, chapterId: run.targetId },
        }))
      }
      callbacks.current.onRunChanged?.(next.runId)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setBusy(false)
    }
  }

  const regenerateImage = async (proposal: any, job: any, prompt: string) => {
    const next = await createManualRun(
      accessToken,
      imageRegenerationRequest(proposal, job, prompt, globalThis.crypto.randomUUID()),
    )
    callbacks.current.onRunChanged?.(next.runId)
  }

  const elapsed = run?.startedAt
    ? Math.max(0, Math.floor(((run.finishedAt ? new Date(run.finishedAt).getTime() : clock) - new Date(run.startedAt).getTime()) / 1000))
    : 0
  const last = events.at(-1)
  const { approval, media } = taskActionSequences(events)
  const finalSummary = taskView && run?.status === 'COMPLETED'
    ? graph?.nodes?.find((node: any) => !node.parentStepId && node.resultSummary)?.resultSummary
    : undefined
  const canRetry = ['FAILED', 'CANCELLED'].includes(run?.status) && (
    (run.triggerSource === CREATIVE_TRIGGER.CONVERSATION && originalInstruction?.trim() && callbacks.current.onRegenerate)
    || (run.triggerSource === CREATIVE_TRIGGER.MANUAL
      && ['PARSE_SCRIPT', 'GENERATE_SCRIPT_CHAPTER', 'GENERATE_CHAPTER_STORYBOARD', CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS].includes(run.operationType))
  )

  const detail = (
    <section className="task-detail grid min-w-0 gap-3" data-event-sequence={appliedSequence}>
      {!conversationView && (
        <header className="flex flex-wrap items-start justify-between gap-3 rounded-xl border border-white/[0.08] bg-[#141418] p-3.5">
          <div className="min-w-0 space-y-1">
            <h2 className="truncate text-sm font-semibold text-zinc-50">{creativeTaskName(run)}</h2>
            <p className="flex flex-wrap items-center gap-2 text-xs">
              <Badge variant={run?.status === 'COMPLETED' ? 'success' : run?.status === 'FAILED' ? 'destructive' : 'secondary'}>
                {stage || '正在恢复任务…'}
              </Badge>
              <span className="inline-flex items-center gap-1 tabular-nums text-zinc-400">
                <Clock3 size={12} /> {elapsed} 秒
              </span>
            </p>
            <small className="block text-[11px] text-zinc-500">
              最后活动 {last?.occurredAt?.replace('T', ' ') || '等待执行记录'}
            </small>
          </div>
          <div className="flex items-center gap-2">
            {!stopInComposer && run && !CREATIVE_TERMINAL_STATUSES.has(run.status) && (
              <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void stop() }}>
                <Square size={12} />
                <span>停止</span>
              </Button>
            )}
            {canRetry && (
              <Button size="sm" disabled={busy} onClick={() => { void regenerate() }}>
                重新生成
              </Button>
            )}
          </div>
        </header>
      )}

      {run?.errorMessage && (
        <div role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-3.5 py-2.5 text-xs text-red-300">
          {!conversationView && run.errorCode && <strong className="mr-2 font-mono">{run.errorCode}</strong>}
          <span>{run.errorMessage}</span>
        </div>
      )}

      {chatOutput ? (
        <ConversationTimeline
          events={events}
          graph={graph}
          run={run}
          persistedAnswer={assistantFallback || finalSummary}
          loadingText={taskView ? current?.waitingReason || (!run ? '正在恢复任务…' : undefined) : undefined}
          onOpenTask={onOpenTask}
        />
      ) : (
        <CreativeExecutionTimeline
          runId={runId}
          graph={graph}
          events={events}
          run={run}
          assistantFallback={assistantFallback}
        />
      )}

      {taskView && run?.projectId && run.operationType === CREATIVE_OPERATION.GENERATE_PROMPT_DRAFT && run.status === 'COMPLETED' && (
        <PromptDraftTaskResult accessToken={accessToken} projectId={run.projectId} runId={runId} />
      )}

      {conversationView && canRetry && (
        <div>
          <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void regenerate() }}>
            重试本轮
          </Button>
        </div>
      )}

      <CreativeRepairPanel
        accessToken={accessToken}
        runId={runId}
        decisions={repairs}
        onChanged={() => refreshRef.current?.()}
      />

      <CreativeChangeSetPanel
        accessToken={accessToken}
        runId={runId}
        wakeSequence={approval}
        terminal={terminal}
        onDecided={() => refreshRef.current?.()}
        onOpenTask={onOpenTask}
        onRegenerate={terminal ? regenerate : undefined}
      />

      {run?.projectId && (
        <GenerationJobsPanel
          accessToken={accessToken}
          projectId={run.projectId}
          runId={runId}
          wakeSequence={media}
          waitingForJob={graph?.nodes?.some((node: any) => node.status === 'WAITING_JOB')}
          canRegenerate={terminal}
          onImageRegenerate={regenerateImage}
          onAdopted={() => { void refreshRef.current?.() }}
        />
      )}

      {taskView && events.length > 0 && (
        <details className="project-task-events rounded-xl border border-white/[0.08] bg-[#121215] p-3 text-xs">
          <summary className="cursor-pointer font-medium text-zinc-400 hover:text-zinc-200">
            任务与调度记录
          </summary>
          <div className="mt-2.5 border-t border-white/[0.06] pt-2.5">
            <CreativeTaskEventLog events={events} />
          </div>
        </details>
      )}

      {error && (
        <p role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
          {error}
        </p>
      )}
    </section>
  )

  return chatOutput ? <ConversationAssistantTurn>{detail}</ConversationAssistantTurn> : detail
}
