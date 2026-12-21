import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Check, RefreshCw } from 'lucide-react'
import { adoptGeneratedArtifact, previewArtifactAdoption } from '@/api/generationApi'
import { getCreativeChangeSet } from '@/api/creativeChangeSetApi'
import { REVISION_CONFLICT_CODE } from '@/constants/changeSet'
import { getErrorCode, getErrorMessage } from '@/lib/errors'
import { IMAGE_PROMPT_MAX_LENGTH } from '@/constants/generation'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import GeneratedMediaPreview from './GeneratedMediaPreview'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/textarea'
import { Label } from '@/components/ui/label'

interface TaskImageResultActionsProps {
  accessToken: string
  job: any
  onAdopted: () => void
  onRegenerate: (proposal: any, job: any, prompt: string) => Promise<void>
  canRegenerate?: boolean
}

/** 直接展示生成的镜头图片，并将“设为镜头参考图 / 重新生成”作为轻量化内联操作呈现。 */
export default function TaskImageResultActions({
  accessToken,
  job,
  onAdopted,
  onRegenerate,
  canRegenerate = false,
}: TaskImageResultActionsProps) {
  const [preview, setPreview] = useState<any>(null)
  const [previewVersion, setPreviewVersion] = useState(0)
  const [previewError, setPreviewError] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [conflicted, setConflicted] = useState(false)
  const [proposal, setProposal] = useState<any>(null)
  const [prompt, setPrompt] = useState('')
  const action = useRef(false)
  const hasImage = Boolean(job.artifactUrl)

  useEffect(() => {
    if (!hasImage) return
    let disposed = false
    previewArtifactAdoption(accessToken, job.jobId)
      .then((result) => {
        if (!disposed) { setPreview(result); setConflicted(false) }
      })
      .catch((failure: Error) => { if (!disposed) setPreviewError(failure.message) })
    return () => { disposed = true }
  }, [accessToken, hasImage, job.jobId, previewVersion])

  const refreshPreview = () => {
    setPreview(null); setPreviewError(''); setError('')
    setPreviewVersion((value) => value + 1)
  }

  const perform = async (operation: () => Promise<void>) => {
    if (action.current) return
    action.current = true
    setBusy(true); setError('')
    try {
      await operation()
    } catch (failure: unknown) {
      setError(getErrorMessage(failure))
      if (getErrorCode(failure) === REVISION_CONFLICT_CODE) setConflicted(true)
    } finally {
      action.current = false
      setBusy(false)
    }
  }

  const target = preview?.target
  const isCurrent = target?.artifactId != null && String(target.artifactId) === String(job.artifactId)

  const apply = () => perform(async () => {
    await adoptGeneratedArtifact(accessToken, job.jobId, target.projectRevision)
    setPreview((value: any) => ({ ...value, target: { ...value.target, artifactId: job.artifactId } }))
    notifyCreativeProjectChanged(job.projectId)
    onAdopted()
  })

  const prepareRegeneration = () => perform(async () => {
    const original = await getCreativeChangeSet(accessToken, job.changeSetId)
    setPrompt(original.proposed?.prompt || '')
    setProposal(original)
  })

  const handleRegenerate = (event: FormEvent) => {
    event.preventDefault()
    if (prompt.trim() && canRegenerate) void perform(() => onRegenerate(proposal, job, prompt))
  }

  const inlineActions = (
    <>
      {hasImage && ((conflicted || previewError) ? (
        <Button
          variant="ghost"
          size="sm"
          disabled={busy}
          onClick={refreshPreview}
          className="h-7 rounded-lg border border-white/[0.08] bg-white/[0.03] px-2.5 text-[11px] text-zinc-300 hover:border-white/[0.18] hover:bg-white/[0.08] hover:text-white"
        >
          刷新状态
        </Button>
      ) : isCurrent ? (
        <span className="inline-flex h-7 items-center gap-1 rounded-lg border border-emerald-500/25 bg-emerald-500/10 px-2.5 text-[11px] font-medium text-emerald-300">
          <Check size={12} aria-hidden="true" />
          <span>已设为参考图</span>
        </span>
      ) : (
        <Button
          variant="ghost"
          size="sm"
          disabled={!target || busy}
          onClick={() => { void apply() }}
          className="h-7 rounded-lg border border-white/[0.12] bg-white/[0.06] px-2.5 text-[11px] text-zinc-100 hover:bg-white/[0.12]"
        >
          {target ? '设为镜头参考图' : '读取分镜…'}
        </Button>
      ))}
      {!proposal && canRegenerate && (
        <Button
          variant="ghost"
          size="sm"
          disabled={busy}
          onClick={() => { void prepareRegeneration() }}
          className="h-7 rounded-lg border border-white/[0.08] bg-white/[0.03] px-2.5 text-[11px] text-zinc-300 hover:border-white/[0.18] hover:bg-white/[0.08] hover:text-white"
        >
          <RefreshCw size={11} />
          <span>{hasImage ? '重新生成' : '修改提示词重生成'}</span>
        </Button>
      )}
    </>
  )

  return (
    <div className="space-y-2.5 text-xs">
      {hasImage ? (
        <GeneratedMediaPreview
          accessToken={accessToken}
          job={job}
          src={preview?.artifactUrl || job.artifactUrl}
          inline
          extraActions={inlineActions}
        />
      ) : (
        <div className="flex flex-wrap items-center gap-2">
          {inlineActions}
        </div>
      )}

      {conflicted && <p role="alert" className="text-amber-300">分镜或项目已有更新，请刷新后再设为参考图。</p>}
      {previewError && <p role="alert" className="text-red-300">{previewError}</p>}

      {proposal && (
        <form className="max-w-[420px] space-y-2 rounded-xl border border-white/[0.1] bg-[#141418] p-3" onSubmit={handleRegenerate}>
          <div className="space-y-1.5">
            <Label>画面提示词</Label>
            <Textarea
              value={prompt}
              onChange={(event) => setPrompt(event.target.value)}
              maxLength={IMAGE_PROMPT_MAX_LENGTH}
              rows={3}
              disabled={busy}
              required
            />
          </div>
          <div className="flex flex-wrap justify-end gap-2">
            <Button variant="secondary" size="sm" onClick={() => setProposal(null)} disabled={busy}>取消</Button>
            <Button type="submit" size="sm" disabled={busy || !canRegenerate || !prompt.trim()}>
              开始重新生成
            </Button>
          </div>
        </form>
      )}

      {error && !conflicted && <p role="alert" className="text-red-300">{error}</p>}
    </div>
  )
}
