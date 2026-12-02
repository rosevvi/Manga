import { useEffect, useRef, useState } from 'react'
import {
  acknowledgeUnknownJob,
  adoptGeneratedArtifact,
  cancelGenerationJob,
  listGenerationJobs,
  previewArtifactAdoption,
} from '@/api/generationApi'
import MediaImage from './MediaImage'
import GeneratedMediaPreview from './GeneratedMediaPreview'
import TaskImageResultActions from './TaskImageResultActions'
import { CREATIVE_PROJECT_CHANGED, notifyCreativeProjectChanged } from './creativeProjectEvents'
import { CHANGE_SET_KIND, REVISION_CONFLICT_CODE } from '@/constants/changeSet'
import {
  GENERATION_PAGE_SIZE,
  GENERATION_POLL_MS,
  GENERATION_STATUS_LABEL,
  GENERATION_TERMINAL,
} from '@/constants/generation'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Textarea } from '@/components/ui/textarea'

interface GenerationJobsPanelProps {
  accessToken: string
  projectId: number | string
  runId?: string
  conversationId?: string
  shotId?: number | string
  mediaType?: string
  compact?: boolean
  wakeSequence?: number
  waitingForJob?: boolean
  onImageRegenerate?: (proposal: any, job: any, prompt: string) => Promise<void>
  canRegenerate?: boolean
  onAdopted?: () => void
}

