import { useEffect, useRef, useState } from 'react'
import { cancelCreativeStep, getCreativeRunGraph } from '@/api/creativeRunApi'
import { APPROVAL_POLL_MS, CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import {
  AGENT_PROFILE_LABEL,
  CREATIVE_PLAN_STATUS_LABEL,
  CREATIVE_STEP_STATUS_LABEL,
  CREATIVE_STEP_TERMINAL,
} from '@/constants/collaboration'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'

interface CreativeRunGraphProps {
  accessToken: string
  runId: string
  snapshot?: any
}

/** 通过持久化快照恢复协作树和依赖；有界轮询补偿断线，不拼接内部 Agent 文本。 */
export default function CreativeRunGraph({ accessToken, runId, snapshot }: CreativeRunGraphProps) {
  const [graph, setGraph] = useState<any>(null)
  const [error, setError] = useState('')
  const [stopping, setStopping] = useState(false)
  const scope = useRef(0)

  useEffect(() => {
    if (snapshot) { setGraph(snapshot); return undefined }
    if (!runId) return undefined
    scope.current += 1
    let stopped = false
    let timer: number | undefined
    setGraph(null); setError(''); setStopping(false)
    const refresh = async () => {
      try {
        const latest = await getCreativeRunGraph(accessToken, runId)
        if (stopped) return
        setGraph(latest); setError('')
        if (!CREATIVE_TERMINAL_STATUSES.has(latest.status)) {
          timer = window.setTimeout(refresh, APPROVAL_POLL_MS)
        }
      } catch (failure) {
        if (!stopped) {
          setError(failure instanceof Error ? failure.message : String(failure))
          timer = window.setTimeout(refresh, APPROVAL_POLL_MS)
        }
      }
    }
    void refresh()
    return () => { stopped = true; scope.current += 1; window.clearTimeout(timer) }
  }, [accessToken, runId, snapshot])

  const stop = async (stepId: string) => {
    const expected = scope.current
    setStopping(true); setError('')
    try { await cancelCreativeStep(accessToken, runId, stepId) }
    catch (failure) { if (scope.current === expected) setError(failure instanceof Error ? failure.message : String(failure)) }
    finally { if (scope.current === expected) setStopping(false) }
  }

  const namedRoot = graph?.nodes?.some((node: any) => node.sandbox || (node.profileId && node.profileId !== node.profile))
  if (!runId || (!graph?.plans?.length && !namedRoot && !error)) return null

  const workers = graph?.nodes?.filter((node: any) => node.parentStepId && node.profile) || []
  const progressNodes = graph?.plans?.length ? workers : graph?.nodes?.filter((node: any) => node.profile) || []
  const complete = progressNodes.filter((node: any) => node.status === 'COMPLETED').length
  const labels = new Map<string, string>(
    (graph?.nodes || []).map((node: any) => [
      node.stepId,
      node.nodeKey || (AGENT_PROFILE_LABEL as Record<string, string>)[node.profile] || '汇合节点',
    ]),
  )

  return (
    <section aria-label="AI 协作计划" className="space-y-3 rounded-xl border border-white/[0.08] bg-[#141418] p-3.5 text-xs">
      <h4 className="font-semibold text-zinc-100">
        {graph?.plans?.length ? 'AI 协作' : 'Agent 执行'} · 已完成 {complete}/{progressNodes.length} 个步骤
      </h4>
      {error && <p role="alert" className="text-red-300">{error}</p>}
      {graph?.plans?.map((plan: any) => (
        <p key={plan.planId} className="text-zinc-400">
          {plan.title} · 第 {plan.round} 轮 · {(CREATIVE_PLAN_STATUS_LABEL as Record<string, string>)[plan.status] || plan.status}
        </p>
      ))}
      <ol className="space-y-2">
        {graph?.nodes?.map((node: any) => (
          <li key={node.stepId} className="space-y-1.5 rounded-xl border border-white/[0.07] bg-[#101013] p-3">
            <div className="flex items-center justify-between gap-2">
              <strong className="text-zinc-100">
                {node.displayName || (AGENT_PROFILE_LABEL as Record<string, string>)[node.profile] || '全部成功汇合'}
              </strong>
              <Badge variant={node.status === 'COMPLETED' ? 'success' : node.status === 'FAILED' ? 'destructive' : 'secondary'}>
                {(CREATIVE_STEP_STATUS_LABEL as Record<string, string>)[node.status] || node.status}
              </Badge>
            </div>
            {node.nodeKey && <small className="block text-[11px] text-zinc-500">{node.nodeKey} · 第 {node.depth} 层</small>}
            {node.profileId?.startsWith('runtime-') && <small className="block text-[11px] text-zinc-400">运行时临时专业 Agent · 只读 · 禁止继续委派</small>}
            {node.dependsOn?.length > 0 && (
              <small className="block text-[11px] text-zinc-500">
                前置：{node.dependsOn.map((id: string) => labels.get(id) || id).join('、')}
              </small>
            )}
            {node.waitingReason && <p className="text-zinc-400">{node.waitingReason}</p>}
            {node.resultSummary && <p className="text-zinc-300">{node.resultSummary}</p>}
            {node.verdict && <p className="text-zinc-300">评审：{node.verdict === 'PASS' ? '通过' : '需要修订'}</p>}
            {node.issues?.length > 0 && (
              <ul className="list-disc pl-4 text-zinc-400">
                {node.issues.map((issue: string, index: number) => <li key={index}>{issue}</li>)}
              </ul>
            )}
            {node.artifactIds?.length > 0 && <small className="block text-[11px] text-zinc-500">产物：{node.artifactIds.join('、')}</small>}
            {node.errorMessage && <p role="alert" className="text-red-300">{node.errorMessage}</p>}
            <details className="text-[11px] text-zinc-500">
              <summary className="cursor-pointer hover:text-zinc-300">步骤信息</summary>
              <small className="mt-1 block font-mono">
                {node.stepId} · {node.profileId} · v{node.profileVersion} · 代次 {node.ownerEpoch} · 尝试 {node.attemptNo}
                {node.sandbox ? ' · 只读测试' : ''}
              </small>
            </details>
            {!CREATIVE_STEP_TERMINAL.has(node.status) && !CREATIVE_TERMINAL_STATUSES.has(graph.status) && (
              <Button
                variant="destructive"
                size="sm"
                disabled={stopping || node.status === 'CANCEL_REQUESTED'}
                onClick={() => { void stop(node.stepId) }}
              >
                停止此步骤及整个任务
              </Button>
            )}
          </li>
        ))}
      </ol>
      {graph?.budget && (
        <small className="block text-[11px] text-zinc-500">
          模型执行 {graph.budget.usedInvocations}/{graph.budget.maxInvocations} 次 · 最大同时执行 {graph.budget.maxParallel} 步 · 推理轮数预留 {graph.budget.reservedTurns}/{graph.budget.maxReservedTurns}
        </small>
      )}
    </section>
  )
}
