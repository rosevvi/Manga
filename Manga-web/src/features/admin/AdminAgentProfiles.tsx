import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import {
  Bot,
  GitBranch,
  History,
  LoaderCircle,
  Play,
  Plus,
  Power,
  RefreshCw,
  Save,
  Sliders,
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
  AGENT_AUDIT_PAGE_SIZE,
  AGENT_VERSION_STATUS,
  IMPORT_ASSET_TOOLS,
  agentDisplayName,
  capabilityDisplayName,
  isSingleTurnDraftRole,
  newAgentDefinition,
} from '@/constants/agentProfile'
import { APPROVAL_POLL_MS } from '@/constants/changeSet'
import { compareAgentDefinitions } from '@/components/agentProfileComparison'
import { getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import WorkspaceSelect from '@/components/WorkspaceSelect'
import AdminAgentAuditsTab from './AdminAgentAuditsTab'
import AdminAgentCapabilityWorkspace from './AdminAgentCapabilityWorkspace'
import AdminAgentConfigForm from './AdminAgentConfigForm'
import AdminAgentListSidebar from './AdminAgentListSidebar'
import AdminAgentReleasesTab from './AdminAgentReleasesTab'
import AdminAgentSandboxTestTab from './AdminAgentSandboxTestTab'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'
import type {
  AdminProjectOption,
  AgentAuditEntry,
  AgentCapabilityOption,
  AgentConversationMessage,
  AgentDefinitionDraft,
  AgentProfileDetail,
  AgentProfileSummary,
  AgentTestRun,
  AgentVersionDetail,
  AgentVersionPreview,
} from '@/types/agentProfile'
import type { AiProviderConfig } from '@/types/aiProvider'

interface AdminAgentProfilesProps {
  accessToken?: string | null
  projects?: AdminProjectOption[]
}

type MainTab = 'agents' | 'capabilities'
type AgentSubTab = 'config' | 'releases' | 'test' | 'audits'

/** 沙箱测试轮询允许的最大连续失败次数，超过后停止自动轮询避免死循环请求。 */
const MAX_SANDBOX_POLL_FAILURES = 5

/** 管理员 Agent 与能力目录控制台（Obsidian Studio 主从双栏 + 横向 Tab 布局）。 */
export default function AdminAgentProfiles({ accessToken, projects = [] }: AdminAgentProfilesProps) {
  const { t } = useTranslation()
  const token = accessToken ?? ''

  const [mainTab, setMainTab] = useState<MainTab>('agents')
  const [agentSubTab, setAgentSubTab] = useState<AgentSubTab>('config')
  const [agentQuery, setAgentQuery] = useState('')
  const [selectedCapability, setSelectedCapability] = useState('')

  const [items, setItems] = useState<AgentProfileSummary[]>([])
  const [options, setOptions] = useState<AgentCapabilityOption[]>([])
  const [providers, setProviders] = useState<string[]>([])
  const [models, setModels] = useState<AiProviderConfig[]>([])
  const [key, setKey] = useState('')
  const [newKey, setNewKey] = useState('')
  const [creating, setCreating] = useState(false)
  const [detail, setDetail] = useState<AgentProfileDetail | null>(null)
  const [number, setNumber] = useState<number | null>(null)
  const [version, setVersion] = useState<AgentVersionDetail | null>(null)
  const [definition, setDefinition] = useState<AgentDefinitionDraft>(newAgentDefinition)
  const [modelNamesText, setModelNamesText] = useState('')
  const [compareNumber, setCompareNumber] = useState('')
  const [comparison, setComparison] = useState<AgentDefinitionDraft | null>(null)
  const [audits, setAudits] = useState<AgentAuditEntry[]>([])
  const [moreAudits, setMoreAudits] = useState(false)
  const [comment, setComment] = useState('')
  const [testProject, setTestProject] = useState('')
  const [testModel, setTestModel] = useState('')
  const [testInstruction, setTestInstruction] = useState(() => t('adminAgents.test.defaultInstruction'))
  const [preview, setPreview] = useState<AgentVersionPreview | null>(null)
  const [testRun, setTestRun] = useState<AgentTestRun | null>(null)
  const [testMessages, setTestMessages] = useState<AgentConversationMessage[]>([])
  const [testActive, setTestActive] = useState(false)
  const [busy, setBusy] = useState(false)
  const [loadingDetail, setLoadingDetail] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const scope = useRef(0)

  const canEdit = creating || version?.status === AGENT_VERSION_STATUS.DRAFT
  const isPromptDesigner = isSingleTurnDraftRole(definition.role)
  const isAssetExtractor = definition.role === 'chapter_asset_extractor'
  const detailProfileId = detail?.profile.profileId ?? null
  const testConversationId = testRun?.conversationId ?? null

  const loadCapabilities = useCallback(async () => {
    if (!token) return
    const caps = await getAgentCapabilities(token)
    setOptions(caps)
    setSelectedCapability((current) => (current && caps.some((item) => item.name === current) ? current : caps[0]?.name || ''))
  }, [token])

  // 1. 初始化加载：目录、能力列表、协议与模型配置（仅在登录令牌变更时触发）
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
        if (stopped) return
        setItems(list)
        setOptions(caps)
        setProviders(protocols)
        setModels(configs)
        setKey((current) => (current && list.some((item) => item.profileId === current) ? current : list[0]?.profileId || ''))
        setSelectedCapability((current) => (current && caps.some((item) => item.name === current) ? current : caps[0]?.name || ''))
      })
      .catch((failure: unknown) => {
        if (!stopped) setError(getErrorMessage(failure))
      })
    return () => {
      stopped = true
      scope.current += 1
    }
  }, [token])

  // 2. 选中 Agent 同步：加载聚合详情与审计记录，并重置当前预览/对比/测试状态
  useEffect(() => {
    let stopped = false
    scope.current += 1
    setDetail(null)
    setVersion(null)
    setPreview(null)
    setComparison(null)
    setCompareNumber('')
    setTestRun(null)
    setTestMessages([])
    setTestActive(false)
    setComment('')
    if (!key || creating || !token) {
      setLoadingDetail(false)
      return () => { stopped = true }
    }
    setLoadingDetail(true)
    Promise.all([getAdminAgent(token, key), getAgentAudits(token, key)])
      .then(([value, log]) => {
        if (stopped) return
        setDetail(value)
        setNumber(value.profile.activeVersion || value.versions[0]?.version || null)
        setAudits(log)
        setMoreAudits(log.length === AGENT_AUDIT_PAGE_SIZE)
      })
      .catch((failure: unknown) => {
        if (!stopped) {
          setError(getErrorMessage(failure))
          setLoadingDetail(false)
        }
      })
    return () => {
      stopped = true
      scope.current += 1
    }
  }, [token, key, creating])

  // 3. 选中版本同步：加载指定版本的完整定义
  useEffect(() => {
    let stopped = false
    setVersion(null)
    setPreview(null)
    setComparison(null)
    setCompareNumber('')
    if (!key || !number || creating || detailProfileId !== key || !token) {
      return () => { stopped = true }
    }
    setLoadingDetail(true)
    getAgentVersion(token, key, number)
      .then((value) => {
        if (stopped) return
        setVersion(value)
        setDefinition(value.definition)
        setModelNamesText(value.definition.model.models.join(', '))
        setLoadingDetail(false)
      })
      .catch((failure: unknown) => {
        if (!stopped) {
          setError(getErrorMessage(failure))
          setLoadingDetail(false)
        }
      })
    return () => { stopped = true }
  }, [token, key, number, creating, detailProfileId])

  // 4. 单轮草稿角色隐藏沙箱测试页签
  useEffect(() => {
    if (isPromptDesigner && agentSubTab === 'test') {
      setAgentSubTab('config')
    }
  }, [isPromptDesigner, agentSubTab])

  // 5. 对比基准版本同步
  useEffect(() => {
    let stopped = false
    setComparison(null)
    if (compareNumber && key && token) {
      getAgentVersion(token, key, Number(compareNumber))
        .then((value) => { if (!stopped) setComparison(value.definition) })
        .catch((failure: unknown) => { if (!stopped) setError(getErrorMessage(failure)) })
    }
    return () => { stopped = true }
  }, [token, key, compareNumber])

  // 6. 沙箱运行状态轮询：以 conversationId 原始值为依赖，基于后端 activeRun 终态收敛，并在连续错误达上限时停止
  useEffect(() => {
    if (!testConversationId || !token) return undefined
    let stopped = false
    let timer: number | undefined
    let consecutiveFailures = 0

    const refresh = async () => {
      try {
        const history = await getCreativeConversationHistory(token, testConversationId)
        if (stopped) return
        consecutiveFailures = 0
        setTestMessages(history.messages)
        const active = Boolean(history.activeRun)
        setTestActive(active)
        if (active) {
          timer = window.setTimeout(() => { void refresh() }, APPROVAL_POLL_MS)
        }
      } catch (failure: unknown) {
        if (stopped) return
        consecutiveFailures += 1
        setError(getErrorMessage(failure))
        if (consecutiveFailures < MAX_SANDBOX_POLL_FAILURES) {
          timer = window.setTimeout(() => { void refresh() }, APPROVAL_POLL_MS)
        } else {
          setTestActive(false)
          toast.error(t('adminAgents.test.pollStopped'))
        }
      }
    }
    void refresh()
    return () => {
      stopped = true
      if (timer !== undefined) window.clearTimeout(timer)
    }
  }, [token, testConversationId, t])

  const updateField = <K extends keyof AgentDefinitionDraft>(field: K, value: AgentDefinitionDraft[K]) => {
    setDefinition((current) => ({ ...current, [field]: value }))
    setPreview(null)
  }

  const reload = async (nextNumber?: number) => {
    const [value, list, log] = await Promise.all([
      getAdminAgent(token, key),
      listAdminAgents(token),
      getAgentAudits(token, key),
    ])
    setDetail(value)
    setItems(list)
    setAudits(log)
    setMoreAudits(log.length === AGENT_AUDIT_PAGE_SIZE)
    const next = nextNumber ?? number
    setNumber(next)
    if (next == null) return
    const data = await getAgentVersion(token, key, next)
    setVersion(data)
    setDefinition(data.definition)
    setModelNamesText(data.definition.model.models.join(', '))
    setPreview(null)
  }

  const perform = async (action: () => Promise<void>, message: string) => {
    if (busy) return
    const expected = scope.current
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await action()
      if (scope.current === expected) {
        setNotice(message)
        toast.success(message)
      }
    } catch (failure: unknown) {
      if (scope.current === expected) {
        const msg = getErrorMessage(failure)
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
      } else if (number != null && detail) {
        await updateAgentDraft(token, key, number, { expectedRevision: detail.profile.revision, definition })
        await reload()
      }
    }, t('adminAgents.toast.draftSaved'))
  }

  const mutate = (kind: 'clone' | 'publish' | 'rollback' | 'enable') =>
    perform(async () => {
      if (!detail) return
      const revision = detail.profile.revision
      if (kind === 'clone' && version) {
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
    }, kind === 'clone' ? t('adminAgents.toast.draftCloned') : t('adminAgents.toast.actionRecorded'))

  const runTest = (start: boolean) =>
    perform(async () => {
      if (number == null || !version) return
      if (compareAgentDefinitions(version.definition, definition).length) {
        throw new Error(t('adminAgents.toast.saveBeforeTest'))
      }
      const payload = {
        requestId: crypto.randomUUID(),
        projectId: testProject ? Number(testProject) : null,
        modelConfigId: testModel ? Number(testModel) : null,
        instruction: testInstruction,
        definitionFingerprint: version.fingerprint,
      }
      if (start) {
        const run = await testAgentVersion(token, key, number, payload)
        setTestRun(run)
        setTestActive(true)
        setTestMessages([])
      } else {
        setPreview(await previewAgentVersion(token, key, number, payload))
      }
    }, start ? t('adminAgents.toast.testStarted') : t('adminAgents.toast.previewPassed'))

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
      || item.profileId.toLowerCase().includes(keyword),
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
  const diffs = useMemo(() => compareAgentDefinitions(comparison, definition), [comparison, definition])
  const activeAgentTitle = creating
    ? (definition.displayName.trim() || t('adminAgents.list.newDraftTitle'))
    : (definition.displayName.trim() || agentDisplayName(detail?.profile || { profileId: key }))

  const versionSelectOptions = useMemo(
    () => (detail?.versions ?? []).map((item) => {
      const statusLabel = item.status === AGENT_VERSION_STATUS.DRAFT
        ? t('adminAgents.list.draftBadge')
        : t('adminAgents.list.publishedBadge')
      const activeSuffix = detail?.profile.activeVersion === item.version
        ? ` · ${t('adminAgents.list.activeBadge')}`
        : ''
      return {
        value: String(item.version),
        label: `v${item.version} · ${statusLabel}${activeSuffix}`,
      }
    }),
    [detail?.versions, detail?.profile.activeVersion, t],
  )

  return (
    <section className="mx-auto w-full max-w-[1320px] space-y-4 px-1 pb-10 text-[13px] animate-studio-fade">
      {/* 紧凑工作室页头 */}
      <header className="flex flex-wrap items-center justify-between gap-3">
        <div className="space-y-0.5">
          <h1 className="text-[19px] font-semibold tracking-tight text-zinc-50">{t('adminAgents.title')}</h1>
          <p className="text-xs text-zinc-400">{t('adminAgents.subtitle')}</p>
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
              <span>{t('adminAgents.newAgent')}</span>
            </Button>
          ) : (
            <Button
              variant="secondary"
              size="sm"
              disabled={busy}
              onClick={() => { void perform(() => loadCapabilities(), t('adminAgents.refreshedCapabilities')) }}
            >
              <RefreshCw className="h-3.5 w-3.5" />
              <span>{t('adminAgents.refreshCapabilities')}</span>
            </Button>
          )}
        </div>
      </header>

      {/* 顶部横向主 Tab */}
      <nav
        aria-label={t('adminAgents.navLabel')}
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
          <span>{t('adminAgents.tab.agents')}</span>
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
          <span>{t('adminAgents.tab.capabilities')}</span>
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
          <AdminAgentListSidebar
            agents={filteredAgents}
            selectedProfileId={key}
            creating={creating}
            creatingDisplayName={definition.displayName}
            query={agentQuery}
            busy={busy}
            onQueryChange={setAgentQuery}
            onSelectAgent={(profileId) => {
              setCreating(false)
              setKey(profileId)
              setError('')
              setNotice('')
            }}
          />

          <main className="min-w-0 space-y-4">
            {/* 顶部统一详情卡 + 子页签 */}
            {creating ? (
              <section className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] px-5 py-4">
                <div className="space-y-1">
                  <div className="flex items-center gap-2">
                    <h2 className="text-[17px] font-semibold tracking-tight text-zinc-50">
                      {t('adminAgents.header.creatingTitle')}
                    </h2>
                    <Badge variant="secondary" className="text-[10px]">
                      {t('adminAgents.list.draftBadge')}
                    </Badge>
                  </div>
                  <p className="text-xs text-zinc-400">{t('adminAgents.header.creatingHint')}</p>
                </div>
                <Button
                  variant="ghost"
                  size="sm"
                  disabled={busy}
                  onClick={() => { setCreating(false); setError(''); setNotice('') }}
                >
                  {t('adminAgents.header.cancelCreate')}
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
                        {detail.profile.enabled ? t('adminAgents.header.enabled') : t('adminAgents.header.disabled')}
                      </Badge>
                      <Badge variant="secondary" className="border-white/[0.08] bg-transparent font-mono text-[10px] font-normal text-zinc-400">
                        {key}
                      </Badge>
                      {hasUnsavedDraftChanges && (
                        <span className="inline-flex items-center gap-1 rounded-md border border-amber-400/30 bg-amber-500/10 px-2 py-0.5 text-[10px] font-medium text-amber-200">
                          {t('adminAgents.header.unsaved')}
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
                        label={t('adminAgents.header.versionLabel')}
                        value={number ? String(number) : ''}
                        disabled={busy || !versionSelectOptions.length}
                        onChange={(val) => setNumber(Number(val))}
                        options={versionSelectOptions}
                      />
                    </div>
                    {canEdit ? (
                      <Button size="sm" disabled={busy} onClick={() => { void save() }}>
                        <Save className="h-3.5 w-3.5" />
                        <span>{t('adminAgents.header.saveDraft')}</span>
                      </Button>
                    ) : (
                      <Button
                        size="sm"
                        variant="secondary"
                        disabled={busy || !version}
                        onClick={() => { void mutate('clone') }}
                      >
                        <Plus className="h-3.5 w-3.5" />
                        <span>{t('adminAgents.header.cloneDraft')}</span>
                      </Button>
                    )}
                    <Button
                      variant="ghost"
                      size="sm"
                      disabled={busy}
                      onClick={() => { void mutate('enable') }}
                      className="border border-white/[0.09] text-zinc-300 hover:text-white"
                    >
                      <Power className="h-3.5 w-3.5" />
                      <span>
                        {detail.profile.enabled ? t('adminAgents.header.disable') : t('adminAgents.header.enable')}
                      </span>
                    </Button>
                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label={t('adminAgents.header.refresh')}
                      title={t('adminAgents.header.refreshTitle')}
                      disabled={busy}
                      onClick={() => { void perform(() => reload(), t('adminAgents.header.refreshed')) }}
                      className="h-8 w-8 border border-white/[0.09]"
                    >
                      <RefreshCw className="h-3.5 w-3.5" />
                    </Button>
                  </div>
                </div>

                {/* 详情二级页签 */}
                <div className="flex flex-wrap items-center gap-1 border-t border-white/[0.07] pt-3">
                  <SubTabButton
                    active={agentSubTab === 'config'}
                    icon={Sliders}
                    label={t('adminAgents.subTab.config')}
                    onClick={() => setAgentSubTab('config')}
                  />
                  <SubTabButton
                    active={agentSubTab === 'releases'}
                    icon={GitBranch}
                    label={t('adminAgents.subTab.releases')}
                    count={detail.versions.length}
                    onClick={() => setAgentSubTab('releases')}
                  />
                  {!isPromptDesigner && (
                    <SubTabButton
                      active={agentSubTab === 'test'}
                      icon={Play}
                      label={t('adminAgents.subTab.test')}
                      onClick={() => setAgentSubTab('test')}
                    />
                  )}
                  <SubTabButton
                    active={agentSubTab === 'audits'}
                    icon={History}
                    label={t('adminAgents.subTab.audits')}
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
                <span>{t('adminAgents.loadingDetail')}</span>
              </div>
            )}

            {/* 子页签 1：配置定义 */}
            {(creating || (version && agentSubTab === 'config')) && (
              <AdminAgentConfigForm
                creating={creating}
                builtIn={Boolean(detail?.profile.builtIn)}
                canEdit={canEdit}
                busy={busy}
                versionNumber={number}
                hasUnsavedDraftChanges={hasUnsavedDraftChanges}
                newProfileId={newKey}
                definition={definition}
                modelNamesText={modelNamesText}
                providers={providers}
                allCapabilities={options}
                eligibleCapabilities={eligibleCapabilities}
                enabledCapabilities={enabledCapabilities}
                onNewProfileIdChange={setNewKey}
                onUpdateField={updateField}
                onModelNamesTextChange={setModelNamesText}
                onOpenCapabilityDetail={openCapabilityDetail}
                onGoToReleases={() => setAgentSubTab('releases')}
                onSubmit={(event) => { void save(event) }}
              />
            )}

            {/* 子页签 2：版本与发布 */}
            {!creating && detail && version && number != null && agentSubTab === 'releases' && (
              <AdminAgentReleasesTab
                detail={detail}
                version={version}
                selectedVersionNumber={number}
                busy={busy}
                hasUnsavedDraftChanges={hasUnsavedDraftChanges}
                comment={comment}
                compareNumber={compareNumber}
                comparison={comparison}
                diffs={diffs}
                onSelectVersion={setNumber}
                onCommentChange={setComment}
                onCompareNumberChange={setCompareNumber}
                onPublish={() => { void mutate('publish') }}
                onRollback={() => { void mutate('rollback') }}
              />
            )}

            {/* 子页签 3：沙箱测试 */}
            {!creating && detail && version && !isPromptDesigner && agentSubTab === 'test' && (
              <AdminAgentSandboxTestTab
                accessToken={token}
                projects={projects}
                models={models}
                agentEnabled={detail.profile.enabled}
                busy={busy}
                testProject={testProject}
                testModel={testModel}
                testInstruction={testInstruction}
                preview={preview}
                testRun={testRun}
                testMessages={testMessages}
                testActive={testActive}
                onTestProjectChange={(value) => { setTestProject(value); setPreview(null) }}
                onTestModelChange={(value) => { setTestModel(value); setPreview(null) }}
                onTestInstructionChange={setTestInstruction}
                onPreview={() => { void runTest(false) }}
                onStartTest={() => { void runTest(true) }}
                onStopTest={() => {
                  if (!testRun) return
                  void perform(() => cancelCreativeRun(token, testRun.runId), t('adminAgents.toast.stopRequested'))
                }}
              />
            )}

            {/* 子页签 4：审计日志 */}
            {!creating && version && agentSubTab === 'audits' && (
              <AdminAgentAuditsTab
                audits={audits}
                moreAudits={moreAudits}
                busy={busy}
                onLoadMore={() => {
                  void perform(async () => {
                    const page = await getAgentAudits(token, key, audits.at(-1)?.id)
                    setAudits((current) => [...current, ...page])
                    setMoreAudits(page.length === AGENT_AUDIT_PAGE_SIZE)
                  }, t('adminAgents.toast.moreAuditsLoaded'))
                }}
              />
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
