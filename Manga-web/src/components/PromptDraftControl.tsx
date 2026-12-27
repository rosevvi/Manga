import { useEffect, useId, useLayoutEffect, useRef, useState, type MouseEvent, type ReactNode } from 'react'
import { LoaderCircle, Sparkles, Tag, X } from 'lucide-react'
import {
  generatePromptDraft,
  pollPromptDraft,
  PROMPT_USER_INSTRUCTION_MAX_LENGTH,
  type PromptDraftField,
} from '@/api/promptDraftApi'
import { Button } from '@/components/ui/button'
import { getErrorMessage, getErrorStatus } from '@/lib/errors'
import { cn } from '@/lib/utils'
import {
  buildPromptDraftResumeKey,
  clearPendingPromptDraft,
  getPendingPromptDraft,
  savePendingPromptDraft,
  updatePendingPromptDraftStatus,
  type PendingPromptDraftMeta,
} from './pendingPromptDraftStore'
import {
  buildPromptDraftPayload,
  resolvePromptInstructionPlaceholder,
} from './promptDraftInstruction'

const DRAFT_FAILED_MESSAGE = '生成失败，请重试。'

export interface PromptRenderBinding {
  value: string
  onChange: (nextValue: string) => void
}

interface PromptDraftControlProps {
  accessToken: string
  projectId: number | string
  request: any
  label: string
  value: string
  disabled?: boolean
  readOnly?: boolean
  field?: PromptDraftField
  visualKind?: string | null
  visualId?: number | null
  /** 可选显式续接键（未传时自动根据项目、字段与资产标识推导）。 */
  resumeKey?: string | null
  /** 可选待续接提示词草稿的展示元信息（用于在页面卡片展示生成中占位）。 */
  pendingMeta?: PendingPromptDraftMeta
  adaptDraft?: (text: string) => string
  onApply: (candidate: string) => void
  children: (
    trigger: ReactNode,
    feedback: ReactNode,
    binding: PromptRenderBinding,
    instructionBar: ReactNode,
  ) => ReactNode
}

