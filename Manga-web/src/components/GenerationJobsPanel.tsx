import { useEffect, useRef, useState } from 'react'
import {
  acknowledgeUnknownJob,
  adoptGeneratedArtifact,
  listGenerationJobs,
  previewArtifactAdoption,
} from '@/api/generationApi'
import { isDuplicateRunError } from './assistantActivitySummary'
import MediaImage from './MediaImage'
import GeneratedMediaPreview from './GeneratedMediaPreview'
import MediaLoadingPlaceholder from './MediaLoadingPlaceholder'
import TaskImageResultActions from './TaskImageResultActions'
import { CREATIVE_PROJECT_CHANGED, notifyCreativeProjectChanged } from './creativeProjectEvents'
import { CHANGE_SET_KIND, REVISION_CONFLICT_CODE } from '@/constants/changeSet'
import { getErrorCode, getErrorMessage } from '@/lib/errors'
import {
  GENERATION_PAGE_SIZE,
  GENERATION_POLL_MS,
  GENERATION_TERMINAL,
} from '@/constants/generation'
import { Button } from '@/components/ui/button'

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
  /** 媒体作业尚未落库前优先显示的占位类型（图片点阵流光 / 视频柔焦渐变）。 */
  pendingMediaKind?: 'IMAGE' | 'VIDEO' | null
  /** 外层 Run 已展示的错误信息，用于过滤重复的作业级失败横幅。 */
  runErrorMessage?: string | null
  onImageRegenerate?: (proposal: any, job: any, prompt: string) => Promise<void>
  canRegenerate?: boolean
  onAdopted?: () => void
}

/** 直接展示图片与视频产物及现代加载占位态，不堆砌作业标题、耗时或内部调试记录。 */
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
  pendingMediaKind = null,
  runErrorMessage = null,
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
  const pendingRef = useRef(pendingMediaKind)
  pendingRef.current = pendingMediaKind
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
          const shouldContinue =
            ((waiting.current || Boolean(pendingRef.current)) && !result.length)
            || result.some((job: any) => !GENERATION_TERMINAL.has(job.status))
          if (shouldContinue) {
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
    if (wakeSequence || waitingForJob || pendingMediaKind) void refreshRef.current?.()
  }, [wakeSequence, waitingForJob, pendingMediaKind])

  if (runId && !jobs.length && !error && cursors.length === 1) {
    if (!pendingMediaKind) return null
    return <MediaLoadingPlaceholder kind={pendingMediaKind} status="QUEUED" />
  }

  const displayedJobs = compact ? jobs.filter((job) => job.artifactUrl).slice(0, 3) : jobs
  const seenErrors = new Set<string>()
  const visibleEntries = displayedJobs
    .map((job) => {
      const normalizedError = job.status === 'FAILED' ? (job.errorMessage?.trim() || '') : ''
      const showJobError = Boolean(
        normalizedError
          && !isDuplicateRunError(normalizedError, runErrorMessage)
          && !seenErrors.has(normalizedError),
      )
      if (showJobError) seenErrors.add(normalizedError)
      const video = job.mediaKind === CHANGE_SET_KIND.VIDEO_GENERATION
      const shotImage = !video && job.shotId != null
      const inProgress = !GENERATION_TERMINAL.has(job.status)
      const inlineImage = Boolean(shotImage && onImageRegenerate && (job.artifactUrl || job.status === 'FAILED'))
      const hasVisibleContent = Boolean(
        inProgress
          || showJobError
          || job.status === 'CANCELLED'
          || job.status === 'UNKNOWN'
          || inlineImage
          || job.artifactUrl,
      )
      return { job, showJobError, hasVisibleContent }
    })
    .filter((entry) => entry.hasVisibleContent)

  if (!visibleEntries.length && !error && cursors.length === 1) {
    return null
  }

  return (
    <div className="space-y-3 text-xs">
      {visibleEntries.length > 0 && (
        <div className={compact ? 'grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3' : 'space-y-3'}>
          {visibleEntries.map(({ job, showJobError }) => (
            <GenerationResultItem
              key={job.jobId}
              job={job}
              showJobError={showJobError}
              accessToken={accessToken}
              onChanged={() => { void refreshRef.current?.() }}
              onAdopted={onAdopted}
              onImageRegenerate={onImageRegenerate}
              canRegenerate={canRegenerate}
            />
          ))}
        </div>
      )}

      {(cursors.length > 1 || jobs.length === GENERATION_PAGE_SIZE) && (
        <div className="flex flex-wrap gap-2">
          {cursors.length > 1 && (
            <Button variant="secondary" size="sm" onClick={() => setCursors((v) => v.slice(0, -1))}>
              较新内容
            </Button>
          )}
          {jobs.length === GENERATION_PAGE_SIZE && (
            <Button variant="secondary" size="sm" onClick={() => setCursors((v) => [...v, jobs.at(-1).id])}>
              更早内容
            </Button>
          )}
        </div>
      )}

      {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
    </div>
  )
}

