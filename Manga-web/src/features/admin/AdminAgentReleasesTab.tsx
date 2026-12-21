import { useTranslation } from 'react-i18next'
import { GitCompare, ShieldCheck } from 'lucide-react'
import { AGENT_VERSION_STATUS } from '@/constants/agentProfile'
import type { AgentDefinitionDiffRow } from '@/components/agentProfileComparison'
import type {
  AgentDefinitionDraft,
  AgentProfileDetail,
  AgentVersionDetail,
} from '@/types/agentProfile'
import WorkspaceSelect from '@/components/WorkspaceSelect'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { cn } from '@/lib/utils'

interface AdminAgentReleasesTabProps {
  detail: AgentProfileDetail
  version: AgentVersionDetail
  selectedVersionNumber: number
  busy: boolean
  hasUnsavedDraftChanges: boolean
  comment: string
  compareNumber: string
  comparison: AgentDefinitionDraft | null
  diffs: AgentDefinitionDiffRow[]
  onSelectVersion: (versionNumber: number) => void
  onCommentChange: (value: string) => void
  onCompareNumberChange: (value: string) => void
  onPublish: () => void
  onRollback: () => void
}

/** Agent 版本时间线、发布/回滚操作与逐项版本差异对比面板。 */
export default function AdminAgentReleasesTab({
  detail,
  version,
  selectedVersionNumber,
  busy,
  hasUnsavedDraftChanges,
  comment,
  compareNumber,
  comparison,
  diffs,
  onSelectVersion,
  onCommentChange,
  onCompareNumberChange,
  onPublish,
  onRollback,
}: AdminAgentReleasesTabProps) {
  const { t } = useTranslation()

  const statusText = version.status === AGENT_VERSION_STATUS.DRAFT
    ? t('adminAgents.list.draftBadge')
    : t('adminAgents.list.publishedBadge')

  return (
    <div className="space-y-4">
      <section className="space-y-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
            <ShieldCheck className="h-4 w-4 text-zinc-400" />
            {t('adminAgents.releases.title')}
          </h3>
          <span className="text-xs text-zinc-500">
            {t('adminAgents.releases.currentSelection', {
              version: selectedVersionNumber,
              status: statusText,
            })}
          </span>
        </div>

        {/* 版本时间线选择 */}
        <div className="grid grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-3">
          {detail.versions.map((item) => {
            const current = item.version === selectedVersionNumber
            const active = detail.profile.activeVersion === item.version
            return (
              <button
                key={item.version}
                type="button"
                onClick={() => onSelectVersion(item.version)}
                className={cn(
                  'flex cursor-pointer flex-col gap-1 rounded-xl border p-3 text-left transition-all duration-150',
                  current
                    ? 'border-white/[0.24] bg-white/[0.08]'
                    : 'border-white/[0.07] bg-[#16161a] hover:border-white/[0.16]',
                )}
              >
                <div className="flex items-center justify-between gap-2">
                  <strong className="font-mono text-xs text-zinc-100">v{item.version}</strong>
                  <div className="flex items-center gap-1">
                    {active && (
                      <Badge variant="success" className="text-[10px]">
                        {t('adminAgents.releases.currentActive')}
                      </Badge>
                    )}
                    <Badge variant="secondary" className="text-[10px]">
                      {item.status === AGENT_VERSION_STATUS.DRAFT
                        ? t('adminAgents.list.draftBadge')
                        : t('adminAgents.list.publishedBadge')}
                    </Badge>
                  </div>
                </div>
                <small className="truncate text-[11px] text-zinc-500">
                  {item.publishedAt
                    ? t('adminAgents.releases.publishedAt', { at: item.publishedAt })
                    : t('adminAgents.releases.updatedBy', { actor: item.updatedBy || '—' })}
                </small>
              </button>
            )
          })}
        </div>

        <div className="flex flex-wrap items-end gap-3 border-t border-white/[0.07] pt-4">
          <div className="min-w-[220px] flex-1 space-y-1.5">
            <Label>{t('adminAgents.releases.commentLabel')}</Label>
            <Input
              maxLength={1000}
              placeholder={t('adminAgents.releases.commentPlaceholder')}
              value={comment}
              disabled={busy}
              onChange={(event) => onCommentChange(event.target.value)}
            />
          </div>
          {version.status === AGENT_VERSION_STATUS.DRAFT ? (
            <Button
              disabled={busy || hasUnsavedDraftChanges}
              onClick={onPublish}
            >
              {t('adminAgents.releases.publishBtn', { version: selectedVersionNumber })}
            </Button>
          ) : (
            <Button
              variant="secondary"
              disabled={busy || detail.profile.activeVersion === selectedVersionNumber}
              onClick={onRollback}
            >
              {t('adminAgents.releases.rollbackBtn', { version: selectedVersionNumber })}
            </Button>
          )}
        </div>
      </section>

      <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
            <GitCompare className="h-4 w-4 text-zinc-400" />
            {t('adminAgents.releases.diffTitle')}
          </h3>
          <div className="w-44">
            <WorkspaceSelect
              label={t('adminAgents.releases.selectBase')}
              value={compareNumber}
              placeholder={t('adminAgents.releases.selectBasePlaceholder')}
              onChange={(val) => onCompareNumberChange(String(val))}
              options={[
                { value: '', label: t('adminAgents.releases.noCompare') },
                ...detail.versions.map((item) => ({
                  value: String(item.version),
                  label: t('adminAgents.releases.compareOption', { version: item.version }),
                })),
              ]}
            />
          </div>
        </div>

        {!compareNumber ? (
          <p className="text-xs text-zinc-500">
            {t('adminAgents.releases.comparePrompt', { version: selectedVersionNumber })}
          </p>
        ) : comparison && !diffs.length ? (
          <p className="text-xs text-zinc-400">{t('adminAgents.releases.identical')}</p>
        ) : (
          <div className="space-y-3">
            {diffs.map((diff) => (
              <article key={diff.key} className="space-y-1.5">
                <h4 className="text-xs font-medium text-zinc-300">{diff.label}</h4>
                <div className="grid grid-cols-1 gap-2 md:grid-cols-2">
                  <pre
                    aria-label={t('adminAgents.releases.beforeAria')}
                    className="overflow-x-auto whitespace-pre-wrap rounded-xl border border-white/[0.07] bg-black/40 p-3 text-xs text-zinc-400"
                  >
                    {diff.before}
                  </pre>
                  <pre
                    aria-label={t('adminAgents.releases.afterAria')}
                    className="overflow-x-auto whitespace-pre-wrap rounded-xl border border-white/[0.12] bg-[#16161a] p-3 text-xs text-zinc-100"
                  >
                    {diff.after}
                  </pre>
                </div>
              </article>
            ))}
          </div>
        )}
      </section>
    </div>
  )
}
