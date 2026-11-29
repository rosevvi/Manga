import { useId, useLayoutEffect, useRef, useState } from 'react'
import { LoaderCircle, Sparkles } from 'lucide-react'
import { generatePromptDraft } from '../api/promptDraftApi'
import './prompt-draft-control.css'

const DRAFT_FAILED_MESSAGE = '生成失败，请重试。'

/** Independently reviews a field suggestion and preserves text entered during generation. */
export default function PromptDraftControl({ accessToken, projectId, request, label, value, disabled,
  unavailableReason, onApply, children }) {
  const activeRequest = useRef(null)
  const [busy, setBusy] = useState(false)
  const [candidate, setCandidate] = useState(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const resultId = useId()
  const actionLabel = `AI 生成${label}`
  const unavailable = disabled || Boolean(unavailableReason)
  const requestSnapshot = request ? JSON.stringify(request) : ''
  const latest = useRef({ value, requestSnapshot, unavailable, onApply })
  latest.current = { value, requestSnapshot, unavailable, onApply }
  useLayoutEffect(() => () => activeRequest.current?.abort(), [])

  const start = async (event) => {
    // 提示词草稿只处理当前字段的点击。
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
      if (!controller.signal.aborted) setError(failure.message || DRAFT_FAILED_MESSAGE)
    } finally {
      if (activeRequest.current === controller) {
        activeRequest.current = null
        if (!controller.signal.aborted) setBusy(false)
      }
    }
  }

  const trigger = request && <button type="button" className="prompt-draft-icon" aria-label={actionLabel}
    title={busy ? '生成中…' : unavailableReason || actionLabel} aria-busy={busy} aria-describedby={resultId}
    disabled={unavailable || busy || !accessToken || !projectId} onClick={start}>
    {busy ? <LoaderCircle className="prompt-draft-spinner" size={15} aria-hidden="true" />
      : <Sparkles size={15} aria-hidden="true" />}
  </button>

  const feedback = request && <div id={resultId} className="prompt-draft-result">
    {error && <p className="prompt-draft-error" role="alert">{error}</p>}
    <span className="prompt-draft-status" role="status">
      {busy ? `正在生成${label}` : candidate !== null ? `${label}建议已生成` : unavailableReason || notice}
    </span>
    {candidate !== null && <div className="prompt-draft-candidate">
      <strong>AI 建议</strong>
      <p>{candidate || '留空'}</p>
      <div className="workbench-action-row">
        <button type="button" className="workspace-secondary" disabled={disabled} onClick={() => setCandidate(null)}>忽略</button>
        <button type="button" className="workspace-primary" disabled={disabled} onClick={() => {
          onApply(candidate); setCandidate(null); setNotice(`已填入${label}`)
        }}>应用</button>
      </div>
    </div>}
  </div>

  return children(trigger, feedback)
}
