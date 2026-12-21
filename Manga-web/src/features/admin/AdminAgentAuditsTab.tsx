import { useTranslation } from 'react-i18next'
import { History } from 'lucide-react'
import { AGENT_ACTION_LABEL } from '@/constants/agentProfile'
import type { AgentAuditEntry } from '@/types/agentProfile'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'

interface AdminAgentAuditsTabProps {
  audits: AgentAuditEntry[]
  moreAudits: boolean
  busy: boolean
  onLoadMore: () => void
}

/** Agent 配置操作审计日志表格与游标分页组件。 */
export default function AdminAgentAuditsTab({
  audits,
  moreAudits,
  busy,
  onLoadMore,
}: AdminAgentAuditsTabProps) {
  const { t } = useTranslation()

  return (
    <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
      <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
        <History className="h-4 w-4 text-zinc-400" />
        {t('adminAgents.audits.title')}
      </h3>
      {audits.length === 0 ? (
        <p className="py-8 text-center text-xs text-zinc-500">{t('adminAgents.audits.empty')}</p>
      ) : (
        <div className="overflow-x-auto rounded-xl border border-white/[0.07]">
          <table className="w-full border-collapse text-left text-xs">
            <thead className="bg-white/[0.03] text-zinc-400">
              <tr>
                <th className="px-3.5 py-2.5 font-medium">{t('adminAgents.audits.colAction')}</th>
                <th className="px-3.5 py-2.5 font-medium">{t('adminAgents.audits.colVersion')}</th>
                <th className="px-3.5 py-2.5 font-medium">{t('adminAgents.audits.colPointer')}</th>
                <th className="px-3.5 py-2.5 font-medium">{t('adminAgents.audits.colActor')}</th>
                <th className="px-3.5 py-2.5 font-medium">{t('adminAgents.audits.colTimeNote')}</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-white/[0.06] text-zinc-300">
              {audits.map((audit) => (
                <tr key={audit.id} className="hover:bg-white/[0.02]">
                  <td className="px-3.5 py-2.5 font-medium text-zinc-100">
                    <Badge variant={auditBadgeVariant(audit.action)} className="text-[10px]">
                      {AGENT_ACTION_LABEL[audit.action] || audit.action}
                    </Badge>
                  </td>
                  <td className="px-3.5 py-2.5 font-mono text-zinc-300">
                    {audit.version ? `v${audit.version}` : '—'}
                  </td>
                  <td className="px-3.5 py-2.5 font-mono text-zinc-400">
                    {audit.previousActiveVersion ? `v${audit.previousActiveVersion}` : '—'} → {audit.activeVersion ? `v${audit.activeVersion}` : '—'}
                  </td>
                  <td className="px-3.5 py-2.5 text-zinc-300">{audit.actor}</td>
                  <td className="px-3.5 py-2.5 text-zinc-400">
                    <div className="tabular-nums">{audit.at}</div>
                    {audit.comment && <div className="mt-0.5 text-zinc-200">{audit.comment}</div>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {moreAudits && (
        <Button variant="secondary" size="sm" disabled={busy} onClick={onLoadMore}>
          {t('adminAgents.audits.loadMore')}
        </Button>
      )}
    </section>
  )
}

function auditBadgeVariant(action: string): 'success' | 'warning' | 'destructive' | 'secondary' {
  if (action === 'PUBLISHED' || action === 'ENABLED') return 'success'
  if (action === 'ROLLED_BACK') return 'warning'
  if (action === 'DISABLED') return 'destructive'
  return 'secondary'
}
