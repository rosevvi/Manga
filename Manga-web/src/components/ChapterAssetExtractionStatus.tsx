import { useEffect, useRef } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { LoaderCircle, RotateCcw, ScanText } from 'lucide-react'
import { getChapterExtraction, type ChapterAssetAttempt } from '@/api/projectAssetApi'
import { createManualRun } from '@/api/creativeRunApi'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '@/constants/creative'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { CHAPTER_EXTRACTION_STARTED } from './creativeTaskEvents'
import { toast } from '@/stores/toastStore'
import { queryKeys } from '@/lib/queryClient'
import { getErrorCode, getErrorMessage, getErrorStatus } from '@/lib/errors'
import { Button } from './ui/button'

const active = (attempt?: ChapterAssetAttempt | null) => !!attempt && !CREATIVE_TERMINAL_STATUSES.has(attempt.status)

export function useChapterExtraction(
  accessToken: string, projectId: number | string, chapterId: number | string,
  ready: boolean, onComplete: () => void | Promise<void>,
) {
  const client = useQueryClient()
  const key = queryKeys.projects.chapterExtraction(projectId, chapterId)
  const query = useQuery({
    queryKey: key,
    queryFn: () => getChapterExtraction(accessToken, projectId, chapterId),
    refetchOnMount: 'always',
    refetchInterval: ({ state }) => state.status !== 'error' && active(state.data) ? 3000 : false,
    retry: (count, error) => {
      const status = getErrorStatus(error) ?? 0
      return count < 3 && (error instanceof TypeError || status === 429 || status >= 500)
    },
  })
  const { refetch, data: attempt } = query
  // 首稿和识别任务同时提交，编剧完成时重新读取，即使之前缓存的是空值。
  useEffect(() => {
    if (ready) void refetch()
  }, [ready, refetch])
  useEffect(() => {
    const onRetry = (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (String(detail?.projectId) === String(projectId) && String(detail?.chapterId) === String(chapterId)) void refetch()
    }
    window.addEventListener(CHAPTER_EXTRACTION_STARTED, onRetry)
    return () => window.removeEventListener(CHAPTER_EXTRACTION_STARTED, onRetry)
  }, [projectId, chapterId, refetch])

  const lastCheckpoint = useRef('')
  useEffect(() => {
    if (!attempt || (!attempt.progress?.identifiedAt && attempt.status !== 'COMPLETED')) return
    const checkpoint = [attempt.runId, attempt.status, attempt.progress?.designDone].join('/')
    if (lastCheckpoint.current === checkpoint) return
    lastCheckpoint.current = checkpoint
    void onComplete()
    if (attempt.status === 'COMPLETED') notifyCreativeProjectChanged(projectId)
  }, [attempt, onComplete, projectId])

  const submit = useMutation({
    mutationFn: () => createManualRun(accessToken, {
      projectId,
      requestId: globalThis.crypto.randomUUID(),
      operationType: CREATIVE_OPERATION.EXTRACT_CHAPTER_ASSETS,
      permissionPolicy: CREATIVE_PERMISSION.AUTOMATION,
      target: { resourceType: CREATIVE_RESOURCE.CHAPTER, resourceId: chapterId },
      instruction: '识别当前章节资产并补充视觉设定。',
    }),
    onSuccess: run => {
      client.setQueryData(key, { runId: run.runId, status: run.status || 'PENDING' })
      void refetch()
    },
    onError: failure => {
      if (getErrorCode(failure) === 'ACTIVE_RUN_CONFLICT') void refetch()
      else toast.error(getErrorMessage(failure))
    },
  })
  return {
    attempt, running: submit.isPending || active(attempt), loading: query.isPending,
    unavailable: query.isError,
    refresh: refetch,
    start: () => submit.mutate(),
  }
}

export default function ChapterAssetExtractionStatus({ task, disabled, version }: {
  task: ReturnType<typeof useChapterExtraction>
  disabled: boolean
  version: number
}) {
  const { attempt, running } = task
  if (task.unavailable) {
    return (
      <Button variant="secondary" size="sm" onClick={() => void task.refresh()}>
        <RotateCcw size={14} />刷新状态
      </Button>
    )
  }
  const progress = attempt?.progress
  const stale = progress && progress.storyVersion !== version
  const identified = progress?.identifiedAt && !stale
  const resume = identified && !progress.finishedAt && !running
  return (
    <>
      <Button variant="secondary" size="sm" disabled={disabled || task.loading || running} aria-busy={running}
        title={disabled ? '请先完成剧本优化或选择按原文制作' : undefined} onClick={task.start}>
        {running ? <LoaderCircle size={14} className="animate-spin" /> :
          attempt ? <RotateCcw size={14} /> : <ScanText size={14} />}
        {running ? identified ? '设定中' : '识别中' : resume ? '继续设定' : attempt ? '重新识别' : '识别资产'}
      </Button>
      {stale && !disabled && !running ? (
        <span className="text-xs text-zinc-400">制作稿已更新，可重新识别</span>
      ) : null}
    </>
  )
}
