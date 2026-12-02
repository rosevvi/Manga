import { useState } from 'react'
import { decideRepair } from '@/api/creativeRunApi'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/textarea'

const STATUS: Record<string, string> = {
  PENDING: '等待确认修订',
  CONFIRMED: '已授权修订',
  STOPPED: '已结束',
  EXPIRED: '确认已过期',
  CONFLICTED: '内容版本已变化',
}

interface CreativeRepairPanelProps {
  accessToken: string
  runId: string
  decisions: any[]
  onChanged: () => void | Promise<void>
}

/** 确认只创建下一轮候选；正式保存仍由 ChangeSet 审批完成。 */
export default function CreativeRepairPanel({
  accessToken,
  runId,
  decisions,
  onChanged,
}: CreativeRepairPanelProps) {
  const [comments, setComments] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const decide = async (decision: any, action: 'CONFIRM_REPAIR' | 'STOP') => {
    setBusy(true); setError('')
    try {
      await decideRepair(accessToken, runId, decision.decisionId, {
        requestId: crypto.randomUUID(),
        action,
        comment: comments[decision.decisionId] || null,
      })
      await onChanged()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setBusy(false)
    }
  }

  if (!decisions.length) return null

  return (
    <section aria-label="修订确认" className="space-y-3 text-xs">
      {decisions.map((decision) => (
        <article
          key={decision.decisionId}
          className="space-y-3 rounded-xl border border-amber-500/30 bg-[#141418] p-3.5"
        >
          <header className="flex flex-wrap items-center justify-between gap-2">
            <strong className="text-zinc-100">
              第 {decision.round} 轮评审 · {STATUS[decision.status] ?? decision.status}
            </strong>
            <small className="text-[11px] text-zinc-500">修订候选，不直接保存到项目</small>
          </header>

          {decision.issues?.length > 0 && (
            <ul className="list-disc space-y-1 pl-4 text-zinc-300">
              {decision.issues.map((issue: string, index: number) => <li key={index}>{issue}</li>)}
            </ul>
          )}

          <details className="rounded-lg border border-white/[0.08] bg-[#0e0e11] p-2.5">
            <summary className="cursor-pointer font-medium text-zinc-200">查看候选草稿</summary>
            <div className="mt-2.5 space-y-2">
              {decision.candidate?.shots ? decision.candidate.shots.map((shot: any, index: number) => (
                <article key={index} className="space-y-1 rounded-lg border border-white/[0.06] bg-[#151519] p-2.5">
                  <strong className="block text-zinc-100">{index + 1}. {shot.title}</strong>
                  <small className="block text-[11px] text-zinc-500">
                    {shot.sceneName} · {shot.shotType} · {shot.durationSeconds} 秒
                  </small>
                  <p className="text-zinc-200">{shot.content}</p>
                  {shot.dialogue && <p className="text-zinc-400">对白 · {shot.dialogue}</p>}
                </article>
              )) : (
                <div className="space-y-1">
                  <strong className="block text-zinc-100">{decision.candidate?.title}</strong>
                  <p className="whitespace-pre-wrap text-zinc-300">
                    {decision.candidate?.rawContent || decision.candidate?.synopsis || '本轮没有可展示的候选正文。'}
                  </p>
                </div>
              )}
            </div>
          </details>

          {decision.status === 'PENDING' && (
            <div className="space-y-2.5">
              <p className="text-[11px] text-zinc-400">
                等待确认期间暂停执行计时。最迟确认：{decision.expiresAt?.replace('T', ' ')}
              </p>
              <Textarea
                aria-label="补充修订意见"
                maxLength={2000}
                rows={3}
                placeholder="可补充希望调整的内容…"
                value={comments[decision.decisionId] || ''}
                onChange={(event) => setComments((c) => ({ ...c, [decision.decisionId]: event.target.value }))}
              />
              <div className="flex flex-wrap gap-2">
                <Button size="sm" disabled={busy} onClick={() => { void decide(decision, 'CONFIRM_REPAIR') }}>
                  确认修订
                </Button>
                <Button variant="secondary" size="sm" disabled={busy} onClick={() => { void decide(decision, 'STOP') }}>
                  结束任务
                </Button>
              </div>
            </div>
          )}

          {decision.status === 'CONFLICTED' && (
            <p role="alert" className="text-amber-300">
              项目或章节已变化，请通过任务顶部“重新生成”入口基于最新内容开始。
            </p>
          )}
        </article>
      ))}
      {error && <p role="alert" className="text-red-300">{error}</p>}
    </section>
  )
}
