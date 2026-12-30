import { useEffect, useRef, useState } from 'react'
import {
  acknowledgeUnknownJob,
  listGenerationJobs,
} from '@/api/generationApi'
import { isDuplicateRunError } from './assistantActivitySummary'
import GeneratedMediaPreview from './GeneratedMediaPreview'
import MediaLoadingPlaceholder from './MediaLoadingPlaceholder'
import { CREATIVE_PROJECT_CHANGED } from './creativeProjectEvents'
import {
  GENERATION_PAGE_SIZE,
  GENERATION_POLL_MS,
  isGenerating,
} from '@/constants/generation'
import { Button } from '@/components/ui/button'

interface GenerationJobsPanelProps {
  accessToken: string
  projectId: number | string
  runId: string
  wakeSequence?: number
  pendingImage?: boolean
  /** 外层 Run 已展示的错误信息，用于过滤重复的作业级失败横幅。 */
  runErrorMessage?: string | null
}

export default function GenerationJobsPanel({
  accessToken,
  projectId,
  runId,
  wakeSequence = 0,
  pendingImage = false,
  runErrorMessage = null,
}: GenerationJobsPanelProps) {
  const [jobs, setJobs] = useState<any[]>([])
  const [cursors, setCursors] = useState<Array<number | string | null>>([null])
  const [error, setError] = useState('')
  const scope = useRef(0)
  const refreshRef = useRef<(() => Promise<void>) | null>(null)
  const pendingRef = useRef(pendingImage)
  pendingRef.current = pendingImage
  const cursor = cursors.at(-1)

  useEffect(() => {
    setCursors([null]); setJobs([])
  }, [accessToken, projectId, runId])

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
          projectId, runId, beforeId: cursor,
        })
        if (scope.current === expected) {
          setJobs(result); setError('')
          const shouldContinue =
            (pendingRef.current && !result.length)
            || result.some((job: any) => isGenerating(job.status))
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
  }, [accessToken, projectId, runId, cursor])

  useEffect(() => {
    if (wakeSequence || pendingImage) void refreshRef.current?.()
  }, [wakeSequence, pendingImage])

  if (runId && !jobs.length && !error && cursors.length === 1) {
    if (!pendingImage) return null
    return <MediaLoadingPlaceholder status="QUEUED" />
  }

  const seenErrors = new Set<string>()
  const visibleEntries = jobs
    .map((job) => {
      const normalizedError = job.status === 'FAILED' ? (job.errorMessage?.trim() || '') : ''
      const showJobError = Boolean(
        normalizedError
          && !isDuplicateRunError(normalizedError, runErrorMessage)
          && !seenErrors.has(normalizedError),
      )
      if (showJobError) seenErrors.add(normalizedError)
      const inProgress = isGenerating(job.status)
      const hasVisibleContent = Boolean(
        inProgress
          || showJobError
          || job.status === 'CANCELLED'
          || job.status === 'UNKNOWN'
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
        <div className="space-y-3">
          {visibleEntries.map(({ job, showJobError }) => (
            <GenerationResultItem
              key={job.jobId}
              job={job}
              showJobError={showJobError}
              accessToken={accessToken}
              onChanged={() => { void refreshRef.current?.() }}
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
}: {
  job: any
  showJobError: boolean
  accessToken: string
  onChanged: () => void
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const act = async (operation: () => Promise<unknown>) => {
    setBusy(true); setError('')
    try { await operation(); onChanged() }
    catch (failure) { setError(failure instanceof Error ? failure.message : String(failure)) }
    finally { setBusy(false) }
  }

  const inProgress = isGenerating(job.status)
  if (inProgress) {
    return (
      <div className="space-y-2">
        <MediaLoadingPlaceholder
          status={job.status}
          progress={job.progress}
          note={job.errorMessage}
        />
        {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
      </div>
    )
  }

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

      {job.artifactUrl && (
        <GeneratedMediaPreview
          accessToken={accessToken}
          job={job}
          src={job.artifactUrl}
        />
      )}

      {job.status === 'UNKNOWN' && (
        <div className="flex max-w-[460px] flex-wrap items-center justify-between gap-2 rounded-xl border border-amber-500/30 bg-amber-500/10 p-3">
          <div className="min-w-0 space-y-1 break-words leading-relaxed">
            <strong className="font-medium text-amber-200">待核对供应商订单</strong>
            {job.errorMessage && <p className="text-zinc-300">{job.errorMessage}</p>}
            <p className="text-zinc-400">到达模型时限后会自动结束本地等待。关闭等待不会取消供应商订单或重新提交。</p>
          </div>
          <Button
            variant="secondary"
            size="sm"
            disabled={busy}
            onClick={() => { void act(() => acknowledgeUnknownJob(accessToken, job.jobId, '已核对供应商订单')) }}
          >
            已核对，关闭等待
          </Button>
        </div>
      )}

      {error && <p role="alert" className="text-xs text-red-300">{error}</p>}
    </div>
  )
}
