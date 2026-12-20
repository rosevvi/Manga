import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  Bot,
  Check,
  Code2,
  Copy,
  FileText,
  Fingerprint,
  LoaderCircle,
  Lock,
  Pencil,
  RefreshCw,
  Search,
  Shield,
  Wrench,
  Zap,
} from 'lucide-react'
import { getAgentCapabilitySchema, publishAgentCapabilitySchema } from '@/api/agentProfileApi'
import {
  AGENT_PERMISSION_LABEL,
  AGENT_PERMISSION_SHORT_LABEL,
  agentDisplayName,
  capabilityDisplayName,
  extractSchemaParameters,
  type AgentCapabilityOption,
} from '@/constants/agentProfile'
import { toast } from '@/stores/toastStore'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'

interface AdminAgentCapabilityWorkspaceProps {
  accessToken: string
  capabilities: AgentCapabilityOption[]
  agents: any[]
  selectedCapability: string
  onSelectCapability: (name: string) => void
  onOpenAgent: (profileId: string) => void
  onRefreshCapabilities: () => Promise<void>
}

type PermissionFilter = 'ALL' | 'READ_ONLY' | 'PROPOSE_CHANGES' | 'AUTOMATION'
type DetailSubTab = 'params' | 'schema'

const PERMISSION_FILTERS: Array<{ value: PermissionFilter; label: string }> = [
  { value: 'ALL', label: '全部' },
  { value: 'READ_ONLY', label: '只读' },
  { value: 'PROPOSE_CHANGES', label: '提案' },
  { value: 'AUTOMATION', label: '自动' },
]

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
  const [query, setQuery] = useState('')
  const [permissionFilter, setPermissionFilter] = useState<PermissionFilter>('ALL')
  const [subTab, setSubTab] = useState<DetailSubTab>('params')
  const [schemaData, setSchemaData] = useState<any>(null)
  const [loadingSchema, setLoadingSchema] = useState(false)
  const [schemaError, setSchemaError] = useState('')
  const [editingSchema, setEditingSchema] = useState(false)
  const [schemaDraft, setSchemaDraft] = useState('')
  const [publishing, setPublishing] = useState(false)
  const [copiedKey, setCopiedKey] = useState<string | null>(null)
  const scopeRef = useRef(0)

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
      setSchemaDraft(JSON.stringify(result?.inputSchema ?? {}, null, 2))
    } catch (failure) {
      if (scopeRef.current !== expected) return
      setSchemaData(null)
      setSchemaError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      if (scopeRef.current === expected) setLoadingSchema(false)
    }
  }, [accessToken])

  useEffect(() => {
    if (!selected?.name) {
      setSchemaData(null)
      return
    }
    void loadSchema(selected.name)
    return () => { scopeRef.current += 1 }
  }, [selected?.name, loadSchema])

  const authorizedAgents = useMemo(() => {
    if (!selected?.name) return []
    return agents.filter((agent) => Array.isArray(agent.capabilities) && agent.capabilities.includes(selected.name))
  }, [agents, selected?.name])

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
      window.setTimeout(() => setCopiedKey((current) => (current === tag ? null : current)), 1600)
    } catch {
      toast.error('复制失败，请手动复制。')
    }
  }

  const handlePublishSchema = async () => {
    if (!selected?.name || !fingerprint || publishing) return
    let parsed: unknown
    try {
      parsed = JSON.parse(schemaDraft)
    } catch {
      setSchemaError('JSON 格式不正确，请检查语法后再发布。')
      return
    }
    setPublishing(true)
    setSchemaError('')
    try {
      const updated = await publishAgentCapabilitySchema(accessToken, selected.name, parsed, fingerprint)
      setSchemaData(updated)
      setSchemaDraft(JSON.stringify(updated?.inputSchema ?? {}, null, 2))
      setEditingSchema(false)
      toast.success(`已发布「${capabilityDisplayName(selected.name)}」的新 Schema。`)
      await onRefreshCapabilities()
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setSchemaError(message)
      toast.error(message)
    } finally {
      setPublishing(false)
    }
  }

  return (
    <div className="grid grid-cols-1 gap-5 lg:grid-cols-[272px_minmax(0,1fr)]">
      {/* 左侧能力目录 */}
      <aside
        aria-label="能力目录列表"
        className="flex flex-col gap-2.5 self-start rounded-2xl border border-white/[0.08] bg-[#111113] p-3 lg:sticky lg:top-4 lg:max-h-[calc(100vh-180px)]"
      >
        <div className="relative">
          <Search size={13} aria-hidden="true" className="pointer-events-none absolute top-1/2 left-2.5 -translate-y-1/2 text-zinc-500" />
          <Input
            aria-label="搜索能力"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="搜索能力名称或标识…"
            className="h-8 bg-[#16161a] pl-8 text-xs"
          />
        </div>

        <div className="flex flex-wrap gap-1">
          {PERMISSION_FILTERS.map((filter) => {
            const active = permissionFilter === filter.value
            const count = filter.value === 'ALL'
              ? sortedCapabilities.length
              : sortedCapabilities.filter((item) => item.requiredPermission === filter.value).length
            return (
              <button
                key={filter.value}
                type="button"
                onClick={() => setPermissionFilter(filter.value)}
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
          {filtered.length === 0 ? (
            <p className="py-8 text-center text-xs text-zinc-500">没有匹配的能力</p>
          ) : (
            filtered.map((item) => {
              const active = selected?.name === item.name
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

      {/* 右侧能力详情 */}
      <main className="min-w-0 space-y-4">
        {!selected ? (
          <div className="flex flex-col items-center justify-center gap-2 rounded-2xl border border-white/[0.08] bg-[#111113] py-20 text-center">
            <Wrench size={24} className="text-zinc-600" />
            <p className="text-xs text-zinc-400">请选择一项平台能力查看详情</p>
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
                    {selected.description || '平台内置受控业务能力。'}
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
                  <span>刷新</span>
                </Button>
              </div>

              {/* 关键属性条 */}
              <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-4">
                <div className="rounded-xl border border-white/[0.07] bg-[#16161a] px-3 py-2.5">
                  <span className="flex items-center gap-1.5 text-[11px] text-zinc-500">
                    <Shield size={12} aria-hidden="true" />
                    最低权限
                  </span>
                  <strong className="mt-1 block text-xs font-medium text-zinc-100">
                    {AGENT_PERMISSION_LABEL[selected.requiredPermission] || selected.requiredPermission}
                  </strong>
                </div>
                <div className="rounded-xl border border-white/[0.07] bg-[#16161a] px-3 py-2.5">
                  <span className="flex items-center gap-1.5 text-[11px] text-zinc-500">
                    <Lock size={12} aria-hidden="true" />
                    读写属性
                  </span>
                  <strong className="mt-1 block text-xs font-medium text-zinc-100">
                    {isReadOnly ? '只读查询' : '业务变更 / 任务'}
                  </strong>
                </div>
                <div className="rounded-xl border border-white/[0.07] bg-[#16161a] px-3 py-2.5">
                  <span className="flex items-center gap-1.5 text-[11px] text-zinc-500">
                    <Zap size={12} aria-hidden="true" />
                    并发策略
                  </span>
                  <strong className="mt-1 block text-xs font-medium text-zinc-100">
                    {isConcurrencySafe ? '支持并发调用' : '串行受控'}
                  </strong>
                </div>
                <div className="rounded-xl border border-white/[0.07] bg-[#16161a] px-3 py-2.5">
                  <span className="flex items-center justify-between gap-1 text-[11px] text-zinc-500">
                    <span className="inline-flex items-center gap-1.5">
                      <Fingerprint size={12} aria-hidden="true" />
                      契约指纹
                    </span>
                    {fingerprint && (
                      <button
                        type="button"
                        onClick={() => { void copyText(fingerprint, 'fingerprint') }}
                        className="cursor-pointer text-zinc-500 transition-colors hover:text-zinc-200"
                        title="复制完整 SHA-256 指纹"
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
                  <span className="text-[11px] text-zinc-500">已授权 Agent：</span>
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
            <section className="overflow-hidden rounded-2xl border border-white/[0.08] bg-[#111113]">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-white/[0.08] px-4 py-3">
                <div className="inline-flex items-center gap-1 rounded-lg bg-[#16161a] p-0.5">
                  <button
                    type="button"
                    onClick={() => setSubTab('params')}
                    className={cn(
                      'inline-flex cursor-pointer items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
                      subTab === 'params'
                        ? 'bg-white text-zinc-950'
                        : 'text-zinc-400 hover:text-zinc-100',
                    )}
                  >
                    <FileText size={12} />
                    <span>入参说明</span>
                    <span className={cn('text-[10px] tabular-nums', subTab === 'params' ? 'text-zinc-600' : 'text-zinc-500')}>
                      {parameters.length}
                    </span>
                  </button>
                  <button
                    type="button"
                    onClick={() => setSubTab('schema')}
                    className={cn(
                      'inline-flex cursor-pointer items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
                      subTab === 'schema'
                        ? 'bg-white text-zinc-950'
                        : 'text-zinc-400 hover:text-zinc-100',
                    )}
                  >
                    <Code2 size={12} />
                    <span>JSON Schema</span>
                  </button>
                </div>

                {subTab === 'schema' && schemaData && (
                  <div className="flex items-center gap-2">
                    <Button
                      variant="ghost"
                      size="sm"
                      onClick={() => { void copyText(formattedSchema, 'schema') }}
                      className="h-7 px-2.5 text-[11px]"
                    >
                      {copiedKey === 'schema' ? <Check size={12} className="text-emerald-400" /> : <Copy size={12} />}
                      <span>{copiedKey === 'schema' ? '已复制' : '复制 JSON'}</span>
                    </Button>
                    {!editingSchema ? (
                      <Button
                        variant="secondary"
                        size="sm"
                        onClick={() => {
                          setSchemaDraft(formattedSchema)
                          setEditingSchema(true)
                          setSchemaError('')
                        }}
                        className="h-7 px-2.5 text-[11px]"
                      >
                        <Pencil size={11} />
                        <span>编辑 Schema</span>
                      </Button>
                    ) : (
                      <>
                        <Button
                          variant="ghost"
                          size="sm"
                          disabled={publishing}
                          onClick={() => { setEditingSchema(false); setSchemaError('') }}
                          className="h-7 px-2.5 text-[11px]"
                        >
                          取消
                        </Button>
                        <Button
                          size="sm"
                          disabled={publishing}
                          onClick={() => { void handlePublishSchema() }}
                          className="h-7 px-2.5 text-[11px]"
                        >
                          {publishing ? '发布中…' : '发布 Schema'}
                        </Button>
                      </>
                    )}
                  </div>
                )}
              </div>

              <div className="p-4">
                {schemaError && (
                  <p role="alert" className="mb-3 rounded-xl border border-red-500/30 bg-red-500/10 px-3.5 py-2.5 text-xs text-red-300">
                    {schemaError}
                  </p>
                )}

                {loadingSchema ? (
                  <div className="flex items-center justify-center gap-2 py-12 text-xs text-zinc-400">
                    <LoaderCircle size={14} className="animate-spin" />
                    <span>正在加载能力契约…</span>
                  </div>
                ) : subTab === 'params' ? (
                  parameters.length === 0 ? (
                    <div className="rounded-xl border border-dashed border-white/[0.08] bg-[#141418] px-4 py-8 text-center text-xs text-zinc-500">
                      此能力无需传入参数，调用时自动读取当前上下文。
                    </div>
                  ) : (
                    <div className="overflow-x-auto rounded-xl border border-white/[0.07]">
                      <table className="w-full border-collapse text-left text-xs">
                        <thead className="bg-white/[0.03] text-zinc-400">
                          <tr>
                            <th className="px-3.5 py-2.5 font-medium">参数名</th>
                            <th className="px-3.5 py-2.5 font-medium">类型</th>
                            <th className="px-3.5 py-2.5 font-medium">必填</th>
                            <th className="px-3.5 py-2.5 font-medium">说明与约束</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-white/[0.06]">
                          {parameters.map((param) => (
                            <tr key={param.name} className="hover:bg-white/[0.02]">
                              <td className="px-3.5 py-2.5 align-top font-mono text-zinc-100">
                                {param.name}
                              </td>
                              <td className="px-3.5 py-2.5 align-top font-mono text-[11px] text-zinc-400">
                                {param.type}
                              </td>
                              <td className="px-3.5 py-2.5 align-top">
                                {param.required ? (
                                  <span className="inline-flex rounded border border-amber-400/30 bg-amber-500/10 px-1.5 py-0.5 text-[10px] font-medium text-amber-200">
                                    必填
                                  </span>
                                ) : (
                                  <span className="text-[11px] text-zinc-500">可选</span>
                                )}
                              </td>
                              <td className="space-y-1 px-3.5 py-2.5 align-top text-zinc-300">
                                {param.description ? (
                                  <p className="leading-relaxed">{param.description}</p>
                                ) : (
                                  <span className="text-zinc-500">—</span>
                                )}
                                {param.constraints.length > 0 && (
                                  <div className="flex flex-wrap gap-1.5 pt-0.5">
                                    {param.constraints.map((constraint) => (
                                      <span
                                        key={constraint}
                                        className="rounded border border-white/[0.08] bg-white/[0.03] px-1.5 py-0.5 text-[10px] text-zinc-400"
                                      >
                                        {constraint}
                                      </span>
                                    ))}
                                  </div>
                                )}
                              </td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )
                ) : editingSchema ? (
                  <div className="space-y-2">
                    <Textarea
                      aria-label="编辑能力 JSON Schema"
                      value={schemaDraft}
                      disabled={publishing}
                      onChange={(event) => setSchemaDraft(event.target.value)}
                      rows={16}
                      className="font-mono text-xs leading-relaxed"
                    />
                    <p className="text-[11px] text-zinc-500">
                      仅允许发布与后端工具实现兼容的参数约束；发布后将自动应用到后续新的 Agent 运行。
                    </p>
                  </div>
                ) : (
                  <pre className="max-h-[460px] overflow-auto rounded-xl border border-white/[0.07] bg-[#0b0b0d] p-4 font-mono text-[11px] leading-relaxed text-zinc-200">
                    {formattedSchema || '{}'}
                  </pre>
                )}
              </div>
            </section>
          </>
        )}
      </main>
    </div>
  )
}

function permissionChipTone(permission: string): string {
  if (permission === 'PROPOSE_CHANGES') return 'bg-amber-500/12 text-amber-300'
  if (permission === 'AUTOMATION') return 'bg-sky-500/12 text-sky-300'
  return 'bg-white/[0.06] text-zinc-400'
}

function permissionBadgeClass(permission: string): string {
  if (permission === 'PROPOSE_CHANGES') return 'border-amber-500/30 bg-amber-500/10 text-amber-200'
  if (permission === 'AUTOMATION') return 'border-sky-500/30 bg-sky-500/10 text-sky-200'
  return 'border-white/[0.1] bg-white/[0.04] text-zinc-300'
}
