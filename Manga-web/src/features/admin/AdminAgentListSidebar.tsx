import { useTranslation } from 'react-i18next'
import { Search } from 'lucide-react'
import { agentDisplayName } from '@/constants/agentProfile'
import type { AgentProfileSummary } from '@/types/agentProfile'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'

interface AdminAgentListSidebarProps {
  agents: AgentProfileSummary[]
  selectedProfileId: string
  creating: boolean
  creatingDisplayName: string
  query: string
  busy: boolean
  onQueryChange: (next: string) => void
  onSelectAgent: (profileId: string) => void
}

/** 左侧 Agent 中文名称目录与检索侧栏。 */
export default function AdminAgentListSidebar({
  agents,
  selectedProfileId,
  creating,
  creatingDisplayName,
  query,
  busy,
  onQueryChange,
  onSelectAgent,
}: AdminAgentListSidebarProps) {
  const { t } = useTranslation()

  return (
    <aside
      aria-label={t('adminAgents.list.aria')}
      className="flex flex-col gap-2.5 self-start rounded-2xl border border-white/[0.08] bg-[#111113] p-3 lg:sticky lg:top-4 lg:max-h-[calc(100vh-180px)]"
    >
      <div className="relative">
        <Search size={13} aria-hidden="true" className="pointer-events-none absolute top-1/2 left-2.5 -translate-y-1/2 text-zinc-500" />
        <Input
          aria-label={t('adminAgents.list.searchAria')}
          value={query}
          onChange={(event) => onQueryChange(event.target.value)}
          placeholder={t('adminAgents.list.searchPlaceholder')}
          className="h-8 bg-[#16161a] pl-8 text-xs"
        />
      </div>

      <div className="min-h-0 flex-1 space-y-1 overflow-y-auto pr-0.5">
        {creating && (
          <div className="flex w-full flex-col items-start gap-1 rounded-xl border border-white/[0.22] bg-white/[0.09] px-3 py-2.5 text-left">
            <div className="flex w-full items-center justify-between gap-2">
              <strong className="truncate text-xs font-medium text-white">
                {creatingDisplayName.trim() || t('adminAgents.list.newDraftTitle')}
              </strong>
              <span className="rounded bg-amber-500/20 px-1.5 py-0.5 text-[10px] text-amber-200">
                {t('adminAgents.list.draftBadge')}
              </span>
            </div>
            <small className="text-[11px] text-zinc-400">{t('adminAgents.list.pendingCreate')}</small>
          </div>
        )}

        {agents.length === 0 ? (
          <p className="py-8 text-center text-xs text-zinc-500">{t('adminAgents.list.empty')}</p>
        ) : (
          agents.map((item) => {
            const active = !creating && item.profileId === selectedProfileId
            const displayName = agentDisplayName(item)
            return (
              <button
                key={item.profileId}
                type="button"
                disabled={busy}
                onClick={() => onSelectAgent(item.profileId)}
                className={cn(
                  'flex w-full cursor-pointer flex-col items-start gap-1 rounded-xl border px-3 py-2.5 text-left transition-all duration-150',
                  active
                    ? 'border-white/[0.18] bg-white/[0.09] text-white'
                    : 'border-transparent bg-transparent text-zinc-400 hover:bg-white/[0.04] hover:text-zinc-200',
                )}
              >
                <div className="flex w-full items-center gap-2">
                  <span
                    aria-hidden="true"
                    className={cn(
                      'h-1.5 w-1.5 shrink-0 rounded-full',
                      item.enabled ? 'bg-emerald-400' : 'bg-zinc-600',
                    )}
                  />
                  <strong className="min-w-0 flex-1 truncate text-xs font-medium text-zinc-100">
                    {displayName}
                  </strong>
                  {item.builtIn && (
                    <span className="shrink-0 rounded bg-white/[0.06] px-1.5 py-0.5 text-[10px] leading-none text-zinc-500">
                      {t('adminAgents.list.builtIn')}
                    </span>
                  )}
                </div>
                <div className="flex w-full items-center justify-between gap-2 pl-3.5 text-[11px] text-zinc-500">
                  <span className="truncate">
                    {item.activeVersion
                      ? t('adminAgents.list.activeVersion', { version: item.activeVersion })
                      : t('adminAgents.list.draftVersion', { version: item.lastVersion || 1 })}
                  </span>
                  {!item.enabled && (
                    <span className="shrink-0 text-zinc-500">{t('adminAgents.list.disabled')}</span>
                  )}
                </div>
              </button>
            )
          })
        )}
      </div>
    </aside>
  )
}
