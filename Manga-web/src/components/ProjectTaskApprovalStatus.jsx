import { useEffect, useState } from 'react'
import { ChevronRight } from 'lucide-react'
import { getCreativeRun, getCreativeRunGraph } from '../api/creativeRunApi'
import { APPROVAL_POLL_MS, CREATIVE_TERMINAL_STATUSES } from '../constants/changeSet'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { openCreativeTask, RUN_STATUS_LABEL } from './creativeTaskEvents'

const STATUS_RETRY_LIMIT = 3

/** 审批只确认任务已提交，识别是否成功以任务自己的运行状态为准。 */
export default function ProjectTaskApprovalStatus({ accessToken, taskRunId, projectId, onOpenTask }) {
  const [run, setRun] = useState(null)
  const [summary, setSummary] = useState('')
  const [error, setError] = useState('')
  const [reload, setReload] = useState(0)

  useEffect(() => {
    let active = true
    let timer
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
      } catch (failure) {
        if (!active) return
        setError(failure.message)
        const recoverable = failure instanceof TypeError || failure.status === 429 || failure.status >= 500
        if (recoverable && ++failures <= STATUS_RETRY_LIMIT) timer = window.setTimeout(check, APPROVAL_POLL_MS)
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
    void getCreativeRunGraph(accessToken, taskRunId).then((graph) => {
      if (active) setSummary(graph.nodes.find((node) => node.parentStepId == null)?.resultSummary || '')
    }).catch((failure) => {
      if (active) setError(failure.message)
    })
    return () => { active = false }
  }, [accessToken, taskRunId, completed, reload])

  const openTask = () => {
    if (onOpenTask) onOpenTask(taskRunId)
    else openCreativeTask(taskRunId, projectId)
  }

  return <div className="creative-project-task-status">
    <div role="status" aria-live="polite">
      <p>任务状态 · {RUN_STATUS_LABEL[run?.status] || '正在读取'}</p>
      {completed && summary && <p>{summary}</p>}
    </div>
    {run?.errorMessage && <p role="alert">{run.errorMessage}</p>}
    {error && <p role="alert">{error}</p>}
    <div className="creative-project-task-actions">
      <button className="workspace-secondary" type="button" onClick={openTask}>查看任务详情 <ChevronRight size={14} aria-hidden="true" /></button>
      {error && <button className="workspace-secondary" type="button" onClick={() => setReload((value) => value + 1)}>刷新状态</button>}
    </div>
  </div>
}
