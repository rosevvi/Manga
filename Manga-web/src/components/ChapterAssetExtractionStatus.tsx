import { useEffect, useRef, useState } from 'react'
import { ChevronRight, RotateCcw, ScanText } from 'lucide-react'
import { getChapterExtraction } from '@/api/projectAssetApi'
import { createManualRun } from '@/api/creativeRunApi'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '@/constants/creative'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { CHAPTER_EXTRACTION_STARTED, openCreativeTask, RUN_STATUS_LABEL } from './creativeTaskEvents'
import { queryClient, queryKeys } from '@/lib/queryClient'
import { cn } from '@/lib/utils'

const STATUS_POLL_INTERVAL_MS = 3000
const STATUS_RETRY_INTERVAL_MS = 5000
const STATUS_RETRY_LIMIT = 3

interface ChapterAssetExtractionStatusProps {
  accessToken: string
  projectId: number | string
  chapterId: number | string
  onComplete: () => void | Promise<void>
}

/** 跟踪本章持久化识别任务，在提交完成后刷新资产和章节摘要（按钮高度严格控制在 28px 以适配紧凑头部）。 */
export default function ChapterAssetExtractionStatus({
  accessToken,
  projectId,
  chapterId,
  onComplete,
}: ChapterAssetExtractionStatusProps) {
  const initialCached = queryClient.getQueryData<any>(queryKeys.projects.chapterExtraction(projectId, chapterId))
  const [attempt, setAttempt] = useState<any>(() => initialCached ?? null)
  const [loading, setLoading] = useState(() => initialCached === undefined)
  const [starting, setStarting] = useState(false)
  const [error, setError] = useState('')
  const [reload, setReload] = useState(0)
  const completed = useRef<string | null>(initialCached?.status === 'COMPLETED' ? initialCached.runId : null)
  const sawActive = useRef<boolean>(Boolean(initialCached && !CREATIVE_TERMINAL_STATUSES.has(initialCached.status)))

  useEffect(() => {
    const onRetry = (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (String(detail?.projectId) === String(projectId) && String(detail?.chapterId) === String(chapterId)) {
        sawActive.current = true
        setReload((value) => value + 1)
      }
    }
    window.addEventListener(CHAPTER_EXTRACTION_STARTED, onRetry)
    return () => window.removeEventListener(CHAPTER_EXTRACTION_STARTED, onRetry)
  }, [projectId, chapterId])

  useEffect(() => {
    let active = true
    let timer: number | undefined
    let failedReads = 0

    async function check(force = false) {
      try {
        const latest = await queryClient.fetchQuery({
          queryKey: queryKeys.projects.chapterExtraction(projectId, chapterId),
          queryFn: () => getChapterExtraction(accessToken, projectId, chapterId),
          ...(force ? { staleTime: 0 } : {}),
        })
        if (!active) return
        failedReads = 0
        setAttempt(latest)
        setError('')
        if (latest && !CREATIVE_TERMINAL_STATUSES.has(latest.status)) {
          sawActive.current = true
          timer = window.setTimeout(() => { void check(true) }, STATUS_POLL_INTERVAL_MS)
        } else if (latest?.status === 'COMPLETED') {
          if (sawActive.current && completed.current !== latest.runId) {
            sawActive.current = false
            completed.current = latest.runId
            void onComplete()
            notifyCreativeProjectChanged(projectId)
          } else {
            completed.current = latest.runId
          }
        }
      } catch (failure: any) {
        if (!active) return
        const transient = failure instanceof TypeError || failure?.status === 429 || failure?.status >= 500
        if (transient && failedReads < STATUS_RETRY_LIMIT) {
          failedReads += 1
          setError('暂时无法读取识别状态，正在重试。')
          timer = window.setTimeout(() => { void check(true) }, STATUS_RETRY_INTERVAL_MS)
        } else {
          setError(failure?.message || String(failure))
        }
      } finally {
        if (active) setLoading(false)
      }
    }

    void check(reload > 0 || sawActive.current)
    return () => { active = false; window.clearTimeout(timer) }
  }, [accessToken, projectId, chapterId, reload, onComplete])

  async function start() {
    setStarting(true)
    setError('')
    try {
      const run = await createManualRun(accessToken, {
        projectId,
        requestId: globalThis.crypto.randomUUID(),
        operationType: CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS,
        permissionPolicy: CREATIVE_PERMISSION.AUTOMATION,
        target: { resourceType: CREATIVE_RESOURCE.CHAPTER, resourceId: chapterId },
        instruction: '识别当前章节资产并登记。',
      })
      sawActive.current = true
      queryClient.setQueryData(queryKeys.projects.chapterExtraction(projectId, chapterId), run)
      setAttempt(run)
      setReload((value) => value + 1)
    } catch (failure: any) {
      if (failure?.code === 'ACTIVE_RUN_CONFLICT') {
        sawActive.current = true
        setReload((value) => value + 1)
      }
      else setError(failure?.message || String(failure))
    } finally {
      setStarting(false)
    }
  }

  const running = Boolean(attempt && !CREATIVE_TERMINAL_STATUSES.has(attempt.status))

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap items-center gap-2">
        {attempt && (
          <button
            type="button"
            data-failed={attempt.status === 'FAILED' || undefined}
            onClick={() => openCreativeTask(attempt.runId, projectId)}
            className={cn(
              'inline-flex h-7 cursor-pointer items-center gap-1.5 rounded-lg border px-2.5 text-xs font-medium transition-colors',
              attempt.status === 'FAILED'
                ? 'border-red-500/35 bg-red-500/10 text-red-300 hover:bg-red-500/18'
                : 'border-white/[0.1] bg-[#18181c] text-zinc-200 hover:border-white/[0.18] hover:bg-[#202026]',
            )}
          >
            <ScanText size={13} aria-hidden="true" />
            <span>资产识别 · {(RUN_STATUS_LABEL as Record<string, string>)[attempt.status] ?? attempt.status}</span>
            <ChevronRight size={12} aria-hidden="true" />
          </button>
        )}

        {!running && !loading && (
          <button
            type="button"
            disabled={starting}
            onClick={() => { void start() }}
            className="inline-flex h-7 cursor-pointer items-center gap-1.5 rounded-lg bg-white px-2.5 text-xs font-medium text-zinc-950 transition-all hover:bg-zinc-200 active:scale-[0.985] disabled:opacity-45"
          >
            {attempt ? <RotateCcw size={12} aria-hidden="true" /> : <ScanText size={12} aria-hidden="true" />}
            <span>{attempt ? '重新识别' : '识别章节资产'}</span>
          </button>
        )}
      </div>

      <div aria-live="polite">
        {running && attempt.status !== 'CANCEL_REQUESTED' && (
          <p className="text-xs text-zinc-400">
            {attempt.status === 'QUEUED' ? '章节资产识别已排队。' : 'AI 正在识别本章的角色、场景和道具。'}
            完成后会自动更新本页。
          </p>
        )}
      </div>

      {(error || attempt?.errorMessage) && (
        <p
          role="alert"
          className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300"
        >
          <span>{error || attempt.errorMessage}</span>
          {error && (
            <button
              type="button"
              onClick={() => setReload((value) => value + 1)}
              className="cursor-pointer rounded-md border border-white/15 bg-white/10 px-2 py-0.5 text-[11px] text-zinc-100 hover:bg-white/15"
            >
              刷新状态
            </button>
          )}
        </p>
      )}
    </div>
  )
}
