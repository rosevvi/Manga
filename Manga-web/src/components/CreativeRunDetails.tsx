import { useEffect, useRef, useState } from 'react'
import { RefreshCw, Square } from 'lucide-react'
import { cancelCreativeRun, createConversationRun, createManualRun, retryCreativeRun } from '@/api/creativeRunApi'
import { getPromptDraft } from '@/api/promptDraftApi'
import { CHANGE_SET_KIND, CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { CREATIVE_OPERATION, CREATIVE_TRIGGER } from '@/constants/creative'
import { isRetryableCreativeRun, resolveRunMediaKind } from './assistantActivitySummary'
import { CHAPTER_EXTRACTION_STARTED, creativeTaskName } from './creativeTaskEvents'
import CreativeChangeSetPanel from './CreativeChangeSetPanel'
import GenerationJobsPanel from './GenerationJobsPanel'
import CreativeExecutionTimeline from './CreativeExecutionTimeline'
import ConversationTimeline, { ConversationLoading } from './ConversationTimeline'
import { ConversationAssistantTurn } from './ConversationTurns'
import CreativeRepairPanel from './CreativeRepairPanel'
import ChildCreativeRunsPanel from './ChildCreativeRunsPanel'
import StructuredTaskResultCard from './StructuredTaskResultCard'
import useCreativeRunActivity from './useCreativeRunActivity'
import { imageProposalInstruction, imageRegenerationRequest, regenerationInstruction, shotImageRunRequest } from './changeSetPreview'
import { taskActionSequences } from './creativeTimeline'
import { Button } from '@/components/ui/button'

interface ConversationTurnHistoryProps {
  accessToken: string
  runId: string
  answer?: string
  onOpenTask?: (runId: string) => void
  onRetried?: (run: any) => void
}

/** 还原当前可见历史轮次的事件和正文，避免加载整段会话时并发拉取所有运行。 */
export function ConversationTurnHistory({ accessToken, runId, answer, onOpenTask, onRetried }: ConversationTurnHistoryProps) {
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
        <RestoredConversationTurn accessToken={accessToken} runId={runId} answer={answer} onOpenTask={onOpenTask} onRetried={onRetried} />
      ) : (
        <ConversationTimeline events={[]} persistedAnswer={answer} historyOnly />
      )}
    </ConversationAssistantTurn>
  )
}