/** 所有卡片从持久化快照恢复；分页期间也轮询正在查看的页（Obsidian 纯黑卡片）。 */
export default function GenerationJobsPanel({
  accessToken,
  projectId,
  runId,
  conversationId,
  shotId,
  mediaType,
  compact = false,
  wakeSequence = 0,
  waitingForJob = false,
  onImageRegenerate,
  canRegenerate = false,
  onAdopted,
}: GenerationJobsPanelProps) {
  const [jobs, setJobs] = useState<any[]>([])
  const [cursors, setCursors] = useState<Array<number | string | null>>([null])
  const [error, setError] = useState('')
  const scope = useRef(0)
  const refreshRef = useRef<(() => Promise<void>) | null>(null)
  const waiting = useRef(waitingForJob)
  waiting.current = waitingForJob
  const cursor = cursors.at(-1)

  useEffect(() => {
    setCursors([null]); setJobs([])
  }, [accessToken, projectId, runId, conversationId, shotId, mediaType])

  useEffect(() => {
    const expected = ++scope.current
    let busy = false
    let again = false
    let timer: number | undefined
    setJobs([]); setError('')
    if (!accessToken || !projectId) return undefined

    const update = async () => {
      if (scope.current !== expected) return
      if (busy) { again = true; return }
      window.clearTimeout(timer)
      busy = true
      try {
        const result = await listGenerationJobs(accessToken, {
          projectId, runId, conversationId, beforeId: cursor, shotId, mediaType,
        })
        if (scope.current === expected) {
          setJobs(result); setError('')
          if ((waiting.current && !result.length) || result.some((job: any) => !GENERATION_TERMINAL.has(job.status))) {
            timer = window.setTimeout(update, GENERATION_POLL_MS)
          }
        }
      } catch (failure) {
        if (scope.current === expected) {
          setError(failure instanceof Error ? failure.message : String(failure))
          timer = window.setTimeout(update, GENERATION_POLL_MS)
        }
      } finally {
        busy = false
        if (again) { again = false; void update() }
      }
    }

    refreshRef.current = update
    void update()
    const changed = (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (String(detail?.projectId) === String(projectId)) void update()
    }
    window.addEventListener(CREATIVE_PROJECT_CHANGED, changed)
    return () => {
      scope.current += 1
      refreshRef.current = null
      window.clearTimeout(timer)
      window.removeEventListener(CREATIVE_PROJECT_CHANGED, changed)
    }
  }, [accessToken, projectId, runId, conversationId, cursor, shotId, mediaType])

  useEffect(() => {
    if (wakeSequence || waitingForJob) void refreshRef.current?.()
  }, [wakeSequence, waitingForJob])

  if (runId && !jobs.length && !error && cursors.length === 1) return null

  const displayedJobs = compact ? jobs.filter((job) => job.artifactUrl).slice(0, 3) : jobs

  return (
    <section aria-label="媒体生成作业" className="space-y-3 text-xs">
      {!compact && (jobs.length > 0 || error || cursors.length > 1) && (
        <h3 className="text-xs font-semibold text-zinc-200">媒体生成作业</h3>
      )}

      {displayedJobs.length > 0 ? (
        <div className={compact ? 'grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3' : 'space-y-3'}>
          {displayedJobs.map((job) => (
            <GenerationCard
              key={job.jobId}
              job={job}
              accessToken={accessToken}
              onChanged={() => { void refreshRef.current?.() }}
              onAdopted={onAdopted}
              onImageRegenerate={onImageRegenerate}
              canRegenerate={canRegenerate}
            />
          ))}
        </div>
      ) : (
        <p className="text-xs text-zinc-500">暂无生成产物。也可以在项目管理助手中申请生成。</p>
      )}

      {(cursors.length > 1 || jobs.length === GENERATION_PAGE_SIZE) && (
        <div className="flex flex-wrap gap-2">
          {cursors.length > 1 && (
            <Button variant="secondary" size="sm" onClick={() => setCursors((v) => v.slice(0, -1))}>
              较新作业
            </Button>
          )}
          {jobs.length === GENERATION_PAGE_SIZE && (
            <Button variant="secondary" size="sm" onClick={() => setCursors((v) => [...v, jobs.at(-1).id])}>
              更早作业
            </Button>
          )}
        </div>
      )}

      {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
    </section>
  )
}

function GenerationCard({
  job,
  accessToken,
  onChanged,
  onImageRegenerate,
  canRegenerate,
  onAdopted,
}: {
  job: any
  accessToken: string
  onChanged: () => void
  onImageRegenerate?: (proposal: any, job: any, prompt: string) => Promise<void>
  canRegenerate: boolean
  onAdopted?: () => void
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [checked, setChecked] = useState(false)
  const [note, setNote] = useState('')
  const [adoption, setAdoption] = useState<any>(null)
  const [adoptionConflict, setAdoptionConflict] = useState(false)
  const mounted = useRef(true)

  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])

  const elapsed = Math.max(
    0,
    Math.floor(
      ((job.finishedAt ? new Date(job.finishedAt).getTime() : Date.now())
        - new Date(job.submittedAt || job.createdAt).getTime()) / 1000,
    ),
  )

  const act = async (operation: () => Promise<unknown>) => {
    setBusy(true); setError('')
    try { await operation(); onChanged() }
    catch (failure) { setError(failure instanceof Error ? failure.message : String(failure)) }
    finally { setBusy(false) }
  }

  const previewAdoption = async () => {
    setBusy(true); setError('')
    try {
      const preview = await previewArtifactAdoption(accessToken, job.jobId)
      if (mounted.current) { setAdoption(preview); setAdoptionConflict(false) }
    } catch (failure) {
      if (mounted.current) setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      if (mounted.current) setBusy(false)
    }
  }

  const confirmAdoption = async () => {
    if (!adoption || adoptionConflict || busy) return
    setBusy(true); setError('')
    try {
      await adoptGeneratedArtifact(accessToken, job.jobId, adoption.target.projectRevision)
      notifyCreativeProjectChanged(job.projectId)
      if (mounted.current) { setAdoption(null); onChanged() }
    } catch (failure: any) {
      if (mounted.current) {
        setError(failure?.message || String(failure))
        if (failure?.code === REVISION_CONFLICT_CODE) setAdoptionConflict(true)
      }
    } finally {
      if (mounted.current) setBusy(false)
    }
  }

  const video = job.mediaKind === CHANGE_SET_KIND.VIDEO_GENERATION
  const shotImage = !video && job.shotId != null
  const inlineImage = Boolean(shotImage && onImageRegenerate && (job.artifactUrl || job.status === 'FAILED'))

  return (
    <article className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#141418] p-3.5 text-xs">
      <header className="flex items-center justify-between gap-2">
        <strong className="truncate font-semibold text-zinc-100">
          {job.shotId == null ? '资产图片' : `镜头 #${job.shotId}`} · {job.provider}
        </strong>
        <Badge variant="secondary">
          {(GENERATION_STATUS_LABEL as Record<string, string>)[job.status] || job.status}
        </Badge>
      </header>

      {job.progress != null && (
        <progress max={100} value={job.progress} aria-label={`生成进度 ${job.progress}%`} className="h-1.5 w-full overflow-hidden rounded-full" />
      )}
      <small className="block text-[11px] text-zinc-500">
        {job.progress != null ? `${job.progress}% · ` : ''}耗时 {elapsed} 秒 · 更新于 {job.updatedAt?.replace('T', ' ')}
      </small>

      {job.cancelRequested && <p className="text-zinc-400">已撤销结果采用，供应商可能继续执行。</p>}
      {job.errorMessage && <p role="status" className="text-red-300">{job.errorMessage}</p>}
      {job.reconciliationNote && <p className="text-zinc-300">核对说明：{job.reconciliationNote}</p>}

      {inlineImage && onImageRegenerate && (
        <TaskImageResultActions
          accessToken={accessToken}
          job={job}
          onRegenerate={onImageRegenerate}
          canRegenerate={canRegenerate}
          onAdopted={() => { onChanged(); onAdopted?.() }}
        />
      )}

      {job.artifactUrl && !inlineImage && (
        <GeneratedMediaPreview accessToken={accessToken} job={job} src={job.artifactUrl} video={video} />
      )}

      {job.artifactUrl && shotImage && !inlineImage && (
        <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void previewAdoption() }}>
          用作镜头图片
        </Button>
      )}

      {job.adoptedAt && (
        <small className="block text-[11px] text-zinc-500">
          最近采用：{job.adoptedAt.replace('T', ' ')} · 用户 #{job.adoptedBy}
        </small>
      )}

      {adoption && (
        <section aria-label="确认采用图片" className="space-y-2.5 rounded-xl border border-white/[0.12] bg-[#101013] p-3">
          <strong className="block text-zinc-100">替换镜头「{adoption.target.title}」的图片</strong>
          <div className="grid grid-cols-2 gap-2.5">
            <div className="space-y-1">
              <small className="text-[11px] text-zinc-500">当前图片</small>
              <div className="grid min-h-24 place-items-center overflow-hidden rounded-lg border border-white/[0.08] bg-black">
                <MediaImage src={adoption.target.imageUrl} alt="镜头当前图片" fallback={<p className="p-4 text-center text-zinc-500">暂无图片</p>} showErrorText />
              </div>
            </div>
            <div className="space-y-1">
              <small className="text-[11px] text-zinc-500">拟采用图片</small>
              <div className="grid min-h-24 place-items-center overflow-hidden rounded-lg border border-white/[0.08] bg-black">
                <MediaImage src={adoption.artifactUrl} alt="拟采用的生成图片" showErrorText />
              </div>
            </div>
          </div>
          <p className="text-[11px] text-zinc-400">
            只替换该镜头图片，不修改正文、对白或备注。预览后若项目发生变化，需要重新确认。
          </p>
          {adoptionConflict && <p role="alert" className="text-amber-300">项目已被修改，尚未采用。请重新预览最新图片。</p>}
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" size="sm" disabled={busy} onClick={() => { setAdoption(null); setAdoptionConflict(false) }}>
              取消
            </Button>
            {adoptionConflict ? (
              <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void previewAdoption() }}>
                重新预览
              </Button>
            ) : (
              <Button size="sm" disabled={busy} onClick={() => { void confirmAdoption() }}>
                确认采用
              </Button>
            )}
          </div>
        </section>
      )}

      {!GENERATION_TERMINAL.has(job.status) && !job.cancelRequested && (
        <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void act(() => cancelGenerationJob(accessToken, job.jobId)) }}>
          取消结果采用
        </Button>
      )}

      {job.status === 'UNKNOWN' && (
        <div className="space-y-2 rounded-xl border border-amber-500/30 bg-amber-500/10 p-3">
          <p className="text-amber-200">系统不会自动重新提交。请在供应商核对执行结果，再结束平台等待。</p>
          <label className="flex cursor-pointer items-center gap-2 text-zinc-200">
            <input type="checkbox" checked={checked} onChange={(event) => setChecked(event.target.checked)} />
            <span>我已核对供应商，理解此操作不会退款或远程取消</span>
          </label>
          <Textarea
            rows={2}
            maxLength={2000}
            placeholder="核对说明（请勿填写密钥）"
            value={note}
            onChange={(event) => setNote(event.target.value)}
          />
          <Button
            variant="secondary"
            size="sm"
            disabled={busy || !checked || !note.trim()}
            onClick={() => { void act(() => acknowledgeUnknownJob(accessToken, job.jobId, note)) }}
          >
            记录核对并结束等待
          </Button>
        </div>
      )}

      <details className="text-[11px] text-zinc-500">
        <summary className="cursor-pointer hover:text-zinc-300">来源记录</summary>
        <div className="mt-1.5 space-y-0.5 font-mono text-[10px]">
          <div>Run：{job.runId}</div>
          <div>Step：{job.stepId}</div>
          <div>提案：{job.changeSetId}</div>
          <div>Job：{job.jobId}</div>
        </div>
      </details>

      {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
    </article>
  )
}
