import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import {
  ArrowRight,
  Bot,
  Check,
  Copy,
  FileCode2,
  GitBranch,
  GitCompare,
  History,
  LoaderCircle,
  Play,
  Plus,
  Power,
  RefreshCw,
  Save,
  Search,
  ShieldCheck,
  Sliders,
  Square,
  Wrench,
} from 'lucide-react'
import {
  createAgentDraft,
  createAgentProfile,
  getAdminAgent,
  getAgentAudits,
  getAgentCapabilities,
  getAgentModelProviders,
  getAgentVersion,
  listAdminAgents,
  previewAgentVersion,
  publishAgentVersion,
  rollbackAgentVersion,
  setAgentEnabled,
  testAgentVersion,
  updateAgentDraft,
} from '@/api/agentProfileApi'
import { getAiProviderConfigs } from '@/api/aiProviderApi'
import { getCreativeConversationHistory } from '@/api/creativeConversationApi'
import { cancelCreativeRun } from '@/api/creativeRunApi'
import {
  AGENT_ACTION_LABEL,
  AGENT_AUDIT_PAGE_SIZE,
  AGENT_BUDGET_LABEL,
  AGENT_MODEL_SELECTION_LABEL,
  AGENT_PERMISSION_LABEL,
  AGENT_ROLE_LABEL,
  AGENT_VERSION_STATUS,
  IMPORT_ASSET_TOOLS,
  isSingleTurnDraftRole,
  agentDisplayName,
  capabilityDisplayName,
  newAgentDefinition,
  type AgentCapabilityOption,
} from '@/constants/agentProfile'
import { APPROVAL_POLL_MS } from '@/constants/changeSet'
import { compareAgentDefinitions } from '@/components/agentProfileComparison'
import { toast } from '@/stores/toastStore'
import CreativeRunGraph from '@/components/CreativeRunGraph'
import WorkspaceSelect from '@/components/WorkspaceSelect'
import AdminAgentCapabilityWorkspace from './AdminAgentCapabilityWorkspace'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Label } from '@/components/ui/label'
import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'
import type { AiProviderConfig } from '@/types/aiProvider'

interface AdminAgentProfilesProps {
  accessToken?: string | null
  projects?: Array<{ id: number; name: string }>
}

type MainTab = 'agents' | 'capabilities'
type AgentSubTab = 'config' | 'releases' | 'test' | 'audits'