function RestoredConversationTurn({ accessToken, runId, answer, onOpenTask, onRetried }: ConversationTurnHistoryProps) {
  const { run, graph, events, error, setError, refreshRef } = useCreativeRunActivity(accessToken, runId, { historyOnly: true })
  const [retrying, setRetrying] = useState(false)
  const canRetry = Boolean(isRetryableCreativeRun(run) && onRetried)

  const handleRetry = async () => {
    if (!run || retrying || !onRetried) return
    setRetrying(true)
    try {
      const next = await retryCreativeRun(accessToken, runId)
      onRetried(next)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setRetrying(false)
    }
  }

  return (
    <div className="space-y-3">
      <ConversationTimeline events={events} graph={graph} run={run} persistedAnswer={answer} onOpenTask={onOpenTask} historyOnly />
      {run?.projectId && (
        <GenerationJobsPanel
          accessToken={accessToken}
          projectId={run.projectId}
          runId={runId}
          runErrorMessage={run?.errorMessage}
        />
      )}
      <CreativeChangeSetPanel
        accessToken={accessToken}
        runId={runId}
        onOpenTask={onOpenTask}
        mediaFailed={Boolean(run?.status === 'FAILED' && resolveRunMediaKind(run?.operationType))}
        historyOnly
      />
      {run?.errorMessage && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-2.5 rounded-xl border border-red-500/30 bg-red-500/10 px-3.5 py-2.5 text-xs text-red-300"
        >
          <span className="min-w-0 flex-1 break-words leading-relaxed">{run.errorMessage}</span>
          {canRetry && (
            <Button
              variant="secondary"
              size="sm"
              disabled={retrying}
              onClick={() => { void handleRetry() }}
              className="h-7 shrink-0 border-red-400/30 bg-red-500/15 px-2.5 text-[11px] text-red-100 hover:bg-red-500/25 hover:text-white"
            >
              <RefreshCw size={11} className={retrying ? 'animate-spin' : undefined} />
              <span>{retrying ? '重试中…' : '重试'}</span>
            </Button>
          )}
        </div>
      )}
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

function PromptDraftTaskResult({
  accessToken,
  projectId,
  runId,
  operationType,
}: {
  accessToken: string
  projectId: number | string
  runId: string
  operationType?: string | null
}) {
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
  return (
    <StructuredTaskResultCard
      operationType={operationType}
      value={result.value}
      valueZh={result.valueZh}
    />
  )
}

interface CreativeRunDetailsProps {
  accessToken: string
  runId: string
  assistantFallback?: string
  originalInstruction?: string
  onRunChanged?: (runId: string) => void
  onRetried?: (run: any) => void
  onChanged?: (run: any) => void
  onRegenerate?: (prompt: string) => void
  conversationView?: boolean
  taskView?: boolean
  stopInComposer?: boolean
  onOpenTask?: (runId: string) => void
}

/** 对话与项目任务统一呈现：文字直出文字、图片直出图片、视频直出视频、操作浓缩为紧凑折叠摘要。 */
export default function CreativeRunDetails({
  accessToken,
  runId,
  assistantFallback,
  originalInstruction,
  onRunChanged,
  onRetried,
  onChanged,
  onRegenerate,
  conversationView = false,
  taskView = false,
  stopInComposer = false,
  onOpenTask,
}: CreativeRunDetailsProps) {
  const [busy, setBusy] = useState(false)
  const callbacks = useRef({ onRunChanged, onRegenerate, onRetried })
  callbacks.current = { onRunChanged, onRegenerate, onRetried }

  const { run, graph, events, repairs, error, setError, appliedSequence, refreshRef } = useCreativeRunActivity(
    accessToken,
    runId,
    { onChanged },
  )
  const terminal = CREATIVE_TERMINAL_STATUSES.has(run?.status)
  const chatOutput = conversationView || taskView
  const runMediaKind = resolveRunMediaKind(run?.operationType)
  const isDirectMediaTask = Boolean(taskView && runMediaKind)

  const stop = async () => {
    setBusy(true)
    try { await cancelCreativeRun(accessToken, runId); await refreshRef.current?.() }
    catch (failure) { setError(failure instanceof Error ? failure.message : String(failure)) }
    finally { setBusy(false) }
  }

  const retryRun = async () => {
    if (!run || busy || !isRetryableCreativeRun(run)) return
    setBusy(true)
    setError('')
    try {
      const next = await retryCreativeRun(accessToken, runId)
      if (run.operationType === CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS) {
        window.dispatchEvent(new CustomEvent(CHAPTER_EXTRACTION_STARTED, {
          detail: { projectId: run.projectId, chapterId: run.targetId },
        }))
      }
      if (callbacks.current.onRetried) callbacks.current.onRetried(next)
      else callbacks.current.onRunChanged?.(next.runId)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setBusy(false)
    }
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
            : run.operationType === CREATIVE_OPERATION.AUTO_DIRECT_CHAPTER
              ? JSON.stringify({ chapterId: Number(run.targetId) })
            : proposal?.kind === CHANGE_SET_KIND.VIDEO_GENERATION
              ? JSON.stringify(proposal.proposed)
              : proposal?.kind === CHANGE_SET_KIND.IMAGE_GENERATION && proposal.proposed.shotId != null
                ? imageProposalInstruction(proposal.proposed)
                : proposal
                  ? regenerationInstruction(proposal)
                  : conversational
                    ? originalInstruction
                    : `重新执行${creativeTaskName(run)}。读取当前目标的最新内容并直接执行。`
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

  const current = ['RUNNING', 'WAITING_REPAIR_CONFIRMATION', 'WAITING_APPROVAL', 'WAITING_JOB', 'READY', 'WAITING_CHILDREN']
    .map((status) => graph?.nodes?.find((node: any) => node.status === status))
    .find(Boolean)
  const { approval, media } = taskActionSequences(events)
  const isFieldDraftTask = run?.operationType === CREATIVE_OPERATION.GENERATE_PROMPT_DRAFT
    || run?.operationType === CREATIVE_OPERATION.GENERATE_SHOT_STAGING
    || run?.operationType === CREATIVE_OPERATION.ENHANCE_ASSET_CONCEPT
  const finalSummary = taskView && run?.status === 'COMPLETED' && !isDirectMediaTask && !isFieldDraftTask
    ? graph?.nodes?.find((node: any) => !node.parentStepId && node.resultSummary)?.resultSummary
    : undefined
  const canRetry = isRetryableCreativeRun(run)
  const showInlineStop = !conversationView && !stopInComposer && Boolean(run && !terminal)
  const showBottomRetry = canRetry && !run?.errorMessage

  const mediaOutput = run?.projectId ? (
    <GenerationJobsPanel
      accessToken={accessToken}
      projectId={run.projectId}
      runId={runId}
      wakeSequence={media}
      waitingForJob={graph?.nodes?.some((node: any) => node.status === 'WAITING_JOB')}
      pendingMediaKind={!terminal ? runMediaKind : null}
      runErrorMessage={run?.errorMessage}
      canRegenerate={terminal}
      onImageRegenerate={regenerateImage}
      onAdopted={() => { void refreshRef.current?.() }}
    />
  ) : null

  const changeSetSummary = (
    <CreativeChangeSetPanel
      accessToken={accessToken}
      runId={runId}
      wakeSequence={approval}
      terminal={terminal}
      mediaFailed={Boolean(isDirectMediaTask && run?.status === 'FAILED')}
      onDecided={() => refreshRef.current?.()}
      onOpenTask={onOpenTask}
      onRegenerate={terminal ? regenerate : undefined}
    />
  )

  const detail = (
    <section className="task-detail grid min-w-0 gap-3" data-event-sequence={appliedSequence}>
      {run?.errorMessage && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-2.5 rounded-xl border border-red-500/30 bg-red-500/10 px-3.5 py-2.5 text-xs text-red-300"
        >
          <span className="min-w-0 flex-1 break-words leading-relaxed">{run.errorMessage}</span>
          {canRetry && (
            <Button
              variant="secondary"
              size="sm"
              disabled={busy}
              onClick={() => { void retryRun() }}
              className="h-7 shrink-0 border-red-400/30 bg-red-500/15 px-2.5 text-[11px] text-red-100 hover:bg-red-500/25 hover:text-white"
            >
              <RefreshCw size={11} className={busy ? 'animate-spin' : undefined} />
              <span>{busy ? '重试中…' : '重试'}</span>
            </Button>
          )}
        </div>
      )}

      {isDirectMediaTask ? (
        <>
          {mediaOutput}
          {changeSetSummary}
        </>
      ) : (
        <>
          {chatOutput ? (
            <ConversationTimeline
              events={events}
              graph={graph}
              run={run}
              persistedAnswer={isFieldDraftTask ? undefined : (assistantFallback || finalSummary)}
              loadingText={taskView ? current?.waitingReason || (!run ? '正在读取…' : undefined) : undefined}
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

          {taskView && run?.projectId && isFieldDraftTask && run.status === 'COMPLETED' && (
            <PromptDraftTaskResult
              accessToken={accessToken}
              projectId={run.projectId}
              runId={runId}
              operationType={run.operationType}
            />
          )}

          {taskView && (
            <ChildCreativeRunsPanel
              accessToken={accessToken}
              runId={runId}
              projectId={run?.projectId}
              parentTerminal={terminal}
            />
          )}

          {mediaOutput}
          {changeSetSummary}
        </>
      )}

      <CreativeRepairPanel
        accessToken={accessToken}
        runId={runId}
        decisions={repairs}
        onChanged={() => refreshRef.current?.()}
      />

      {(showInlineStop || showBottomRetry) && (
        <div className="flex flex-wrap items-center gap-2">
          {showInlineStop && (
            <Button
              variant="ghost"
              size="sm"
              disabled={busy}
              onClick={() => { void stop() }}
              className="h-7 rounded-lg border border-white/[0.1] bg-white/[0.04] px-2.5 text-[11px] text-zinc-300 hover:bg-white/[0.1] hover:text-white"
            >
              <Square size={11} />
              <span>停止</span>
            </Button>
          )}
          {showBottomRetry && (
            <Button
              variant="secondary"
              size="sm"
              disabled={busy}
              onClick={() => { void retryRun() }}
              className="h-7 px-2.5 text-[11px]"
            >
              <RefreshCw size={11} className={busy ? 'animate-spin' : undefined} />
              <span>{busy ? '重试中…' : (conversationView ? '重试本轮' : '重试')}</span>
            </Button>
          )}
        </div>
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
