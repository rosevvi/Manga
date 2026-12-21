import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import {
  Bot,
  Check,
  Copy,
  Fingerprint,
  Lock,
  RefreshCw,
  Shield,
  Wrench,
  Zap,
} from 'lucide-react'
import { getAgentCapabilitySchema, publishAgentCapabilitySchema } from '@/api/agentProfileApi'
import {
  AGENT_PERMISSION_LABEL,
  agentDisplayName,
  capabilityDisplayName,
  extractSchemaParameters,
} from '@/constants/agentProfile'
import { getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import AdminCapabilityListSidebar, { type CapabilityPermissionFilter } from './AdminCapabilityListSidebar'
import AdminCapabilitySchemaPanel, { type CapabilityDetailSubTab } from './AdminCapabilitySchemaPanel'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'
import type {
  AgentCapabilityOption,
  AgentCapabilitySchemaDetail,
  AgentProfileSummary,
} from '@/types/agentProfile'

const COPY_FEEDBACK_MS = 1600

interface AdminAgentCapabilityWorkspaceProps {
  accessToken: string
  capabilities: AgentCapabilityOption[]
  agents: AgentProfileSummary[]
  selectedCapability: string
  onSelectCapability: (name: string) => void
  onOpenAgent: (profileId: string) => void
  onRefreshCapabilities: () => Promise<void>
}

/** 独立能力目录主从视图：左侧按中文名称检索，右侧展示说明、属性、关联 Agent 与参数 Schema。 */
export default function AdminAgentCapabilityWorkspace({
  accessToken,
  capabilities,
  agents,
  selectedCapability,
  onSelectCapability,
  onOpenAgent,
  onRefreshCapabilities,
}: AdminAgentCapabilityWorkspaceProps) {
  const { t } = useTranslation()
  const [query, setQuery] = useState('')
  const [permissionFilter, setPermissionFilter] = useState<CapabilityPermissionFilter>('ALL')
  const [subTab, setSubTab] = useState<CapabilityDetailSubTab>('params')
  const [schemaData, setSchemaData] = useState<AgentCapabilitySchemaDetail | null>(null)
  const [loadingSchema, setLoadingSchema] = useState(false)
  const [schemaError, setSchemaError] = useState('')
  const [editingSchema, setEditingSchema] = useState(false)
  const [schemaDraft, setSchemaDraft] = useState('')
  const [publishing, setPublishing] = useState(false)
  const [copiedKey, setCopiedKey] = useState<string | null>(null)
  const scopeRef = useRef(0)
  const copyTimerRef = useRef<number | null>(null)

  useEffect(() => () => {
    if (copyTimerRef.current !== null) {
      window.clearTimeout(copyTimerRef.current)
    }
  }, [])

  const sortedCapabilities = useMemo(
    () => [...capabilities].sort((left, right) => {
      const rank = (perm: string) => (perm === 'READ_ONLY' ? 0 : perm === 'PROPOSE_CHANGES' ? 1 : 2)
      const diff = rank(left.requiredPermission) - rank(right.requiredPermission)
      if (diff !== 0) return diff
      return capabilityDisplayName(left.name).localeCompare(capabilityDisplayName(right.name), 'zh-CN')
    }),
    [capabilities],
  )

  const filtered = useMemo(() => {
    const keyword = query.trim().toLowerCase()
    return sortedCapabilities.filter((item) => {
      if (permissionFilter !== 'ALL' && item.requiredPermission !== permissionFilter) return false
      if (!keyword) return true
      return (
        capabilityDisplayName(item.name).toLowerCase().includes(keyword)
        || item.name.toLowerCase().includes(keyword)
        || (item.description || '').toLowerCase().includes(keyword)
      )
    })
  }, [sortedCapabilities, query, permissionFilter])

  const activeName = selectedCapability || sortedCapabilities[0]?.name || ''
  const selected = useMemo(
    () => sortedCapabilities.find((item) => item.name === activeName) ?? sortedCapabilities[0] ?? null,
    [sortedCapabilities, activeName],
  )
  const selectedName = selected?.name ?? ''

  const loadSchema = useCallback(async (capabilityName: string) => {
    if (!accessToken || !capabilityName) return
    const expected = ++scopeRef.current
    setLoadingSchema(true)
    setSchemaError('')
    setEditingSchema(false)
    try {
      const result = await getAgentCapabilitySchema(accessToken, capabilityName)
      if (scopeRef.current !== expected) return
      setSchemaData(result)
      setSchemaDraft(JSON.stringify(result.inputSchema ?? {}, null, 2))
    } catch (failure: unknown) {
      if (scopeRef.current !== expected) return
      setSchemaData(null)
      setSchemaError(getErrorMessage(failure))
    } finally {
      if (scopeRef.current === expected) setLoadingSchema(false)
    }
  }, [accessToken])

  useEffect(() => {
    if (!selectedName) {
      setSchemaData(null)
      return
    }
    void loadSchema(selectedName)
    return () => { scopeRef.current += 1 }
  }, [selectedName, loadSchema])

  const authorizedAgents = useMemo(() => {
    if (!selectedName) return []
    return agents.filter((agent) => Array.isArray(agent.capabilities) && agent.capabilities.includes(selectedName))
  }, [agents, selectedName])

  const parameters = useMemo(
    () => extractSchemaParameters(schemaData?.inputSchema),
    [schemaData?.inputSchema],
  )

  const manifest = schemaData?.manifest
  const isReadOnly = manifest?.readOnly ?? selected?.readOnly ?? selected?.requiredPermission === 'READ_ONLY'
  const isConcurrencySafe = manifest?.concurrencySafe ?? selected?.concurrencySafe ?? true
  const implementationVersion = manifest?.implementationVersion ?? selected?.implementationVersion ?? 1
  const fingerprint = manifest?.schemaSha256 || selected?.schemaFingerprint || ''
  const formattedSchema = useMemo(
    () => (schemaData?.inputSchema ? JSON.stringify(schemaData.inputSchema, null, 2) : ''),
    [schemaData?.inputSchema],
  )

  const copyText = async (value: string, tag: string) => {
    if (!value) return
    try {
      await navigator.clipboard.writeText(value)
      setCopiedKey(tag)
      if (copyTimerRef.current !== null) {
        window.clearTimeout(copyTimerRef.current)
      }
      copyTimerRef.current = window.setTimeout(() => {
        setCopiedKey((current) => (current === tag ? null : current))
        copyTimerRef.current = null
      }, COPY_FEEDBACK_MS)
    } catch {
      toast.error(t('adminCapabilities.copyFailed'))
    }
  }

  const handlePublishSchema = async () => {
    if (!selectedName || !fingerprint || publishing) return
    let parsed: unknown
    try {
      parsed = JSON.parse(schemaDraft)
    } catch {
      setSchemaError(t('adminCapabilities.invalidJson'))
      return
    }
    setPublishing(true)
    setSchemaError('')
    try {
      const updated = await publishAgentCapabilitySchema(accessToken, selectedName, parsed, fingerprint)
      setSchemaData(updated)
      setSchemaDraft(JSON.stringify(updated.inputSchema ?? {}, null, 2))
      setEditingSchema(false)
      toast.success(t('adminCapabilities.publishedToast', { name: capabilityDisplayName(selectedName) }))
      await onRefreshCapabilities()
    } catch (failure: unknown) {
      const message = getErrorMessage(failure)
      setSchemaError(message)
      toast.error(message)
    } finally {
      setPublishing(false)
    }
  }

  return (
    <div className="grid grid-cols-1 gap-5 lg:grid-cols-[272px_minmax(0,1fr)]">
      <AdminCapabilityListSidebar
        allCapabilities={sortedCapabilities}
        filteredCapabilities={filtered}
        selectedName={selectedName}
        query={query}
        permissionFilter={permissionFilter}
        onQueryChange={setQuery}
        onPermissionFilterChange={setPermissionFilter}
        onSelectCapability={onSelectCapability}
      />

      <main className="min-w-0 space-y-4">
        {!selected ? (
          <div className="flex flex-col items-center justify-center gap-2 rounded-2xl border border-white/[0.08] bg-[#111113] py-20 text-center">
            <Wrench size={24} className="text-zinc-600" />
            <p className="text-xs text-zinc-400">{t('adminCapabilities.emptySelection')}</p>
          </div>
        ) : (
          <>
            {/* 顶部统一详情卡片 */}
            <section className="space-y-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="min-w-0 space-y-1.5">
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="text-[17px] font-semibold tracking-tight text-zinc-50">
                      {capabilityDisplayName(selected.name)}
                    </h2>
                    <Badge variant="secondary" className="font-mono text-[10px] font-normal">
                      {selected.name}
                    </Badge>
                    <span
                      className={cn(
                        'inline-flex items-center rounded-md border px-2 py-0.5 text-[11px] font-medium',
                        permissionBadgeClass(selected.requiredPermission),
                      )}
                    >
                      {AGENT_PERMISSION_LABEL[selected.requiredPermission] || selected.requiredPermission}
                    </span>
                    <Badge variant="secondary" className="border-white/[0.08] bg-transparent text-[10px] text-zinc-400">
                      v{implementationVersion}
                    </Badge>
                  </div>
                  <p className="text-xs leading-relaxed text-zinc-400">
                    {selected.description || t('adminCapabilities.defaultDescription')}
                  </p>
                </div>

                <Button
                  variant="outline"
                  size="sm"
                  disabled={loadingSchema}
                  onClick={() => {
                    void Promise.all([onRefreshCapabilities(), loadSchema(selected.name)])
                  }}
                >
                  <RefreshCw size={13} className={loadingSchema ? 'animate-spin' : undefined} />
                  <span>{t('adminCapabilities.refresh')}</span>
                </Button>
              </div>

              {/* 关键属性条 */}
              <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-4">
                <div className="rounded-xl border border-white/[0.07] bg-[#16161a] px-3 py-2.5">
                  <span className="flex items-center gap-1.5 text-[11px] text-zinc-500">
                    <Shield size={12} aria-hidden="true" />
                    {t('adminCapabilities.meta.minPermission')}
                  </span>
                  <strong className="mt-1 block text-xs font-medium text-zinc-100">
                    {AGENT_PERMISSION_LABEL[selected.requiredPermission] || selected.requiredPermission}
                  </strong>
                </div>
                <div className="rounded-xl border border-white/[0.07] bg-[#16161a] px-3 py-2.5">
                  <span className="flex items-center gap-1.5 text-[11px] text-zinc-500">
                    <Lock size={12} aria-hidden="true" />
                    {t('adminCapabilities.meta.readWrite')}
                  </span>
                  <strong className="mt-1 block text-xs font-medium text-zinc-100">
                    {isReadOnly
                      ? t('adminCapabilities.meta.readOnlyQuery')
                      : t('adminCapabilities.meta.mutationTask')}
                  </strong>
                </div>
                <div className="rounded-xl border border-white/[0.07] bg-[#16161a] px-3 py-2.5">
                  <span className="flex items-center gap-1.5 text-[11px] text-zinc-500">
                    <Zap size={12} aria-hidden="true" />
                    {t('adminCapabilities.meta.concurrency')}
                  </span>
                  <strong className="mt-1 block text-xs font-medium text-zinc-100">
                    {isConcurrencySafe
                      ? t('adminCapabilities.meta.concurrencySafe')
                      : t('adminCapabilities.meta.serialControlled')}
                  </strong>
                </div>
                <div className="rounded-xl border border-white/[0.07] bg-[#16161a] px-3 py-2.5">
                  <span className="flex items-center justify-between gap-1 text-[11px] text-zinc-500">
                    <span className="inline-flex items-center gap-1.5">
                      <Fingerprint size={12} aria-hidden="true" />
                      {t('adminCapabilities.meta.fingerprint')}
                    </span>
                    {fingerprint && (
                      <button
                        type="button"
                        onClick={() => { void copyText(fingerprint, 'fingerprint') }}
                        className="cursor-pointer text-zinc-500 transition-colors hover:text-zinc-200"
                        title={t('adminCapabilities.meta.copyFingerprint')}
                      >
                        {copiedKey === 'fingerprint' ? <Check size={11} className="text-emerald-400" /> : <Copy size={11} />}
                      </button>
                    )}
                  </span>
                  <code className="mt-1 block truncate font-mono text-[11px] text-zinc-200" title={fingerprint}>
                    {fingerprint ? `${fingerprint.slice(0, 12)}…` : '—'}
                  </code>
                </div>
              </div>

              {/* 已授权 Agent 快捷跳转 */}
              {authorizedAgents.length > 0 && (
                <div className="flex flex-wrap items-center gap-2 border-t border-white/[0.07] pt-3.5">
                  <span className="text-[11px] text-zinc-500">{t('adminCapabilities.authorizedAgents')}</span>
                  {authorizedAgents.map((agent) => (
                    <button
                      key={agent.profileId}
                      type="button"
                      onClick={() => onOpenAgent(agent.profileId)}
                      className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg border border-white/[0.09] bg-white/[0.04] px-2.5 py-1 text-xs text-zinc-200 transition-colors hover:border-white/[0.2] hover:bg-white/[0.09] hover:text-white"
                    >
                      <Bot size={12} className="text-zinc-400" />
                      <span>{agentDisplayName(agent)}</span>
                    </button>
                  ))}
                </div>
              )}
            </section>

            {/* 参数契约卡片 */}
            <AdminCapabilitySchemaPanel
              subTab={subTab}
              parameters={parameters}
              hasSchemaData={Boolean(schemaData)}
              formattedSchema={formattedSchema}
              loadingSchema={loadingSchema}
              schemaError={schemaError}
              editingSchema={editingSchema}
              schemaDraft={schemaDraft}
              publishing={publishing}
              copiedSchema={copiedKey === 'schema'}
              onSubTabChange={setSubTab}
              onCopySchema={() => { void copyText(formattedSchema, 'schema') }}
              onStartEditSchema={() => {
                setSchemaDraft(formattedSchema)
                setEditingSchema(true)
                setSchemaError('')
              }}
              onCancelEditSchema={() => {
                setEditingSchema(false)
                setSchemaError('')
              }}
              onSchemaDraftChange={setSchemaDraft}
              onPublishSchema={() => { void handlePublishSchema() }}
            />
          </>
        )}
      </main>
    </div>
  )
}

function permissionBadgeClass(permission: string): string {
  if (permission === 'PROPOSE_CHANGES') return 'border-amber-500/30 bg-amber-500/10 text-amber-200'
  if (permission === 'AUTOMATION') return 'border-sky-500/30 bg-sky-500/10 text-sky-200'
  return 'border-white/[0.1] bg-white/[0.04] text-zinc-300'
}
