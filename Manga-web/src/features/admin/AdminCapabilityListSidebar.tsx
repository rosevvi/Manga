import { useTranslation } from 'react-i18next'
import { Search } from 'lucide-react'
import { AGENT_PERMISSION_SHORT_LABEL, capabilityDisplayName } from '@/constants/agentProfile'
import type { AgentCapabilityOption } from '@/types/agentProfile'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'

export type CapabilityPermissionFilter = 'ALL' | 'READ_ONLY' | 'PROPOSE_CHANGES' | 'AUTOMATION'

interface AdminCapabilityListSidebarProps {
  allCapabilities: AgentCapabilityOption[]
  filteredCapabilities: AgentCapabilityOption[]
  selectedName: string
  query: string
  permissionFilter: CapabilityPermissionFilter
  onQueryChange: (value: string) => void
  onPermissionFilterChange: (value: CapabilityPermissionFilter) => void
  onSelectCapability: (name: string) => void
}

/** 左侧平台能力检索、权限筛选与中文名称目录。 */
export default function AdminCapabilityListSidebar({
  allCapabilities,
  filteredCapabilities,
  selectedName,
  query,
  permissionFilter,
  onQueryChange,
  onPermissionFilterChange,
  onSelectCapability,
}: AdminCapabilityListSidebarProps) {
  const { t } = useTranslation()

  const permissionFilters: Array<{ value: CapabilityPermissionFilter; label: string }> = [
    { value: 'ALL', label: t('adminCapabilities.filter.all') },
    { value: 'READ_ONLY', label: t('adminCapabilities.filter.readOnly') },
    { value: 'PROPOSE_CHANGES', label: t('adminCapabilities.filter.propose') },
    { value: 'AUTOMATION', label: t('adminCapabilities.filter.automation') },
  ]

  return (
    <aside
      aria-label={t('adminCapabilities.list.aria')}
      className="flex flex-col gap-2.5 self-start rounded-2xl border border-white/[0.08] bg-[#111113] p-3 lg:sticky lg:top-4 lg:max-h-[calc(100vh-180px)]"
    >
      <div className="relative">
        <Search size={13} aria-hidden="true" className="pointer-events-none absolute top-1/2 left-2.5 -translate-y-1/2 text-zinc-500" />
        <Input
          aria-label={t('adminCapabilities.list.searchAria')}
          value={query}
          onChange={(event) => onQueryChange(event.target.value)}
          placeholder={t('adminCapabilities.list.searchPlaceholder')}
          className="h-8 bg-[#16161a] pl-8 text-xs"
        />
      </div>

      <div className="flex flex-wrap gap-1">
        {permissionFilters.map((filter) => {
          const active = permissionFilter === filter.value
          const count = filter.value === 'ALL'
            ? allCapabilities.length
            : allCapabilities.filter((item) => item.requiredPermission === filter.value).length
          return (
            <button
              key={filter.value}
              type="button"
              onClick={() => onPermissionFilterChange(filter.value)}
              className={cn(
                'inline-flex cursor-pointer items-center gap-1 rounded-lg px-2 py-1 text-[11px] font-medium transition-colors',
                active
                  ? 'bg-white text-zinc-950'
                  : 'bg-white/[0.04] text-zinc-400 hover:bg-white/[0.08] hover:text-zinc-200',
              )}
            >
              <span>{filter.label}</span>
              <span className={cn('tabular-nums text-[10px]', active ? 'text-zinc-600' : 'text-zinc-500')}>
                {count}
              </span>
            </button>
          )
        })}
      </div>

      <div className="min-h-0 flex-1 space-y-1 overflow-y-auto pr-0.5">
        {filteredCapabilities.length === 0 ? (
          <p className="py-8 text-center text-xs text-zinc-500">{t('adminCapabilities.list.empty')}</p>
        ) : (
          filteredCapabilities.map((item) => {
            const active = selectedName === item.name
            const permLabel = AGENT_PERMISSION_SHORT_LABEL[item.requiredPermission] || item.requiredPermission
            return (
              <button
                key={item.name}
                type="button"
                onClick={() => onSelectCapability(item.name)}
                className={cn(
                  'flex w-full cursor-pointer flex-col items-start gap-1 rounded-xl border px-3 py-2.5 text-left transition-all duration-150',
                  active
                    ? 'border-white/[0.18] bg-white/[0.09] text-white'
                    : 'border-transparent bg-transparent text-zinc-400 hover:bg-white/[0.04] hover:text-zinc-200',
                )}
              >
                <div className="flex w-full items-center justify-between gap-2">
                  <strong className="min-w-0 flex-1 truncate text-xs font-medium text-zinc-100">
                    {capabilityDisplayName(item.name)}
                  </strong>
                  <span
                    className={cn(
                      'shrink-0 rounded px-1.5 py-0.5 text-[10px] font-medium leading-none',
                      permissionChipTone(item.requiredPermission),
                    )}
                  >
                    {permLabel}
                  </span>
                </div>
                <code className="w-full truncate font-mono text-[10px] text-zinc-500">
                  {item.name}
                </code>
              </button>
            )
          })
        )}
      </div>
    </aside>
  )
}

function permissionChipTone(permission: string): string {
  if (permission === 'PROPOSE_CHANGES') return 'bg-amber-500/12 text-amber-300'
  if (permission === 'AUTOMATION') return 'bg-sky-500/12 text-sky-300'
  return 'bg-white/[0.06] text-zinc-400'
}