/** 管理员 Agent 与能力目录控制台（Obsidian Studio 主从双栏 + 横向 Tab 布局）。 */
export default function AdminAgentProfiles({ accessToken, projects = [] }: AdminAgentProfilesProps) {
  const token = accessToken ?? ''
  const [mainTab, setMainTab] = useState<MainTab>('agents')
  const [agentSubTab, setAgentSubTab] = useState<AgentSubTab>('config')
  const [agentQuery, setAgentQuery] = useState('')
  const [selectedCapability, setSelectedCapability] = useState('')

  const [items, setItems] = useState<any[]>([])
  const [options, setOptions] = useState<AgentCapabilityOption[]>([])
  const [providers, setProviders] = useState<string[]>([])
  const [models, setModels] = useState<AiProviderConfig[]>([])
  const [key, setKey] = useState('')
  const [newKey, setNewKey] = useState('')
  const [creating, setCreating] = useState(false)
  const [detail, setDetail] = useState<any>(null)
  const [number, setNumber] = useState<number | null>(null)
  const [version, setVersion] = useState<any>(null)
  const [definition, setDefinition] = useState<any>(newAgentDefinition)
  const [modelNamesText, setModelNamesText] = useState('')
  const [compareNumber, setCompareNumber] = useState('')
  const [comparison, setComparison] = useState<any>(null)
  const [audits, setAudits] = useState<any[]>([])
  const [moreAudits, setMoreAudits] = useState(false)
  const [comment, setComment] = useState('')
  const [testProject, setTestProject] = useState('')
  const [testModel, setTestModel] = useState('')
  const [testInstruction, setTestInstruction] = useState('检查当前项目的剧本结构，并给出专业建议。')
  const [preview, setPreview] = useState<any>(null)
  const [testRun, setTestRun] = useState<any>(null)
  const [testMessages, setTestMessages] = useState<any[]>([])
  const [testActive, setTestActive] = useState(false)
  const [copiedPrompt, setCopiedPrompt] = useState(false)
  const [busy, setBusy] = useState(false)
  const [loadingDetail, setLoadingDetail] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const scope = useRef(0)

  const canEdit = creating || version?.status === AGENT_VERSION_STATUS.DRAFT
  const isPromptDesigner = isSingleTurnDraftRole(definition.role)
  const isAssetExtractor = definition.role === 'chapter_asset_extractor'

  const loadCapabilities = useCallback(async () => {
    if (!token) return
    const caps: AgentCapabilityOption[] = await getAgentCapabilities(token)
    setOptions(caps)
    setSelectedCapability((current) => (current && caps.some((item) => item.name === current) ? current : caps[0]?.name || ''))
  }, [token])

  useEffect(() => {
    if (!token) return
    let stopped = false
    Promise.all([
      listAdminAgents(token),
      getAgentCapabilities(token),
      getAgentModelProviders(token),
      getAiProviderConfigs(token),
    ])
      .then(([list, caps, protocols, configs]) => {
        if (!stopped) {
          setItems(list)
          setOptions(caps)
          setProviders(protocols)
          setModels(configs)
          setKey((current) => (current && list.some((item: any) => item.profileId === current) ? current : list[0]?.profileId || ''))
          setSelectedCapability((current) => (current && caps.some((item: any) => item.name === current) ? current : caps[0]?.name || ''))
        }
      })
      .catch((failure: Error) => { if (!stopped) setError(failure.message) })
    return () => { stopped = true; scope.current += 1 }
  }, [token])

  useEffect(() => {
    let stopped = false
    scope.current += 1
    setDetail(null); setVersion(null); setPreview(null); setComparison(null); setCompareNumber('')
    setTestRun(null); setTestMessages([]); setTestActive(false); setComment('')
    if (!key || creating || !token) {
      setLoadingDetail(false)
      return () => { stopped = true }
    }
    setLoadingDetail(true)
    Promise.all([getAdminAgent(token, key), getAgentAudits(token, key)])
      .then(([value, log]) => {
        if (!stopped) {
          setDetail(value)
          setNumber(value.profile.activeVersion || value.versions[0]?.version || null)
          setAudits(log)
          setMoreAudits(log.length === AGENT_AUDIT_PAGE_SIZE)
        }
      })
      .catch((failure: Error) => { if (!stopped) { setError(failure.message); setLoadingDetail(false) } })
    return () => { stopped = true; scope.current += 1 }
  }, [token, key, creating])

  useEffect(() => {
    let stopped = false
    setVersion(null); setPreview(null); setComparison(null); setCompareNumber('')
    if (!key || !number || creating || detail?.profile.profileId !== key || !token) {
      return () => { stopped = true }
    }
    setLoadingDetail(true)
    getAgentVersion(token, key, number)
      .then((value) => {
        if (!stopped) {
          setVersion(value)
          setDefinition(value.definition)
          setModelNamesText(value.definition.model.models.join(', '))
          setLoadingDetail(false)
        }
      })
      .catch((failure: Error) => { if (!stopped) { setError(failure.message); setLoadingDetail(false) } })
    return () => { stopped = true }
  }, [token, key, number, creating, detail?.profile.profileId])

  useEffect(() => {
    if (isPromptDesigner && agentSubTab === 'test') {
      setAgentSubTab('config')
    }
  }, [isPromptDesigner, agentSubTab])

  useEffect(() => {
    let stopped = false
    setComparison(null)
    if (compareNumber && key && token) {
      getAgentVersion(token, key, Number(compareNumber))
        .then((value) => { if (!stopped) setComparison(value.definition) })
        .catch((failure: Error) => { if (!stopped) setError(failure.message) })
    }
    return () => { stopped = true }
  }, [token, key, compareNumber])

  useEffect(() => {
    if (!testRun?.conversationId || !token) return undefined
    let stopped = false
    let timer: number | undefined
    const refresh = async () => {
      try {
        const history = await getCreativeConversationHistory(token, testRun.conversationId)
        if (stopped) return
        setTestMessages(history.messages)
        setTestActive(Boolean(history.activeRun))
        if (history.activeRun) timer = window.setTimeout(refresh, APPROVAL_POLL_MS)
      } catch (failure) {
        if (!stopped) {
          setError(failure instanceof Error ? failure.message : String(failure))
          timer = window.setTimeout(refresh, APPROVAL_POLL_MS)
        }
      }
    }
    void refresh()
    return () => { stopped = true; window.clearTimeout(timer) }
  }, [token, testRun])

  const update = (field: string, value: unknown) => {
    setDefinition((current: any) => ({ ...current, [field]: value }))
    setPreview(null)
  }

  const reload = async (nextNumber?: number) => {
    const [value, list, log] = await Promise.all([
      getAdminAgent(token, key),
      listAdminAgents(token),
      getAgentAudits(token, key),
    ])
    setDetail(value); setItems(list); setAudits(log); setMoreAudits(log.length === AGENT_AUDIT_PAGE_SIZE)
    const next = nextNumber ?? number
    setNumber(next)
    if (next == null) return
    const data = await getAgentVersion(token, key, next)
    setVersion(data); setDefinition(data.definition); setModelNamesText(data.definition.model.models.join(', ')); setPreview(null)
  }

  const perform = async (action: () => Promise<void>, message: string) => {
    if (busy) return
    const expected = scope.current
    setBusy(true); setError(''); setNotice('')
    try {
      await action()
      if (scope.current === expected) {
        setNotice(message)
        toast.success(message)
      }
    } catch (failure) {
      if (scope.current === expected) {
        const msg = failure instanceof Error ? failure.message : String(failure)
        setError(msg)
        toast.error(msg)
      }
    } finally {
      if (scope.current === expected) setBusy(false)
    }
  }

  const save = async (event?: FormEvent) => {
    event?.preventDefault()
    await perform(async () => {
      if (creating) {
        const value = await createAgentProfile(token, { profileId: newKey, definition })
        setItems(await listAdminAgents(token))
        setCreating(false)
        setKey(value.profile.profileId)
        setAgentSubTab('config')
      } else if (number != null) {
        await updateAgentDraft(token, key, number, { expectedRevision: detail.profile.revision, definition })
        await reload()
      }
    }, '草稿已保存，发布后才会影响新的运行。')
  }

  const mutate = (kind: 'clone' | 'publish' | 'rollback' | 'enable') =>
    perform(async () => {
      const revision = detail.profile.revision
      if (kind === 'clone') {
        const value = await createAgentDraft(token, key, { expectedRevision: revision, definition: version.definition })
        await reload(value.profile.lastVersion)
        setAgentSubTab('config')
      }
      if (kind === 'publish' && number != null) {
        await publishAgentVersion(token, key, number, { expectedRevision: revision, comment })
        setComment('')
        await reload()
      }
      if (kind === 'rollback' && number != null) {
        await rollbackAgentVersion(token, key, number, { expectedRevision: revision, comment })
        setComment('')
        await reload()
      }
      if (kind === 'enable') {
        await setAgentEnabled(token, key, { expectedRevision: revision, enabled: !detail.profile.enabled, comment })
        await reload()
      }
    }, kind === 'clone' ? '已基于当前版本创建新草稿。' : '操作已记录；已有运行继续使用原快照。')

  const testPayload = () => ({
    requestId: crypto.randomUUID(),
    projectId: testProject ? Number(testProject) : null,
    modelConfigId: testModel ? Number(testModel) : null,
    instruction: testInstruction,
    definitionFingerprint: version.fingerprint,
  })

  const runTest = (start: boolean) =>
    perform(async () => {
      if (number == null) return
      if (compareAgentDefinitions(version.definition, definition).length) {
        throw new Error('请先保存草稿，再预览或测试。')
      }
      if (start) {
        const run = await testAgentVersion(token, key, number, testPayload())
        setTestRun(run); setTestActive(true); setTestMessages([])
      } else {
        setPreview(await previewAgentVersion(token, key, number, testPayload()))
      }
    }, start ? '已启动只读测试；可随时停止。' : '编译校验通过，此次预览没有调用模型。')

  const openCapabilityDetail = (capabilityName: string) => {
    setSelectedCapability(capabilityName)
    setMainTab('capabilities')
  }

  const openAgentFromCapability = (profileId: string) => {
    setCreating(false)
    setKey(profileId)
    setMainTab('agents')
    setAgentSubTab('config')
  }

  const filteredAgents = useMemo(() => {
    const keyword = agentQuery.trim().toLowerCase()
    if (!keyword) return items
    return items.filter((item) =>
      agentDisplayName(item).toLowerCase().includes(keyword)
      || String(item.profileId || '').toLowerCase().includes(keyword),
    )
  }, [items, agentQuery])

  const eligibleCapabilities = useMemo(
    () => options
      .filter((item) => (IMPORT_ASSET_TOOLS.has(item.name)
        ? isAssetExtractor
        : !isAssetExtractor
          && (definition.role === 'manga_director'
            || newAgentDefinition().capabilities.includes(item.name)
            || item.name === 'list_storyboard_shots')))
      .sort((left, right) => capabilityDisplayName(left.name).localeCompare(capabilityDisplayName(right.name), 'zh-CN')),
    [options, isAssetExtractor, definition.role],
  )

  const enabledCapabilities = useMemo(
    () => eligibleCapabilities.filter((item) => definition.capabilities.includes(item.name)),
    [eligibleCapabilities, definition.capabilities],
  )

  const hasUnsavedDraftChanges = Boolean(
    !creating && version && canEdit && compareAgentDefinitions(version.definition, definition).length > 0,
  )
  const diffs = compareAgentDefinitions(comparison, definition)
  const activeAgentTitle = creating
    ? (definition.displayName?.trim() || '新建专业 Agent')
    : (definition.displayName?.trim() || agentDisplayName(detail?.profile || { profileId: key }))

  const roleOptions = useMemo(
    () => Object.entries(AGENT_ROLE_LABEL)
      .filter(([value]) => (value !== 'chapter_asset_extractor' && !isSingleTurnDraftRole(value)) || definition.role === value)
      .map(([value, label]) => ({ value, label })),
    [definition.role],
  )

  const permissionOptions = useMemo(() => {
    const list = [{ value: 'READ_ONLY', label: AGENT_PERMISSION_LABEL.READ_ONLY }]
    if (isAssetExtractor) list.push({ value: 'AUTOMATION', label: '自动登记章节资产' })
    if (definition.role === 'manga_director') list.push({ value: 'PROPOSE_CHANGES', label: AGENT_PERMISSION_LABEL.PROPOSE_CHANGES })
    return list
  }, [isAssetExtractor, definition.role])

  const modelSelectionOptions = useMemo(
    () => Object.entries(AGENT_MODEL_SELECTION_LABEL)
      .filter(([value]) => definition.role !== 'manga_director' || value !== 'INHERIT_PARENT')
      .map(([value, label]) => ({ value, label })),
    [definition.role],
  )

  const versionSelectOptions = useMemo(
    () => (detail?.versions ?? []).map((item: any) => ({
      value: String(item.version),
      label: `v${item.version} · ${item.status === AGENT_VERSION_STATUS.DRAFT ? '草稿' : '已发布'}${detail?.profile.activeVersion === item.version ? ' · 生效中' : ''}`,
    })),
    [detail?.versions, detail?.profile?.activeVersion],
  )

  const copyPrompt = async () => {
    if (!definition.systemPrompt) return
    try {
      await navigator.clipboard.writeText(definition.systemPrompt)
      setCopiedPrompt(true)
      window.setTimeout(() => setCopiedPrompt(false), 1600)
    } catch {
      toast.error('复制失败，请手动复制。')
    }
  }

  return (
    <section className="mx-auto w-full max-w-[1320px] space-y-4 px-1 pb-10 text-[13px] animate-studio-fade">
      {/* 紧凑工作室页头 */}
      <header className="flex flex-wrap items-center justify-between gap-3">
        <div className="space-y-0.5">
          <h1 className="text-[19px] font-semibold tracking-tight text-zinc-50">Agent 管理</h1>
          <p className="text-xs text-zinc-400">
            管理专业 Agent 角色定义、版本发布与平台业务能力。
          </p>
        </div>

        <div className="flex items-center gap-2">
          {mainTab === 'agents' ? (
            <Button
              size="sm"
              disabled={busy}
              onClick={() => {
                setCreating(true)
                setAgentSubTab('config')
                setDefinition(newAgentDefinition())
                setModelNamesText('')
                setNewKey('')
                setError('')
                setNotice('')
              }}
            >
              <Plus className="h-3.5 w-3.5" />
              <span>新增 Agent</span>
            </Button>
          ) : (
            <Button
              variant="secondary"
              size="sm"
              disabled={busy}
              onClick={() => { void perform(() => loadCapabilities(), '已刷新能力目录。') }}
            >
              <RefreshCw className="h-3.5 w-3.5" />
              <span>刷新能力</span>
            </Button>
          )}
        </div>
      </header>

      {/* 顶部横向主 Tab（对齐项目工作区风格） */}
      <nav
        aria-label="Agent 管理视图切换"
        className="flex flex-wrap items-center gap-1 border-b border-white/[0.08] pb-2"
      >
        <button
          type="button"
          aria-current={mainTab === 'agents' ? 'page' : undefined}
          onClick={() => setMainTab('agents')}
          className={cn(
            'inline-flex h-8 cursor-pointer items-center gap-1.5 rounded-lg px-3 text-xs font-medium transition-all duration-150',
            mainTab === 'agents'
              ? 'bg-white text-zinc-950 shadow-xs'
              : 'text-zinc-400 hover:bg-white/[0.06] hover:text-zinc-100',
          )}
        >
          <Bot size={14} aria-hidden="true" />
          <span>Agent 配置</span>
          <span className={cn('rounded px-1.5 py-0.5 text-[10px] tabular-nums leading-none', mainTab === 'agents' ? 'bg-zinc-900/10 text-zinc-700' : 'bg-white/[0.06] text-zinc-500')}>
            {items.length}
          </span>
        </button>

        <button
          type="button"
          aria-current={mainTab === 'capabilities' ? 'page' : undefined}
          onClick={() => setMainTab('capabilities')}
          className={cn(
            'inline-flex h-8 cursor-pointer items-center gap-1.5 rounded-lg px-3 text-xs font-medium transition-all duration-150',
            mainTab === 'capabilities'
              ? 'bg-white text-zinc-950 shadow-xs'
              : 'text-zinc-400 hover:bg-white/[0.06] hover:text-zinc-100',
          )}
        >
          <Wrench size={14} aria-hidden="true" />
          <span>能力管理</span>
          <span className={cn('rounded px-1.5 py-0.5 text-[10px] tabular-nums leading-none', mainTab === 'capabilities' ? 'bg-zinc-900/10 text-zinc-700' : 'bg-white/[0.06] text-zinc-500')}>
            {options.length}
          </span>
        </button>
      </nav>

      {error && (
        <p role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-2.5 text-xs text-red-300">
          {error}
        </p>
      )}
      {notice && (
        <p role="status" className="rounded-xl border border-emerald-500/30 bg-emerald-500/10 px-4 py-2.5 text-xs text-emerald-300">
          {notice}
        </p>
      )}

      {mainTab === 'capabilities' ? (
        <AdminAgentCapabilityWorkspace
          accessToken={token}
          capabilities={options}
          agents={items}
          selectedCapability={selectedCapability}
          onSelectCapability={setSelectedCapability}
          onOpenAgent={openAgentFromCapability}
          onRefreshCapabilities={loadCapabilities}
        />
      ) : (
        <div className="grid grid-cols-1 gap-5 lg:grid-cols-[272px_minmax(0,1fr)]">
          {/* 左侧 Agent 中文目录 */}
          <aside
            aria-label="Agent 配置列表"
            className="flex flex-col gap-2.5 self-start rounded-2xl border border-white/[0.08] bg-[#111113] p-3 lg:sticky lg:top-4 lg:max-h-[calc(100vh-180px)]"
          >
            <div className="relative">
              <Search size={13} aria-hidden="true" className="pointer-events-none absolute top-1/2 left-2.5 -translate-y-1/2 text-zinc-500" />
              <Input
                aria-label="搜索 Agent"
                value={agentQuery}
                onChange={(event) => setAgentQuery(event.target.value)}
                placeholder="搜索 Agent 名称…"
                className="h-8 bg-[#16161a] pl-8 text-xs"
              />
            </div>

            <div className="min-h-0 flex-1 space-y-1 overflow-y-auto pr-0.5">
              {creating && (
                <div className="flex w-full flex-col items-start gap-1 rounded-xl border border-white/[0.22] bg-white/[0.09] px-3 py-2.5 text-left">
                  <div className="flex w-full items-center justify-between gap-2">
                    <strong className="truncate text-xs font-medium text-white">
                      {definition.displayName?.trim() || '新建专业 Agent'}
                    </strong>
                    <span className="rounded bg-amber-500/20 px-1.5 py-0.5 text-[10px] text-amber-200">草稿</span>
                  </div>
                  <small className="text-[11px] text-zinc-400">待保存创建</small>
                </div>
              )}

              {filteredAgents.length === 0 ? (
                <p className="py-8 text-center text-xs text-zinc-500">没有匹配的 Agent</p>
              ) : (
                filteredAgents.map((item) => {
                  const active = !creating && item.profileId === key
                  const displayName = agentDisplayName(item)
                  return (
                    <button
                      key={item.profileId}
                      type="button"
                      disabled={busy}
                      onClick={() => { setCreating(false); setKey(item.profileId); setError(''); setNotice('') }}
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
                            内置
                          </span>
                        )}
                      </div>
                      <div className="flex w-full items-center justify-between gap-2 pl-3.5 text-[11px] text-zinc-500">
                        <span className="truncate">
                          {item.activeVersion ? `v${item.activeVersion} · 生效中` : `草稿 v${item.lastVersion || 1}`}
                        </span>
                        {!item.enabled && <span className="shrink-0 text-zinc-500">已禁用</span>}
                      </div>
                    </button>
                  )
                })
              )}
            </div>
          </aside>

          {/* 右侧 Agent 详情工作区 */}
          <main className="min-w-0 space-y-4">
            {/* 顶部统一详情卡 + 子页签 */}
            {creating ? (
              <section className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] px-5 py-4">
                <div className="space-y-1">
                  <div className="flex items-center gap-2">
                    <h2 className="text-[17px] font-semibold tracking-tight text-zinc-50">新增专业 Agent</h2>
                    <Badge variant="secondary" className="text-[10px]">草稿</Badge>
                  </div>
                  <p className="text-xs text-zinc-400">
                    创建后将保存为 v1 草稿，校验发布后才会被新任务选用。
                  </p>
                </div>
                <Button
                  variant="ghost"
                  size="sm"
                  disabled={busy}
                  onClick={() => { setCreating(false); setError(''); setNotice('') }}
                >
                  取消创建
                </Button>
              </section>
            ) : detail ? (
              <section className="space-y-3.5 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="min-w-0 space-y-1.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <h2 className="text-[17px] font-semibold tracking-tight text-zinc-50">
                        {activeAgentTitle}
                      </h2>
                      <Badge variant={detail.profile.enabled ? 'success' : 'secondary'} className="text-[10px]">
                        {detail.profile.enabled ? '启用中' : '已禁用'}
                      </Badge>
                      <Badge variant="secondary" className="border-white/[0.08] bg-transparent font-mono text-[10px] font-normal text-zinc-400">
                        {key}
                      </Badge>
                      {hasUnsavedDraftChanges && (
                        <span className="inline-flex items-center gap-1 rounded-md border border-amber-400/30 bg-amber-500/10 px-2 py-0.5 text-[10px] font-medium text-amber-200">
                          未保存更改
                        </span>
                      )}
                    </div>
                    {definition.description && (
                      <p className="line-clamp-2 text-xs leading-relaxed text-zinc-400">
                        {definition.description}
                      </p>
                    )}
                  </div>

                  <div className="flex flex-wrap items-center gap-2">
                    <div className="w-44">
                      <WorkspaceSelect
                        label="查看定义版本"
                        value={number ? String(number) : ''}
                        disabled={busy || !versionSelectOptions.length}
                        onChange={(val) => setNumber(Number(val))}
                        options={versionSelectOptions}
                      />
                    </div>
                    {canEdit ? (
                      <Button
                        size="sm"
                        disabled={busy}
                        onClick={() => { void save() }}
                      >
                        <Save className="h-3.5 w-3.5" />
                        <span>保存草稿</span>
                      </Button>
                    ) : (
                      <Button
                        size="sm"
                        variant="secondary"
                        disabled={busy || !version}
                        onClick={() => mutate('clone')}
                      >
                        <Plus className="h-3.5 w-3.5" />
                        <span>基于此版建草稿</span>
                      </Button>
                    )}
                    <Button
                      variant="ghost"
                      size="sm"
                      disabled={busy}
                      onClick={() => mutate('enable')}
                      className="border border-white/[0.09] text-zinc-300 hover:text-white"
                    >
                      <Power className="h-3.5 w-3.5" />
                      <span>{detail.profile.enabled ? '禁用' : '启用'}</span>
                    </Button>
                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label="刷新"
                      title="刷新服务器版本"
                      disabled={busy}
                      onClick={() => perform(() => reload(), '已刷新服务器版本。')}
                      className="h-8 w-8 border border-white/[0.09]"
                    >
                      <RefreshCw className="h-3.5 w-3.5" />
                    </Button>
                  </div>
                </div>

                {/* 详情二级页签：告别 2500px 堆叠长页 */}
                <div className="flex flex-wrap items-center gap-1 border-t border-white/[0.07] pt-3">
                  <SubTabButton
                    active={agentSubTab === 'config'}
                    icon={Sliders}
                    label="配置定义"
                    onClick={() => setAgentSubTab('config')}
                  />
                  <SubTabButton
                    active={agentSubTab === 'releases'}
                    icon={GitBranch}
                    label="版本与发布"
                    count={detail.versions?.length}
                    onClick={() => setAgentSubTab('releases')}
                  />
                  {!isPromptDesigner && (
                    <SubTabButton
                      active={agentSubTab === 'test'}
                      icon={Play}
                      label="沙箱测试"
                      onClick={() => setAgentSubTab('test')}
                    />
                  )}
                  <SubTabButton
                    active={agentSubTab === 'audits'}
                    icon={History}
                    label="审计日志"
                    count={audits.length}
                    onClick={() => setAgentSubTab('audits')}
                  />
                </div>
              </section>
            ) : null}

            {/* 加载态 */}
            {!creating && loadingDetail && !version && (
              <div className="flex items-center justify-center gap-2 rounded-2xl border border-white/[0.08] bg-[#111113] py-20 text-xs text-zinc-400">
                <LoaderCircle size={15} className="animate-spin" />
                <span>正在加载 Agent 定义…</span>
              </div>
            )}

            {/* 子页签 1：配置定义（创建或编辑/查看） */}
            {(creating || (version && agentSubTab === 'config')) && (
              <form onSubmit={save} className="space-y-4">
                <div className="space-y-4">
                  {/* 基础信息 */}
                  <section className="space-y-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <h3 className="text-xs font-semibold text-zinc-200">基础信息</h3>
                      <span className="text-[11px] text-zinc-500">
                        {creating ? '新建草稿' : `版本 v${number} · ${canEdit ? '草稿可编辑' : '已发布（只读）'}`}
                      </span>
                    </div>

                    {creating && (
                      <div className="space-y-1.5">
                        <Label>稳定标识（唯一英文编码）</Label>
                        <Input
                          required
                          disabled={busy}
                          value={newKey}
                          pattern="[a-z][a-z0-9_]{2,63}"
                          placeholder="例如：character_consistency_expert"
                          onChange={(event) => setNewKey(event.target.value)}
                          className="font-mono text-xs"
                        />
                      </div>
                    )}

                    <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2 lg:grid-cols-4">
                      <div className="space-y-1.5">
                        <Label>中文名称</Label>
                        <Input
                          required
                          disabled={busy || !canEdit}
                          maxLength={120}
                          placeholder="例如：角色一致性专家"
                          value={definition.displayName}
                          onChange={(event) => update('displayName', event.target.value)}
                        />
                      </div>
                      <div className="space-y-1.5">
                        <Label>固定角色族</Label>
                        <WorkspaceSelect
                          label="固定角色族"
                          disabled={busy || !canEdit || (detail?.profile.builtIn && !creating)}
                          value={definition.role}
                          options={roleOptions}
                          onChange={(val) => {
                            const role = String(val)
                            update('role', role)
                            update('permissionPolicy', 'READ_ONLY')
                            update('capabilities', newAgentDefinition().capabilities)
                            if (role === 'manga_director' && definition.model.selection === 'INHERIT_PARENT') {
                              update('model', { ...definition.model, selection: 'USER_SELECTABLE' })
                            }
                          }}
                        />
                      </div>
                      <div className="space-y-1.5">
                        <Label>业务权限</Label>
                        <WorkspaceSelect
                          label="业务权限"
                          disabled={busy || !canEdit || isAssetExtractor || isPromptDesigner}
                          value={definition.permissionPolicy}
                          options={permissionOptions}
                          onChange={(val) => {
                            const policy = String(val)
                            update('permissionPolicy', policy)
                            if (policy === 'READ_ONLY') {
                              update(
                                'capabilities',
                                definition.capabilities.filter(
                                  (name: string) => options.find((item) => item.name === name)?.requiredPermission === 'READ_ONLY',
                                ),
                              )
                            }
                          }}
                        />
                      </div>
                      <div className="space-y-1.5">
                        <Label>推理轮数上限</Label>
                        <Input
                          required
                          disabled={busy || !canEdit || isPromptDesigner}
                          type="number"
                          min={1}
                          max={32}
                          value={definition.maxTurns}
                          onChange={(event) => update('maxTurns', Number(event.target.value))}
                        />
                      </div>
                    </div>

                    <div className="space-y-1.5">
                      <Label>职责说明</Label>
                      <Textarea
                        required
                        readOnly={!canEdit}
                        disabled={busy}
                        rows={2}
                        maxLength={2000}
                        placeholder="简明描述该 Agent 负责的创作或分析环节"
                        value={definition.description}
                        onChange={(event) => { if (canEdit) update('description', event.target.value) }}
                        className={!canEdit ? 'text-zinc-300' : undefined}
                      />
                    </div>
                  </section>

                  {/* 能力白名单：直接显示中文名称，精简直观 */}
                  {!isPromptDesigner && (
                    <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex items-center gap-2">
                          <h3 className="text-xs font-semibold text-zinc-200">能力白名单</h3>
                          <span className="rounded-md bg-white/[0.06] px-2 py-0.5 text-[11px] tabular-nums text-zinc-400">
                            已启用 {enabledCapabilities.length} / {eligibleCapabilities.length}
                          </span>
                        </div>
                        <button
                          type="button"
                          onClick={() => openCapabilityDetail(enabledCapabilities[0]?.name || eligibleCapabilities[0]?.name || '')}
                          className="inline-flex cursor-pointer items-center gap-1 text-[11px] text-zinc-400 transition-colors hover:text-zinc-100"
                        >
                          <span>在能力管理中查看详情</span>
                          <ArrowRight size={12} />
                        </button>
                      </div>

                      {!canEdit || isAssetExtractor ? (
                        enabledCapabilities.length === 0 ? (
                          <p className="text-xs text-zinc-500">当前未配置任何业务能力。</p>
                        ) : (
                          <div className="flex flex-wrap gap-2">
                            {enabledCapabilities.map((item) => (
                              <button
                                key={item.name}
                                type="button"
                                title={item.description || item.name}
                                onClick={() => openCapabilityDetail(item.name)}
                                className="inline-flex cursor-pointer items-center gap-1.5 rounded-lg border border-white/[0.1] bg-[#16161a] px-2.5 py-1.5 text-xs text-zinc-200 transition-colors hover:border-white/[0.24] hover:bg-white/[0.08] hover:text-white"
                              >
                                <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-emerald-400/80" />
                                <span>{capabilityDisplayName(item.name)}</span>
                              </button>
                            ))}
                          </div>
                        )
                      ) : (
                        <div className="flex flex-wrap gap-2">
                          {eligibleCapabilities.map((item) => {
                            const checked = definition.capabilities.includes(item.name)
                            const blockedByReadOnly =
                              definition.permissionPolicy === 'READ_ONLY' && item.requiredPermission !== 'READ_ONLY'
                            return (
                              <button
                                key={item.name}
                                type="button"
                                disabled={busy || blockedByReadOnly}
                                title={blockedByReadOnly ? '当前为只读权限，不可启用变更类能力' : (item.description || item.name)}
                                onClick={() => update(
                                  'capabilities',
                                  checked
                                    ? definition.capabilities.filter((name: string) => name !== item.name)
                                    : [...definition.capabilities, item.name],
                                )}
                                className={cn(
                                  'inline-flex cursor-pointer items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-xs transition-all duration-150 disabled:cursor-not-allowed disabled:opacity-40',
                                  checked
                                    ? 'border-white/[0.26] bg-white/[0.11] font-medium text-white'
                                    : 'border-white/[0.08] bg-[#16161a] text-zinc-400 hover:border-white/[0.16] hover:text-zinc-200',
                                )}
                              >
                                <span
                                  aria-hidden="true"
                                  className={cn(
                                    'inline-flex h-3.5 w-3.5 items-center justify-center rounded border text-[10px]',
                                    checked
                                      ? 'border-white bg-white text-zinc-950'
                                      : 'border-white/[0.2] bg-transparent',
                                  )}
                                >
                                  {checked && <Check size={10} strokeWidth={3} />}
                                </span>
                                <span>{capabilityDisplayName(item.name)}</span>
                              </button>
                            )
                          })}
                        </div>
                      )}
                    </section>
                  )}

                  {/* 系统提示词 */}
                  <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex items-center gap-2">
                        <FileCode2 size={14} className="text-zinc-400" />
                        <h3 className="text-xs font-semibold text-zinc-200">系统提示词</h3>
                        <span className="text-[11px] tabular-nums text-zinc-500">
                          {(definition.systemPrompt || '').length} / 24000
                        </span>
                      </div>
                      <button
                        type="button"
                        onClick={() => { void copyPrompt() }}
                        className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-white/[0.08] bg-white/[0.03] px-2 py-1 text-[11px] text-zinc-400 transition-colors hover:border-white/[0.16] hover:text-zinc-100"
                      >
                        {copiedPrompt ? <Check size={11} className="text-emerald-400" /> : <Copy size={11} />}
                        <span>{copiedPrompt ? '已复制' : '复制'}</span>
                      </button>
                    </div>
                    <Textarea
                      aria-label="系统提示词"
                      required
                      readOnly={!canEdit}
                      disabled={busy}
                      rows={11}
                      maxLength={24000}
                      value={definition.systemPrompt}
                      onChange={(event) => { if (canEdit) update('systemPrompt', event.target.value) }}
                      className={cn('bg-[#0c0c0f] font-mono text-xs leading-relaxed', !canEdit && 'text-zinc-300')}
                    />
                  </section>

                  {/* 模型策略与预算上限 */}
                  <section className="grid grid-cols-1 gap-4 xl:grid-cols-2">
                    <div className="space-y-3.5 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                      <h3 className="text-xs font-semibold text-zinc-200">模型策略</h3>
                      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                        <div className="space-y-1.5">
                          <Label>选择方式</Label>
                          <WorkspaceSelect
                            label="模型选择方式"
                            disabled={busy || !canEdit || isAssetExtractor || isPromptDesigner}
                            value={definition.model.selection}
                            options={modelSelectionOptions}
                            onChange={(val) => update('model', { ...definition.model, selection: String(val) })}
                          />
                        </div>
                        <div className="space-y-1.5">
                          <Label>允许的模型名称（留空不限）</Label>
                          <Input
                            disabled={busy || !canEdit}
                            placeholder="逗号分隔，例如 gpt-4o, deepseek-chat"
                            value={modelNamesText}
                            onChange={(event) => {
                              setModelNamesText(event.target.value)
                              update('model', {
                                ...definition.model,
                                models: event.target.value.split(',').map((v) => v.trim()).filter(Boolean),
                              })
                            }}
                          />
                        </div>
                      </div>
                      <div className="space-y-1.5">
                        <Label>允许的协议类型（不勾选则允许全部）</Label>
                        <div className="flex flex-wrap gap-1.5">
                          {providers.map((provider) => {
                            const checked = definition.model.providers.includes(provider)
                            return (
                              <button
                                key={provider}
                                type="button"
                                disabled={busy || !canEdit}
                                onClick={() => update('model', {
                                  ...definition.model,
                                  providers: checked
                                    ? definition.model.providers.filter((v: string) => v !== provider)
                                    : [...definition.model.providers, provider],
                                })}
                                className={cn(
                                  'inline-flex cursor-pointer items-center gap-1.5 rounded-lg border px-2.5 py-1 text-[11px] font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-60',
                                  checked
                                    ? 'border-white/[0.25] bg-white/[0.11] text-white'
                                    : 'border-white/[0.08] bg-[#16161a] text-zinc-400 hover:text-zinc-200',
                                )}
                              >
                                {checked && <Check size={10} />}
                                <span>{provider}</span>
                              </button>
                            )
                          })}
                        </div>
                      </div>
                    </div>

                    <div className="space-y-3.5 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                      <h3 className="text-xs font-semibold text-zinc-200">预算上限</h3>
                      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
                        {Object.entries(AGENT_BUDGET_LABEL).map(([field, label]) => (
                          <div key={field} className="space-y-1.5">
                            <Label className="truncate text-[11px]">{label}</Label>
                            <Input
                              required
                              disabled={busy || !canEdit || isPromptDesigner}
                              type="number"
                              min={field === 'maxRepairRounds' ? 0 : 1}
                              value={definition.budget[field]}
                              onChange={(event) => update('budget', { ...definition.budget, [field]: Number(event.target.value) })}
                            />
                          </div>
                        ))}
                      </div>
                    </div>
                  </section>
                </div>

                {canEdit && (
                  <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-white/[0.1] bg-[#141418] px-4 py-3">
                    <span className="text-xs text-zinc-400">
                      {creating
                        ? '填写完成后将创建为 v1 草稿。'
                        : hasUnsavedDraftChanges
                          ? '当前草稿有未保存修改，保存后即可前往发布。'
                          : '草稿已与服务器同步，可前往「版本与发布」发布此版本。'}
                    </span>
                    <div className="flex items-center gap-2">
                      {!creating && !hasUnsavedDraftChanges && (
                        <Button
                          type="button"
                          variant="secondary"
                          size="sm"
                          onClick={() => setAgentSubTab('releases')}
                        >
                          <ShieldCheck size={13} />
                          <span>前往发布 v{number}</span>
                        </Button>
                      )}
                      <Button type="submit" size="sm" disabled={busy}>
                        <Save size={13} />
                        <span>{creating ? '创建草稿' : '保存草稿'}</span>
                      </Button>
                    </div>
                  </div>
                )}
              </form>
            )}

            {/* 子页签 2：版本与发布（版本列表 + 发布/回滚 + 差异对比） */}
            {!creating && version && agentSubTab === 'releases' && (
              <div className="space-y-4">
                <section className="space-y-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                      <ShieldCheck className="h-4 w-4 text-zinc-400" />
                      发布与回滚
                    </h3>
                    <span className="text-xs text-zinc-500">
                      当前选中：v{number}（{version.status === AGENT_VERSION_STATUS.DRAFT ? '草稿' : '已发布'}）
                    </span>
                  </div>

                  {/* 版本时间线选择 */}
                  <div className="grid grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-3">
                    {(detail?.versions ?? []).map((item: any) => {
                      const current = item.version === number
                      const active = detail?.profile.activeVersion === item.version
                      return (
                        <button
                          key={item.version}
                          type="button"
                          onClick={() => setNumber(item.version)}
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
                              {active && <Badge variant="success" className="text-[10px]">当前生效</Badge>}
                              <Badge variant="secondary" className="text-[10px]">
                                {item.status === AGENT_VERSION_STATUS.DRAFT ? '草稿' : '已发布'}
                              </Badge>
                            </div>
                          </div>
                          <small className="truncate text-[11px] text-zinc-500">
                            {item.publishedAt ? `发布于 ${item.publishedAt}` : `更新人 ${item.updatedBy || '—'}`}
                          </small>
                        </button>
                      )
                    })}
                  </div>

                  <div className="flex flex-wrap items-end gap-3 border-t border-white/[0.07] pt-4">
                    <div className="min-w-[220px] flex-1 space-y-1.5">
                      <Label>操作说明（写入审计日志）</Label>
                      <Input
                        maxLength={1000}
                        placeholder="选填：记录本次发布或回滚的原因"
                        value={comment}
                        disabled={busy}
                        onChange={(event) => setComment(event.target.value)}
                      />
                    </div>
                    {version.status === AGENT_VERSION_STATUS.DRAFT ? (
                      <Button
                        disabled={busy || hasUnsavedDraftChanges}
                        onClick={() => mutate('publish')}
                      >
                        校验并发布 v{number}
                      </Button>
                    ) : (
                      <Button
                        variant="secondary"
                        disabled={busy || detail?.profile.activeVersion === number}
                        onClick={() => mutate('rollback')}
                      >
                        回滚发布指针至 v{number}
                      </Button>
                    )}
                  </div>
                </section>

                <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                      <GitCompare className="h-4 w-4 text-zinc-400" />
                      版本差异对比
                    </h3>
                    <div className="w-44">
                      <WorkspaceSelect
                        label="选择基准版本"
                        value={compareNumber}
                        placeholder="选择对比版本"
                        onChange={(val) => setCompareNumber(String(val))}
                        options={[
                          { value: '', label: '不对比' },
                          ...(detail?.versions ?? []).map((item: any) => ({
                            value: String(item.version),
                            label: `对比 v${item.version}`,
                          })),
                        ]}
                      />
                    </div>
                  </div>

                  {!compareNumber ? (
                    <p className="text-xs text-zinc-500">选择任意历史版本，与当前查看的 v{number} 逐项对比差异。</p>
                  ) : comparison && !diffs.length ? (
                    <p className="text-xs text-zinc-400">两个版本的定义内容完全一致。</p>
                  ) : (
                    <div className="space-y-3">
                      {diffs.map((diff: any) => (
                        <article key={diff.key} className="space-y-1.5">
                          <h4 className="text-xs font-medium text-zinc-300">{diff.label}</h4>
                          <div className="grid grid-cols-1 gap-2 md:grid-cols-2">
                            <pre aria-label="原版本" className="overflow-x-auto whitespace-pre-wrap rounded-xl border border-white/[0.07] bg-black/40 p-3 text-xs text-zinc-400">
                              {diff.before}
                            </pre>
                            <pre aria-label="当前版本" className="overflow-x-auto whitespace-pre-wrap rounded-xl border border-white/[0.12] bg-[#16161a] p-3 text-xs text-zinc-100">
                              {diff.after}
                            </pre>
                          </div>
                        </article>
                      ))}
                    </div>
                  )}
                </section>
              </div>
            )}

            {/* 子页签 3：沙箱测试 */}
            {!creating && version && !isPromptDesigner && agentSubTab === 'test' && (
              <section className="space-y-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                <div className="space-y-1">
                  <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                    <Play className="h-4 w-4 text-zinc-400" />
                    只读沙箱测试
                  </h3>
                  <p className="text-xs text-zinc-400">
                    「校验并预览」仅编译规格、不调用模型；「启动模型测试」使用你的文本模型运行只读会话，不触发提案写入或媒体生成。
                  </p>
                </div>

                <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
                  <div className="space-y-1.5">
                    <Label>测试项目</Label>
                    <WorkspaceSelect
                      label="测试项目"
                      value={testProject}
                      disabled={busy}
                      onChange={(val) => { setTestProject(String(val)); setPreview(null) }}
                      options={[
                        { value: '', label: '不绑定项目' },
                        ...projects.map((project) => ({ value: String(project.id), label: project.name })),
                      ]}
                    />
                  </div>
                  <div className="space-y-1.5">
                    <Label>文本模型配置</Label>
                    <WorkspaceSelect
                      label="文本模型配置"
                      value={testModel}
                      disabled={busy}
                      onChange={(val) => { setTestModel(String(val)); setPreview(null) }}
                      options={[
                        { value: '', label: '使用默认文本模型' },
                        ...models
                          .filter((m) => m.enabled && m.modelType === 'TEXT')
                          .map((m) => ({ value: String(m.id), label: `${m.name} · ${m.defaultModel}` })),
                      ]}
                    />
                  </div>
                </div>

                <div className="space-y-1.5">
                  <Label>测试问题</Label>
                  <Textarea
                    rows={3}
                    maxLength={12000}
                    value={testInstruction}
                    disabled={busy}
                    onChange={(event) => setTestInstruction(event.target.value)}
                  />
                </div>

                <div className="flex flex-wrap gap-2">
                  <Button
                    variant="secondary"
                    size="sm"
                    disabled={busy || !testInstruction.trim() || !detail?.profile.enabled}
                    onClick={() => runTest(false)}
                  >
                    校验并预览
                  </Button>
                  <Button
                    size="sm"
                    disabled={busy || testActive || !preview || !detail?.profile.enabled}
                    onClick={() => runTest(true)}
                  >
                    <Play className="h-3.5 w-3.5" />
                    <span>启动模型测试</span>
                  </Button>
                </div>

                {preview && (
                  <div className="space-y-1.5 rounded-xl border border-white/[0.08] bg-[#16161a] p-3.5 text-xs leading-relaxed text-zinc-300">
                    <div>模型：<strong className="text-zinc-100">{preview.model}</strong> · 轮数上限：{preview.maxTurns}</div>
                    <div>
                      只读能力：{(preview.capabilities || []).map(capabilityDisplayName).join('、') || '无'}
                    </div>
                    <div className="truncate font-mono text-[11px] text-zinc-500">
                      Kernel 指纹：{preview.fingerprint}
                    </div>
                  </div>
                )}

                {testRun && (
                  <div className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#16161a] p-3.5">
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-mono text-xs text-zinc-300">Run：{testRun.runId}</span>
                      {testActive && (
                        <Button
                          variant="destructive"
                          size="sm"
                          disabled={busy}
                          onClick={() => perform(() => cancelCreativeRun(token, testRun.runId), '已请求停止测试。')}
                        >
                          <Square className="h-3 w-3" />
                          <span>停止测试</span>
                        </Button>
                      )}
                    </div>
                    {testMessages.filter((m) => m.role === 'ASSISTANT').map((m) => (
                      <article key={m.projectionKey} className="rounded-lg border border-white/[0.06] bg-black/30 p-3 text-xs text-zinc-200">
                        <p className="whitespace-pre-wrap">{m.content || '正在执行…'}</p>
                        <small className="mt-1 block text-[11px] text-zinc-500">{m.status}</small>
                      </article>
                    ))}
                    <CreativeRunGraph accessToken={token} runId={testRun.runId} snapshot={null} />
                  </div>
                )}
              </section>
            )}

            {/* 子页签 4：审计日志 */}
            {!creating && version && agentSubTab === 'audits' && (
              <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
                <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                  <History className="h-4 w-4 text-zinc-400" />
                  操作审计日志
                </h3>
                {audits.length === 0 ? (
                  <p className="py-8 text-center text-xs text-zinc-500">暂无审计记录</p>
                ) : (
                  <div className="overflow-x-auto rounded-xl border border-white/[0.07]">
                    <table className="w-full border-collapse text-left text-xs">
                      <thead className="bg-white/[0.03] text-zinc-400">
                        <tr>
                          <th className="px-3.5 py-2.5 font-medium">操作</th>
                          <th className="px-3.5 py-2.5 font-medium">版本</th>
                          <th className="px-3.5 py-2.5 font-medium">生效指针</th>
                          <th className="px-3.5 py-2.5 font-medium">操作者</th>
                          <th className="px-3.5 py-2.5 font-medium">时间与说明</th>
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
                  <Button
                    variant="secondary"
                    size="sm"
                    disabled={busy}
                    onClick={() => perform(async () => {
                      const page = await getAgentAudits(token, key, audits.at(-1)?.id)
                      setAudits((current) => [...current, ...page])
                      setMoreAudits(page.length === AGENT_AUDIT_PAGE_SIZE)
                    }, '已加载更早审计记录。')}
                  >
                    加载更早记录
                  </Button>
                )}
              </section>
            )}
          </main>
        </div>
      )}
    </section>
  )
}

function SubTabButton({
  active,
  icon: Icon,
  label,
  count,
  onClick,
}: {
  active: boolean
  icon: typeof Sliders
  label: string
  count?: number
  onClick: () => void
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={cn(
        'inline-flex h-7 cursor-pointer items-center gap-1.5 rounded-lg px-2.5 text-xs font-medium transition-colors',
        active
          ? 'bg-white/[0.12] text-white'
          : 'text-zinc-400 hover:bg-white/[0.05] hover:text-zinc-200',
      )}
    >
      <Icon size={12} aria-hidden="true" />
      <span>{label}</span>
      {count != null && count > 0 && (
        <span className="rounded bg-white/[0.08] px-1.5 py-0.5 text-[10px] leading-none tabular-nums text-zinc-400">
          {count}
        </span>
      )}
    </button>
  )
}

function auditBadgeVariant(action: string): 'success' | 'warning' | 'destructive' | 'secondary' {
  if (action === 'PUBLISHED' || action === 'ENABLED') return 'success'
  if (action === 'ROLLED_BACK') return 'warning'
  if (action === 'DISABLED') return 'destructive'
  return 'secondary'
}
