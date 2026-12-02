import { useEffect, useRef, useState, type FormEvent } from 'react'
import { adoptGeneratedArtifact, previewArtifactAdoption } from '@/api/generationApi'
import { getCreativeChangeSet } from '@/api/creativeChangeSetApi'
import { REVISION_CONFLICT_CODE } from '@/constants/changeSet'
import { IMAGE_PROMPT_MAX_LENGTH } from '@/constants/generation'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import MediaImage from './MediaImage'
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

/** 在任务结果中展示采用前的参考图及重生成表单，写入时使用已展示的项目版本。 */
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
    } catch (failure: any) {
      setError(failure?.message || String(failure))
      if (failure?.code === REVISION_CONFLICT_CODE) setConflicted(true)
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

  return (
    <section aria-label="图片生成结果" className="space-y-3 rounded-xl border border-white/[0.09] bg-[#16161a] p-3.5 text-xs">
      <div>
        <strong className="block text-zinc-100">
          {!hasImage ? '要重新生成这张图吗？' : isCurrent ? '已设为当前参考图' : '将这张图设为当前分镜的参考图？'}
        </strong>
        {target && <small className="text-[11px] text-zinc-500">分镜 #{target.shotId} · {target.title}</small>}
      </div>

      {hasImage && (
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          {!isCurrent && target?.imageUrl && (
            <div className="space-y-1">
              <small className="block text-[11px] text-zinc-500">当前参考图</small>
              <div className="grid min-h-28 place-items-center overflow-hidden rounded-lg border border-white/[0.08] bg-[#0b0b0d]">
                <MediaImage src={target.imageUrl} alt="当前分镜参考图" showErrorText className="max-h-48 object-contain" />
              </div>
            </div>
          )}
          <div className="space-y-1">
            <small className="block text-[11px] text-zinc-500">{isCurrent ? '当前参考图' : '新生成的图片'}</small>
            <GeneratedMediaPreview accessToken={accessToken} job={job} src={preview?.artifactUrl || job.artifactUrl} />
          </div>
        </div>
      )}

      {conflicted && <p role="alert" className="text-amber-300">分镜或项目已有更新。刷新参考图后再确认。</p>}
      {previewError && <p role="alert" className="text-red-300">{previewError}</p>}

      <div className="flex flex-wrap gap-2">
        {hasImage && ((conflicted || previewError) ? (
          <Button size="sm" disabled={busy} onClick={refreshPreview}>刷新参考图</Button>
        ) : !isCurrent ? (
          <Button size="sm" disabled={!target || busy} onClick={() => { void apply() }}>
            {target ? '设为当前分镜参考图' : '正在读取分镜…'}
          </Button>
        ) : null)}
        {!proposal && (
          <Button variant="secondary" size="sm" disabled={busy || !canRegenerate} onClick={() => { void prepareRegeneration() }}>
            重新生成
          </Button>
        )}
      </div>

      {proposal && (
        <form className="space-y-2.5 border-t border-white/[0.08] pt-3" onSubmit={handleRegenerate}>
          <div className="space-y-1.5">
            <Label>下一张图的画面提示词</Label>
            <Textarea
              value={prompt}
              onChange={(event) => setPrompt(event.target.value)}
              maxLength={IMAGE_PROMPT_MAX_LENGTH}
              rows={3}
              disabled={busy}
              required
            />
          </div>
          <small className="block text-[11px] text-zinc-500">
            沿用 {proposal.proposed?.model} 和原尺寸。新提案仍需确认后才会生成。
          </small>
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" size="sm" onClick={() => setProposal(null)} disabled={busy}>取消</Button>
            <Button type="submit" size="sm" disabled={busy || !canRegenerate || !prompt.trim()}>
              创建新一轮图片提案
            </Button>
          </div>
        </form>
      )}

      {error && !conflicted && <p role="alert" className="text-red-300">{error}</p>}
    </section>
  )
}
