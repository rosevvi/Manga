import { useEffect, useRef, useState } from 'react'
import { LoaderCircle, RotateCcw, ScanText } from 'lucide-react'
import { getChapterExtraction } from '@/api/projectAssetApi'
import { createManualRun } from '@/api/creativeRunApi'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '@/constants/creative'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { CHAPTER_EXTRACTION_STARTED, openCreativeTask } from './creativeTaskEvents'
import { queryClient, queryKeys } from '@/lib/queryClient'
import { getErrorCode, getErrorMessage, getErrorStatus } from '@/lib/errors'
import { Button } from './ui/button'

const STATUS_POLL_INTERVAL_MS = 3000
const STATUS_RETRY_INTERVAL_MS = 5000
const STATUS_RETRY_LIMIT = 3

interface ChapterAssetExtractionStatusProps {
  accessToken: string
  projectId: number | string
  chapterId: number | string
  disabled?: boolean
  onComplete: () => void | Promise<void>
}

/** 跟踪本章持久化识别任务，在提交完成后刷新资产和章节摘要（按钮高度严格控制在 28px 以适配紧凑头部）。 */
export default function ChapterAssetExtractionStatus({
  accessToken,
  projectId,
  chapterId,
  disabled,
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
          const shouldRefresh = sawActive.current && completed.current !== latest.runId
          sawActive.current = false
          completed.current = latest.runId
          if (shouldRefresh) {
            void onComplete()
            notifyCreativeProjectChanged(projectId)
          }
        }
      } catch (failure: unknown) {
        if (!active) return
        const status = getErrorStatus(failure) ?? 0
        const transient = failure instanceof TypeError || status === 429 || status >= 500
        if (transient && failedReads < STATUS_RETRY_LIMIT) {
          failedReads += 1
          setError('暂时无法读取识别状态，正在重试。')
          timer = window.setTimeout(() => { void check(true) }, STATUS_RETRY_INTERVAL_MS)
        } else {
          setError(getErrorMessage(failure))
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
    } catch (failure: unknown) {
      if (getErrorCode(failure) === 'ACTIVE_RUN_CONFLICT') {
        sawActive.current = true
        setReload((value) => value + 1)
      }
      else setError(getErrorMessage(failure))
    } finally {
      setStarting(false)
    }
  }

  const running = starting || Boolean(attempt && !CREATIVE_TERMINAL_STATUSES.has(attempt.status))
  return (
    <>
      <Button variant="secondary" size="sm" disabled={disabled || loading || running} aria-busy={running}
        title={disabled ? '请先完成剧本优化或选择按原文制作' : undefined}
        onClick={() => { void start() }}>
        {running ? <LoaderCircle size={14} className="animate-spin" /> :
          attempt ? <RotateCcw size={14} /> : <ScanText size={14} />}
        {running ? '识别中' : attempt ? '重新识别' : '识别资产'}
      </Button>
      {!running && (error || attempt?.errorMessage) && (
        <button type="button" role="alert" className="text-xs text-red-300"
          onClick={() => error ? setReload(value => value + 1) : openCreativeTask(attempt.runId, projectId)}>
          {error || attempt.errorMessage} · {error ? '刷新状态' : '查看任务'}
        </button>
      )}
    </>
  )
}