/** 单字段 AI 起草，支持后台任务续接并保留生成期间的手动编辑。 */
export default function PromptDraftControl({
  accessToken,
  projectId,
  request,
  label,
  value,
  disabled = false,
  readOnly = false,
  field,
  visualKind,
  visualId,
  resumeKey,
  pendingMeta,
  onApply,
  adaptDraft,
  children,
}: PromptDraftControlProps) {
  const activeRequest = useRef<AbortController | null>(null)
  const instructionInputRef = useRef<HTMLInputElement | null>(null)
  const [busy, setBusy] = useState(false)
  const [resuming, setResuming] = useState(false)
  const [candidate, setCandidate] = useState<{ value: string; runId?: string } | null>(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [userInstruction, setUserInstruction] = useState('')
  const resultId = useId()

  const resolvedField: PromptDraftField | undefined = field ?? request?.field
  const resolvedVisualKind: string | null | undefined = visualKind ?? request?.image?.visualKind
  const resolvedVisualId: number | null | undefined = visualId ?? request?.visualId
  const resolvedResumeKey = resumeKey !== undefined
    ? resumeKey
    : buildPromptDraftResumeKey({
        projectId,
        field: resolvedField,
        visualId: resolvedVisualId,
        request,
      })
  const actionLabel = `AI 生成${label}`
  const hasRequest = Boolean(request)
  const draftEnabled = !readOnly && hasRequest
  const unavailable = disabled
  const resolvedPlaceholder = resolvePromptInstructionPlaceholder(
    resolvedField,
    resolvedVisualKind,
  )
  const trimmedInstruction = userInstruction.trim()
  const effectiveRequest = request ? buildPromptDraftPayload(request, userInstruction) : null
  const requestSnapshot = effectiveRequest ? JSON.stringify(effectiveRequest) : ''
  const latest = useRef({ value, requestSnapshot, unavailable, readOnly, onApply, adaptDraft, label, resolvedResumeKey })
  latest.current = { value, requestSnapshot, unavailable, readOnly, onApply, adaptDraft, label, resolvedResumeKey }

  const previousScopeRef = useRef(resolvedResumeKey)
  useEffect(() => {
    if (previousScopeRef.current !== resolvedResumeKey) {
      previousScopeRef.current = resolvedResumeKey
      setUserInstruction('')
    }
  }, [resolvedResumeKey])

  useLayoutEffect(() => () => { activeRequest.current?.abort() }, [])

  // 重新打开抽屉或刷新页面后，无感续接同一对象/字段尚未取走的提示词生成任务
  useEffect(() => {
    if (!draftEnabled || !resolvedResumeKey || !accessToken || !projectId) return
    const pending = getPendingPromptDraft(resolvedResumeKey)
    if (!pending || activeRequest.current) return

    const controller = new AbortController()
    activeRequest.current = controller
    setBusy(true)
    setResuming(true)
    setError('')
    setNotice('')

    void (async () => {
      try {
        const draft = await pollPromptDraft(accessToken, projectId, pending.runId, controller.signal)
        if (controller.signal.aborted) return
        if (draft.status !== 'COMPLETED' || typeof draft.value !== 'string') {
          clearPendingPromptDraft(resolvedResumeKey, pending.runId)
          setError(draft.errorMessage || (draft.status === 'CANCELLED' ? '上次生成已取消。' : DRAFT_FAILED_MESSAGE))
          return
        }
        const current = latest.current
        const text = current.adaptDraft?.(draft.value) ?? draft.value
        if (text.trim() === current.value.trim()) {
          clearPendingPromptDraft(resolvedResumeKey, pending.runId)
          return
        }
        if (!current.readOnly && !current.value.trim() && !current.unavailable) {
          current.onApply(text)
          clearPendingPromptDraft(resolvedResumeKey, pending.runId)
          setNotice(`已自动恢复上次生成的${current.label}（请记得保存）`)
        } else {
          updatePendingPromptDraftStatus(resolvedResumeKey, pending.runId, 'READY')
          setCandidate({ value: text, runId: pending.runId })
          setNotice(`已恢复上次生成的${current.label}建议`)
        }
      } catch (failure: unknown) {
        if (controller.signal.aborted) return
        const status = getErrorStatus(failure) ?? 0
        if (status === 400 || status === 403 || status === 404) {
          clearPendingPromptDraft(resolvedResumeKey, pending.runId)
        } else {
          setError(getErrorMessage(failure, DRAFT_FAILED_MESSAGE))
        }
      } finally {
        if (activeRequest.current === controller) {
          activeRequest.current = null
          if (!controller.signal.aborted) {
            setBusy(false)
            setResuming(false)
          }
        }
      }
    })()

    return () => {
      controller.abort()
      if (activeRequest.current === controller) {
        activeRequest.current = null
        setBusy(false)
        setResuming(false)
      }
    }
  }, [draftEnabled, resolvedResumeKey, accessToken, projectId])

  const start = async (event?: MouseEvent<HTMLButtonElement>) => {
    event?.stopPropagation()
    if (activeRequest.current || unavailable || !effectiveRequest) return
    const controller = new AbortController()
    activeRequest.current = controller
    const scopeResumeKey = resolvedResumeKey
    let submittedRunId: string | null = null
    setBusy(true); setResuming(false); setError(''); setCandidate(null); setNotice('')
    try {
      const draft = await generatePromptDraft(accessToken, projectId, effectiveRequest, controller.signal, {
        onSubmitted: (accepted) => {
          submittedRunId = accepted.runId
          savePendingPromptDraft(scopeResumeKey, accepted.runId, Date.now(), {
            projectId: String(projectId),
            field: resolvedField,
            assetId: request?.assetId ?? null,
            visualId: resolvedVisualId ?? null,
            visualKind: resolvedVisualKind ?? null,
            status: 'RUNNING',
            ...pendingMeta,
          })
        },
      })
      if (controller.signal.aborted) return
      if (draft.status !== 'COMPLETED' || typeof draft.value !== 'string') {
        clearPendingPromptDraft(scopeResumeKey, submittedRunId ?? draft.runId)
        setError(draft.errorMessage || (draft.status === 'CANCELLED' ? '生成已取消。' : DRAFT_FAILED_MESSAGE))
        return
      }
      const current = latest.current
      const text = current.adaptDraft?.(draft.value) ?? draft.value
      if (!current.readOnly && !value.trim() && current.value === value && current.requestSnapshot === requestSnapshot && !current.unavailable) {
        current.onApply(text)
        clearPendingPromptDraft(scopeResumeKey, submittedRunId ?? draft.runId)
        setNotice(`已填入${label}`)
      } else {
        updatePendingPromptDraftStatus(scopeResumeKey, submittedRunId ?? draft.runId, 'READY')
        setCandidate({ value: text, runId: submittedRunId ?? draft.runId })
      }
    } catch (failure) {
      if (!controller.signal.aborted) {
        if (submittedRunId) {
          clearPendingPromptDraft(scopeResumeKey, submittedRunId)
        }
        setError(failure instanceof Error ? failure.message : DRAFT_FAILED_MESSAGE)
      }
    } finally {
      if (activeRequest.current === controller) {
        activeRequest.current = null
        if (!controller.signal.aborted) {
          setBusy(false)
          setResuming(false)
        }
      }
    }
  }

  const inputDisabled = disabled || busy || !accessToken || !projectId
  const aiDisabled = unavailable || inputDisabled

  const aiButton = draftEnabled ? (
    <button
      type="button"
      aria-label={actionLabel}
      title={busy ? '生成中…' : (trimmedInstruction ? `按引导关键词生成${label}` : actionLabel)}
      aria-busy={busy}
      aria-describedby={resultId}
      disabled={aiDisabled}
      onClick={(event) => { void start(event) }}
      className={cn(
        'inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-md border transition-colors hover:border-white/[0.24] hover:bg-white/[0.12] hover:text-white disabled:cursor-not-allowed disabled:opacity-40',
        trimmedInstruction
          ? 'border-white/[0.24] bg-white/[0.1] text-white'
          : 'border-white/[0.1] bg-white/[0.05] text-zinc-200',
      )}
    >
      {busy ? <LoaderCircle className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <Sparkles size={13} aria-hidden="true" />}
    </button>
  ) : null

  const instructionBar = draftEnabled ? (
    <div
      className={cn(
        'flex h-8 items-center gap-1.5 rounded-lg border bg-[#111115] px-2.5 transition-colors',
        trimmedInstruction
          ? 'border-white/[0.16] bg-[#141418]'
          : 'border-white/[0.08] focus-within:border-white/[0.2] focus-within:bg-[#141418]',
        inputDisabled && 'opacity-50',
      )}
    >
      <Tag className="h-3 w-3 shrink-0 text-zinc-500" aria-hidden="true" />
        <input
          ref={instructionInputRef}
          type="text"
          aria-label={`${label} AI 引导关键词`}
          maxLength={PROMPT_USER_INSTRUCTION_MAX_LENGTH}
          disabled={inputDisabled}
          value={userInstruction}
          placeholder={resolvedPlaceholder}
          onChange={(event) => setUserInstruction(event.target.value)}
          onKeyDown={(event) => {
            if (event.key !== 'Enter' || event.shiftKey) return
            if (event.nativeEvent.isComposing || event.keyCode === 229) return
            event.preventDefault()
            event.stopPropagation()
            if (!aiDisabled) {
              void start()
            }
          }}
          className="h-full min-w-0 flex-1 bg-transparent text-xs text-zinc-100 placeholder:text-zinc-500 focus:outline-none disabled:cursor-not-allowed"
        />
      {userInstruction.length > 800 && (
        <span className="shrink-0 text-[10px] tabular-nums text-zinc-500">
          {userInstruction.length}/{PROMPT_USER_INSTRUCTION_MAX_LENGTH}
        </span>
      )}
      {userInstruction && (
        <button
          type="button"
          aria-label="清空引导关键词"
          title="清空引导关键词"
          disabled={inputDisabled}
          onClick={(event) => {
            event.stopPropagation()
            setUserInstruction('')
            instructionInputRef.current?.focus()
          }}
          className="inline-flex h-5 w-5 shrink-0 cursor-pointer items-center justify-center rounded text-zinc-500 transition-colors hover:bg-white/[0.08] hover:text-zinc-200 disabled:cursor-not-allowed"
        >
          <X className="h-3 w-3" aria-hidden="true" />
        </button>
      )}
      {trimmedInstruction && (
        <button
          type="button"
          disabled={aiDisabled}
          title={`按引导关键词生成${label}（Enter）`}
          onClick={(event) => { void start(event) }}
          className="inline-flex h-5 shrink-0 cursor-pointer items-center gap-1 rounded border border-white/[0.14] bg-white/[0.08] px-1.5 text-[10px] font-medium text-zinc-100 transition-colors hover:bg-white/[0.16] disabled:cursor-not-allowed disabled:opacity-40"
        >
          {busy
            ? <LoaderCircle className="h-2.5 w-2.5 animate-spin" aria-hidden="true" />
            : <Sparkles className="h-2.5 w-2.5" aria-hidden="true" />}
          <span>生成</span>
        </button>
      )}
    </div>
  ) : null

  const hasFeedbackContent = Boolean(error || busy || candidate || notice)
  const feedback = hasFeedbackContent ? (
    <div id={resultId} className="space-y-1.5">
      {(error) && (
        <p role="alert" className="rounded-lg border border-red-500/30 bg-red-500/10 px-2.5 py-1.5 text-xs text-red-300">
          {error}
        </p>
      )}

      {(busy || candidate !== null || notice) && (
        <span role="status" className="block text-[11px] text-zinc-400">
          {busy ? (resuming ? `正在续接上次的${label}生成任务…` : `正在生成${label}…`) : notice || (candidate ? `${label}建议已生成` : '')}
        </span>
      )}

      {candidate !== null && (
        <div className="space-y-2 rounded-xl border border-white/[0.14] bg-[#16161a] p-3 text-xs animate-studio-fade">
          <strong className="block text-[11px] font-semibold text-zinc-200">
            AI 建议
          </strong>
          <p className="whitespace-pre-wrap leading-relaxed text-zinc-200">{candidate.value || '留空'}</p>
          <div className="flex flex-wrap items-center justify-end gap-2">
            <Button
              type="button"
              variant="secondary"
              size="sm"
              disabled={disabled}
              onClick={() => {
                clearPendingPromptDraft(resolvedResumeKey, candidate.runId)
                setCandidate(null)
              }}
            >
              忽略
            </Button>
              <Button
                type="button"
                size="sm"
                disabled={disabled}
                onClick={() => {
                  onApply(candidate.value)
                  clearPendingPromptDraft(resolvedResumeKey, candidate.runId)
                  setCandidate(null)
                  setNotice(`已填入${label}`)
                }}
              >
                应用
              </Button>
          </div>
        </div>
      )}
    </div>
  ) : null

  const binding: PromptRenderBinding = { value, onChange: onApply }

  return <>{children(aiButton, feedback, binding, instructionBar)}</>
}
