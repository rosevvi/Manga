import { useId, useLayoutEffect, useRef, useState, type MouseEvent, type ReactNode } from 'react'
import { LoaderCircle, Sparkles } from 'lucide-react'
import { generatePromptDraft } from '@/api/promptDraftApi'
import { Button } from '@/components/ui/button'

const DRAFT_FAILED_MESSAGE = '生成失败，请重试。'

interface PromptDraftControlProps {
  accessToken: string
  projectId: number | string
  request: any
  label: string
  value: string
  disabled?: boolean
  unavailableReason?: string
  onApply: (candidate: string) => void
  children: (trigger: ReactNode, feedback: ReactNode) => ReactNode
}

/** 独立字段 AI 提示词草稿生成控件，保留生成期间用户的手动输入。 */
export default function PromptDraftControl({
  accessToken,
  projectId,
  request,
  label,
  value,
  disabled = false,
  unavailableReason,
  onApply,
  children,
}: PromptDraftControlProps) {
  const activeRequest = useRef<AbortController | null>(null)
  const [busy, setBusy] = useState(false)
  const [candidate, setCandidate] = useState<string | null>(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const resultId = useId()

  const actionLabel = `AI 生成${label}`
  const unavailable = disabled || Boolean(unavailableReason)
  const requestSnapshot = request ? JSON.stringify(request) : ''
  const latest = useRef({ value, requestSnapshot, unavailable, onApply })
  latest.current = { value, requestSnapshot, unavailable, onApply }

  useLayoutEffect(() => () => { activeRequest.current?.abort() }, [])

  const start = async (event: MouseEvent<HTMLButtonElement>) => {
    event.stopPropagation()
    if (activeRequest.current || unavailable || !request) return
    const controller = new AbortController()
    activeRequest.current = controller
    setBusy(true); setError(''); setCandidate(null); setNotice('')
    try {
      const draft = await generatePromptDraft(accessToken, projectId, request, controller.signal)
      if (controller.signal.aborted) return
      if (draft.status !== 'COMPLETED' || typeof draft.value !== 'string') {
        setError(draft.errorMessage || (draft.status === 'CANCELLED' ? '生成已取消。' : DRAFT_FAILED_MESSAGE))
        return
      }
      const current = latest.current
      if (!value.trim() && current.value === value && current.requestSnapshot === requestSnapshot && !current.unavailable) {
        current.onApply(draft.value)
        setNotice(`已填入${label}`)
      } else {
        setCandidate(draft.value)
      }
    } catch (failure) {
      if (!controller.signal.aborted) {
        setError(failure instanceof Error ? failure.message : DRAFT_FAILED_MESSAGE)
      }
    } finally {
      if (activeRequest.current === controller) {
        activeRequest.current = null
        if (!controller.signal.aborted) setBusy(false)
      }
    }
  }

  const trigger = request ? (
    <button
      type="button"
      aria-label={actionLabel}
      title={busy ? '生成中…' : unavailableReason || actionLabel}
      aria-busy={busy}
      aria-describedby={resultId}
      disabled={unavailable || busy || !accessToken || !projectId}
      onClick={(event) => { void start(event) }}
      className="inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-md border border-white/[0.1] bg-white/[0.05] text-zinc-200 transition-colors hover:border-white/[0.24] hover:bg-white/[0.12] hover:text-white disabled:cursor-not-allowed disabled:opacity-40"
    >
      {busy ? <LoaderCircle className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <Sparkles size={13} aria-hidden="true" />}
    </button>
  ) : null

  const feedback = request ? (
    <div id={resultId} className="space-y-1.5">
      {error && (
        <p role="alert" className="rounded-lg border border-red-500/30 bg-red-500/10 px-2.5 py-1.5 text-xs text-red-300">
          {error}
        </p>
      )}
      {(busy || candidate !== null || unavailableReason || notice) && (
        <span role="status" className="block text-[11px] text-zinc-400">
          {busy ? `正在生成${label}` : candidate !== null ? `${label}建议已生成` : unavailableReason || notice}
        </span>
      )}
      {candidate !== null && (
        <div className="space-y-2 rounded-xl border border-white/[0.14] bg-[#16161a] p-3 text-xs animate-studio-fade">
          <strong className="block text-[11px] font-semibold text-zinc-200">AI 建议</strong>
          <p className="whitespace-pre-wrap leading-relaxed text-zinc-200">{candidate || '留空'}</p>
          <div className="flex items-center justify-end gap-2">
            <Button variant="secondary" size="sm" disabled={disabled} onClick={() => setCandidate(null)}>
              忽略
            </Button>
            <Button
              size="sm"
              disabled={disabled}
              onClick={() => {
                onApply(candidate)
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

  return <>{children(trigger, feedback)}</>
}