function GenerationResultItem({
  job,
  showJobError,
  accessToken,
  onChanged,
  onImageRegenerate,
  canRegenerate,
  onAdopted,
}: {
  job: any
  showJobError: boolean
  accessToken: string
  onChanged: () => void
  onImageRegenerate?: (proposal: any, job: any, prompt: string) => Promise<void>
  canRegenerate: boolean
  onAdopted?: () => void
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [adoption, setAdoption] = useState<any>(null)
  const [adoptionConflict, setAdoptionConflict] = useState(false)
  const mounted = useRef(true)

  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])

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
    } catch (failure: unknown) {
      if (mounted.current) {
        setError(getErrorMessage(failure))
        if (getErrorCode(failure) === REVISION_CONFLICT_CODE) setAdoptionConflict(true)
      }
    } finally {
      if (mounted.current) setBusy(false)
    }
  }

  const video = job.mediaKind === CHANGE_SET_KIND.VIDEO_GENERATION
  const mediaKind: 'IMAGE' | 'VIDEO' = video ? 'VIDEO' : 'IMAGE'
  const shotImage = !video && job.shotId != null
  const inProgress = !GENERATION_TERMINAL.has(job.status)
  const inlineImage = Boolean(shotImage && onImageRegenerate && (job.artifactUrl || job.status === 'FAILED'))

  // 生成中：直接展示图片点阵流光 / 视频柔焦渐变占位卡片
  if (inProgress) {
    return (
      <div className="space-y-2">
        <MediaLoadingPlaceholder
          kind={mediaKind}
          status={job.status}
          progress={job.progress}
          note={job.cancelRequested && job.provider === 'VECTRON_MINIMAX'
            ? job.errorMessage || '已请求停止，正在确认 Vectron 任务状态'
            : job.errorMessage}
        />
        {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
      </div>
    )
  }

  // 已完成：直接展示图片或视频，无多余技术卡片包装
  return (
    <div className="space-y-2.5">
      {showJobError && job.errorMessage && (
        <p role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
          {job.errorMessage}
        </p>
      )}

      {job.status === 'CANCELLED' && (
        <p className="text-xs text-zinc-400">{job.errorMessage || '已停止生成'}</p>
      )}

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
        <GeneratedMediaPreview
          accessToken={accessToken}
          job={job}
          src={job.artifactUrl}
          video={video}
          inline
          extraActions={shotImage ? (
            <Button
              variant="ghost"
              size="sm"
              disabled={busy}
              onClick={() => { void previewAdoption() }}
              className="h-7 rounded-lg border border-white/[0.12] bg-white/[0.06] px-2.5 text-[11px] text-zinc-100 hover:bg-white/[0.12]"
            >
              设为镜头参考图
            </Button>
          ) : undefined}
        />
      )}

      {adoption && (
        <section aria-label="确认采用图片" className="max-w-[460px] space-y-2.5 rounded-xl border border-white/[0.12] bg-[#141418] p-3">
          <strong className="block text-zinc-100">替换镜头「{adoption.target.title}」的参考图</strong>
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
          {adoptionConflict && <p role="alert" className="text-amber-300">项目已被修改，请重新预览后确认。</p>}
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

      {job.status === 'UNKNOWN' && (
        <div className="flex max-w-[460px] flex-wrap items-center justify-between gap-2 rounded-xl border border-amber-500/30 bg-amber-500/10 p-3">
          <p className="text-amber-200">该历史任务处于异常状态，可直接关闭释放队列。</p>
          <Button
            variant="secondary"
            size="sm"
            disabled={busy}
            onClick={() => { void act(() => acknowledgeUnknownJob(accessToken, job.jobId, '关闭历史异常任务')) }}
          >
            关闭异常任务
          </Button>
        </div>
      )}

      {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
    </div>
  )
}
