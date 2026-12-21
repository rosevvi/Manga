import { useEffect, useState } from 'react'
import { ChevronRight } from 'lucide-react'
import { getCreativeRun, getCreativeRunGraph } from '@/api/creativeRunApi'
import { APPROVAL_POLL_MS, CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { openCreativeTask, RUN_STATUS_LABEL } from './creativeTaskEvents'
import { Button } from '@/components/ui/button'
import { getErrorMessage, getErrorStatus } from '@/lib/errors'

const STATUS_RETRY_LIMIT = 3

interface ProjectTaskApprovalStatusProps {
  accessToken: string
  taskRunId: string
  projectId: number | string
  onOpenTask?: (runId: string) => void
}

/** 审批只确认任务已提交，识别是否成功以任务自己的运行状态为准。 */
export default function ProjectTaskApprovalStatus({
  accessToken,
  taskRunId,
  projectId,
  onOpenTask,
}: ProjectTaskApprovalStatusProps) {
  const [run, setRun] = useState<any>(null)
  const [summary, setSummary] = useState('')
  const [error, setError] = useState('')
  const [reload, setReload] = useState(0)

  useEffect(() => {
    let active = true
    let timer: number | undefined
    let failures = 0

    async function check() {
      try {
        const next = await getCreativeRun(accessToken, taskRunId)
        if (!active) return
        failures = 0
        setRun(next)
        setError('')
        if (!CREATIVE_TERMINAL_STATUSES.has(next.status)) {
          timer = window.setTimeout(check, APPROVAL_POLL_MS)
        } else if (next.status === 'COMPLETED') {
          notifyCreativeProjectChanged(projectId)
        }
      } catch (failure: unknown) {
        if (!active) return
        setError(getErrorMessage(failure))
        const status = getErrorStatus(failure) ?? 0
        const recoverable = failure instanceof TypeError || status === 429 || status >= 500
        if (recoverable && ++failures <= STATUS_RETRY_LIMIT) {
          timer = window.setTimeout(check, APPROVAL_POLL_MS)
        }
      }
    }

    setError('')
    void check()
    return () => { active = false; window.clearTimeout(timer) }
  }, [accessToken, taskRunId, projectId, reload])

  const completed = run?.status === 'COMPLETED'
  useEffect(() => {
    if (!completed) return undefined
    let active = true
    void getCreativeRunGraph(accessToken, taskRunId)
      .then((graph) => {
        if (active) setSummary(graph.nodes.find((node: any) => node.parentStepId == null)?.resultSummary || '')
      })
      .catch((failure: Error) => { if (active) setError(failure.message) })
    return () => { active = false }
  }, [accessToken, taskRunId, completed, reload])

  const openTask = () => {
    if (onOpenTask) onOpenTask(taskRunId)
    else openCreativeTask(taskRunId, projectId)
  }

  return (
    <div className="space-y-2 rounded-xl border border-white/[0.08] bg-[#101013] p-3 text-xs">
      <div role="status" aria-live="polite" className="space-y-1">
        <p className="font-medium text-zinc-200">
          任务状态 · {(RUN_STATUS_LABEL as Record<string, string>)[run?.status] || '正在读取'}
        </p>
        {completed && summary && <p className="text-zinc-300">{summary}</p>}
      </div>
      {run?.errorMessage && <p role="alert" className="text-red-300">{run.errorMessage}</p>}
      {error && <p role="alert" className="text-red-300">{error}</p>}
      <div className="flex flex-wrap gap-2">
        <Button variant="secondary" size="sm" onClick={openTask}>
          <span>查看任务详情</span>
          <ChevronRight size={13} aria-hidden="true" />
        </Button>
        {error && (
          <Button variant="outline" size="sm" onClick={() => setReload((v) => v + 1)}>
            刷新状态
          </Button>
        )}
      </div>
    </div>
  )
}
