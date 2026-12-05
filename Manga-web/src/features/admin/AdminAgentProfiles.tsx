import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Bot, GitCompare, History, Play, Plus, RefreshCw, ShieldCheck, Square } from 'lucide-react'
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
  AGENT_ROLE_LABEL,
  AGENT_VERSION_STATUS,
  IMPORT_ASSET_TOOLS,
  newAgentDefinition,
  PROMPT_DESIGNER_ROLE,
} from '@/constants/agentProfile'
import { APPROVAL_POLL_MS } from '@/constants/changeSet'
import { compareAgentDefinitions } from '@/components/agentProfileComparison'
import { toast } from '@/stores/toastStore'
import CreativeRunGraph from '@/components/CreativeRunGraph'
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

/** 管理员维护纯数据 Agent 定义，发布历史只读，测试走独立只读 Run（Obsidian 风格）。 */
export default function AdminAgentProfiles({ accessToken, projects = [] }: AdminAgentProfilesProps) {
  const token = accessToken ?? ''
  const [items, setItems] = useState<any[]>([])
  const [options, setOptions] = useState<any[]>([])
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
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const scope = useRef(0)

  const canEdit = creating || version?.status === AGENT_VERSION_STATUS.DRAFT
  const isPromptDesigner = definition.role === PROMPT_DESIGNER_ROLE
  const isAssetExtractor = definition.role === 'chapter_asset_extractor'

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
          setKey(list[0]?.profileId || '')
        }
      })
      .catch((failure: Error) => { if (!stopped) setError(failure.message) })
    return () => { stopped = true; scope.current += 1 }
  }, [token])

  useEffect(() => {
    let stopped = false
    scope.current += 1
    setDetail(null); setVersion(null); setPreview(null); setComparison(null); setCompareNumber('')
    setTestRun(null); setTestMessages([]); setTestActive(false)
    if (!key || creating || !token) return () => { stopped = true }
    Promise.all([getAdminAgent(token, key), getAgentAudits(token, key)])
      .then(([value, log]) => {
        if (!stopped) {
          setDetail(value)
          setNumber(value.profile.activeVersion || value.versions[0]?.version)
          setAudits(log)
          setMoreAudits(log.length === AGENT_AUDIT_PAGE_SIZE)
        }
      })
      .catch((failure: Error) => { if (!stopped) setError(failure.message) })
    return () => { stopped = true; scope.current += 1 }
  }, [token, key, creating])

  useEffect(() => {
    let stopped = false
    setVersion(null); setPreview(null); setComparison(null); setCompareNumber('')
    if (!key || !number || creating || detail?.profile.profileId !== key || !token) {
      return () => { stopped = true }
    }
    getAgentVersion(token, key, number)
      .then((value) => {
        if (!stopped) {
          setVersion(value)
          setDefinition(value.definition)
          setModelNamesText(value.definition.model.models.join(', '))
        }
      })
      .catch((failure: Error) => { if (!stopped) setError(failure.message) })
    return () => { stopped = true }
  }, [token, key, number, creating, detail?.profile.profileId])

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
      if (scope.current === expected) setNotice(message)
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

  const save = async (event: FormEvent) => {
    event.preventDefault()
    await perform(async () => {
      if (creating) {
        const value = await createAgentProfile(token, { profileId: newKey, definition })
        setItems(await listAdminAgents(token))
        setCreating(false)
        setKey(value.profile.profileId)
        setBusy(false)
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
      }
      if (kind === 'publish' && number != null) {
        await publishAgentVersion(token, key, number, { expectedRevision: revision, comment })
        await reload()
      }
      if (kind === 'rollback' && number != null) {
        await rollbackAgentVersion(token, key, number, { expectedRevision: revision, comment })
        await reload()
      }
      if (kind === 'enable') {
        await setAgentEnabled(token, key, { expectedRevision: revision, enabled: !detail.profile.enabled, comment })
        await reload()
      }
    }, '操作已记录；已有运行继续使用原快照。')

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

  const diffs = compareAgentDefinitions(comparison, definition)
  const selectClass = 'h-9 w-full rounded-lg border border-white/[0.11] bg-[#16161a] px-3 text-xs text-zinc-100 outline-none focus:border-white/30'

  return (
    <section className="mx-auto w-full max-w-[1320px] space-y-5 px-1 pb-10 text-[13px] animate-studio-fade">
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div className="space-y-1">
          <span className="inline-flex items-center gap-1.5 text-[11px] font-medium tracking-[0.16em] text-zinc-500 uppercase">
            <Bot className="h-3.5 w-3.5" />
            AGENT REGISTRY
          </span>
          <h1 className="text-[19px] font-semibold text-zinc-50">Agent 配置管理</h1>
          <p className="text-xs text-zinc-400">
            维护专业定义与发布版本。已发布内容不可修改，业务写入继续经过用户审批。
          </p>
        </div>
        <Button
          disabled={busy}
          onClick={() => {
            setCreating(true); setDefinition(newAgentDefinition()); setModelNamesText('')
            setNewKey(''); setError(''); setNotice('')
          }}
        >
          <Plus className="h-4 w-4" />
          <span>新增专业 Agent</span>
        </Button>
      </header>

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

      <div className="grid grid-cols-1 gap-5 lg:grid-cols-[260px_minmax(0,1fr)]">
        <nav aria-label="Agent 配置列表" className="space-y-1.5 rounded-2xl border border-white/[0.08] bg-[#111113] p-2.5">
          {items.map((item) => {
            const active = !creating && item.profileId === key
            return (
              <button
                key={item.profileId}
                type="button"
                disabled={busy}
                onClick={() => { setCreating(false); setKey(item.profileId); setError('') }}
                className={cn(
                  'flex w-full cursor-pointer flex-col items-start gap-1 rounded-xl border px-3 py-2.5 text-left transition-all duration-150',
                  active
                    ? 'border-white/[0.2] bg-white/[0.08] text-white'
                    : 'border-transparent bg-transparent text-zinc-400 hover:bg-white/[0.04] hover:text-zinc-200',
                )}
              >
                <strong className="w-full truncate text-xs font-semibold text-zinc-100">
                  {item.profileId}
                </strong>
                <small className="text-[11px] text-zinc-500">
                  {item.enabled ? '启用' : '禁用'} · {item.activeVersion ? `发布 v${item.activeVersion}` : '尚未发布'}
                </small>
              </button>
            )
          })}
        </nav>

        <main className="min-w-0 space-y-5">
          {!creating && detail && (
            <div className="flex flex-wrap items-center gap-2.5 rounded-2xl border border-white/[0.08] bg-[#111113] p-3.5">
              <strong className="font-mono text-sm text-zinc-50">{key}</strong>
              <Badge variant="secondary">revision {detail.profile.revision}</Badge>
              <select
                aria-label="查看定义版本"
                value={number || ''}
                disabled={busy}
                onChange={(event) => setNumber(Number(event.target.value))}
                className="h-8 rounded-lg border border-white/[0.11] bg-[#16161a] px-2.5 text-xs text-zinc-100"
              >
                {detail.versions.map((item: any) => (
                  <option key={item.version} value={item.version}>
                    v{item.version} · {item.status === AGENT_VERSION_STATUS.DRAFT ? '草稿' : '已发布'}
                    {detail.profile.activeVersion === item.version ? ' · 当前生效' : ''}
                  </option>
                ))}
              </select>
              <div className="ml-auto flex flex-wrap gap-2">
                <Button variant="secondary" size="sm" disabled={busy || !version} onClick={() => mutate('clone')}>
                  基于此版建草稿
                </Button>
                <Button variant="secondary" size="sm" disabled={busy} onClick={() => mutate('enable')}>
                  {detail.profile.enabled ? '禁用新调用' : '启用新调用'}
                </Button>
                <Button variant="outline" size="sm" disabled={busy} onClick={() => perform(() => reload(), '已刷新服务器版本。')}>
                  <RefreshCw className="h-3.5 w-3.5" />
                  <span>刷新</span>
                </Button>
              </div>
            </div>
          )}

          {(creating || version) && (
            <form onSubmit={save} className="rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
              <fieldset disabled={busy || !canEdit} className="space-y-4">
                <legend className="mb-3 text-sm font-semibold text-zinc-100">
                  {creating ? '创建专业定义' : `定义 v${number}${canEdit ? ' · 可编辑草稿' : ' · 发布内容只读'}`}
                </legend>

                {creating && (
                  <div className="space-y-1.5">
                    <Label>稳定标识</Label>
                    <Input
                      required
                      value={newKey}
                      pattern="[a-z][a-z0-9_]{2,63}"
                      placeholder="character_consistency_expert"
                      onChange={(event) => setNewKey(event.target.value)}
                    />
                  </div>
                )}

                <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2 lg:grid-cols-4">
                  <div className="space-y-1.5">
                    <Label>名称</Label>
                    <Input
                      required
                      maxLength={120}
                      value={definition.displayName}
                      onChange={(event) => update('displayName', event.target.value)}
                    />
                  </div>
                  <div className="space-y-1.5">
                    <Label>固定角色族</Label>
                    <select
                      value={definition.role}
                      disabled={detail?.profile.builtIn && !creating}
                      onChange={(event) => {
                        const role = event.target.value
                        update('role', role)
                        update('permissionPolicy', 'READ_ONLY')
                        update('capabilities', newAgentDefinition().capabilities)
                        if (role === 'manga_director' && definition.model.selection === 'INHERIT_PARENT') {
                          update('model', { ...definition.model, selection: 'USER_SELECTABLE' })
                        }
                      }}
                      className={selectClass}
                    >
                      {Object.entries(AGENT_ROLE_LABEL)
                        .filter(([value]) => (value !== 'chapter_asset_extractor' && value !== PROMPT_DESIGNER_ROLE) || definition.role === value)
                        .map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                    </select>
                  </div>
                  <div className="space-y-1.5">
                    <Label>业务权限</Label>
                    <select
                      disabled={isAssetExtractor || isPromptDesigner}
                      value={definition.permissionPolicy}
                      onChange={(event) => {
                        const policy = event.target.value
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
                      className={selectClass}
                    >
                      <option value="READ_ONLY">只读</option>
                      {isAssetExtractor && <option value="AUTOMATION">自动登记章节资产</option>}
                      {definition.role === 'manga_director' && <option value="PROPOSE_CHANGES">可提交审批提案</option>}
                    </select>
                  </div>
                  <div className="space-y-1.5">
                    <Label>推理轮数上限</Label>
                    <Input
                      required
                      disabled={isPromptDesigner}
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
                    rows={2}
                    maxLength={2000}
                    value={definition.description}
                    onChange={(event) => update('description', event.target.value)}
                  />
                </div>

                <div className="space-y-1.5">
                  <Label>系统提示词</Label>
                  <Textarea
                    required
                    rows={10}
                    maxLength={24000}
                    value={definition.systemPrompt}
                    onChange={(event) => update('systemPrompt', event.target.value)}
                    className="font-mono text-xs"
                  />
                </div>

                {!isPromptDesigner && (
                  <section className="space-y-2.5 border-t border-white/[0.07] pt-4">
                    <h3 className="text-xs font-semibold text-zinc-200">能力白名单</h3>
                    <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                      {options
                        .filter((item) => (IMPORT_ASSET_TOOLS.has(item.name)
                          ? isAssetExtractor
                          : !isAssetExtractor
                            && (definition.role === 'manga_director'
                              || newAgentDefinition().capabilities.includes(item.name)
                              || item.name === 'list_storyboard_shots')))
                        .map((item) => (
                          <label
                            key={item.name}
                            className="flex cursor-pointer items-start gap-2.5 rounded-xl border border-white/[0.07] bg-[#16161a] p-2.5 text-xs"
                          >
                            <input
                              type="checkbox"
                              disabled={isAssetExtractor}
                              checked={definition.capabilities.includes(item.name)}
                              onChange={(event) => update(
                                'capabilities',
                                event.target.checked
                                  ? [...definition.capabilities, item.name]
                                  : definition.capabilities.filter((name: string) => name !== item.name),
                              )}
                              className="mt-0.5"
                            />
                            <span className="min-w-0">
                              <strong className="block font-mono text-zinc-100">{item.name}</strong>
                              <small className="text-[11px] text-zinc-400">{item.description}</small>
                            </span>
                          </label>
                        ))}
                    </div>
                  </section>
                )}

                <section className="space-y-3 border-t border-white/[0.07] pt-4">
                  <h3 className="text-xs font-semibold text-zinc-200">模型策略</h3>
                  <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                    <div className="space-y-1.5">
                      <Label>选择方式</Label>
                      <select
                        disabled={isAssetExtractor || isPromptDesigner}
                        value={definition.model.selection}
                        onChange={(event) => update('model', { ...definition.model, selection: event.target.value })}
                        className={selectClass}
                      >
                        {Object.entries(AGENT_MODEL_SELECTION_LABEL)
                          .filter(([value]) => definition.role !== 'manga_director' || value !== 'INHERIT_PARENT')
                          .map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                      </select>
                    </div>
                    <div className="space-y-1.5">
                      <Label>允许的模型名称（逗号分隔，留空不限）</Label>
                      <Input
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
                  <div className="flex flex-wrap gap-2">
                    {providers.map((provider) => (
                      <label
                        key={provider}
                        className="inline-flex cursor-pointer items-center gap-2 rounded-lg border border-white/[0.08] bg-[#16161a] px-3 py-1.5 text-xs text-zinc-200"
                      >
                        <input
                          type="checkbox"
                          checked={definition.model.providers.includes(provider)}
                          onChange={(event) => update('model', {
                            ...definition.model,
                            providers: event.target.checked
                              ? [...definition.model.providers, provider]
                              : definition.model.providers.filter((v: string) => v !== provider),
                          })}
                        />
                        {provider}
                      </label>
                    ))}
                  </div>
                  <p className="text-[11px] text-zinc-500">
                    不勾选表示允许平台已接入的全部对话协议。Worker 使用父模型，并继续检查白名单。
                  </p>
                </section>

                <section className="space-y-3 border-t border-white/[0.07] pt-4">
                  <h3 className="text-xs font-semibold text-zinc-200">预算上限</h3>
                  <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                    {Object.entries(AGENT_BUDGET_LABEL).map(([field, label]) => (
                      <div key={field} className="space-y-1.5">
                        <Label>{label}</Label>
                        <Input
                          required
                          disabled={isPromptDesigner}
                          type="number"
                          min={field === 'maxRepairRounds' ? 0 : 1}
                          value={definition.budget[field]}
                          onChange={(event) => update('budget', { ...definition.budget, [field]: Number(event.target.value) })}
                        />
                      </div>
                    ))}
                  </div>
                </section>

                {canEdit && (
                  <div className="pt-2">
                    <Button type="submit">保存草稿</Button>
                  </div>
                )}
              </fieldset>
            </form>
          )}

          {!creating && version && (
            <div className="space-y-4">
              <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
                <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                  <ShieldCheck className="h-4 w-4 text-zinc-400" />
                  发布与回滚
                </h3>
                <div className="flex flex-wrap items-end gap-3">
                  <div className="min-w-[220px] flex-1 space-y-1.5">
                    <Label>操作说明</Label>
                    <Input
                      maxLength={1000}
                      value={comment}
                      disabled={busy}
                      onChange={(event) => setComment(event.target.value)}
                    />
                  </div>
                  {version.status === AGENT_VERSION_STATUS.DRAFT ? (
                    <Button
                      disabled={busy || compareAgentDefinitions(version.definition, definition).length > 0}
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

              <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                    <GitCompare className="h-4 w-4 text-zinc-400" />
                    版本比较
                  </h3>
                  <select
                    value={compareNumber}
                    onChange={(event) => setCompareNumber(event.target.value)}
                    className="h-8 rounded-lg border border-white/[0.11] bg-[#16161a] px-2.5 text-xs text-zinc-100"
                  >
                    <option value="">选择基准版本</option>
                    {detail?.versions.map((item: any) => (
                      <option key={item.version} value={item.version}>v{item.version}</option>
                    ))}
                  </select>
                </div>
                {comparison && !diffs.length && <p className="text-xs text-zinc-400">定义内容一致。</p>}
                {diffs.map((diff: any) => (
                  <article key={diff.key} className="space-y-1.5">
                    <h4 className="text-xs font-medium text-zinc-300">{diff.label}</h4>
                    <div className="grid grid-cols-1 gap-2 md:grid-cols-2">
                      <pre aria-label="原版本" className="overflow-x-auto rounded-lg border border-white/[0.07] bg-black/40 p-3 text-xs whitespace-pre-wrap text-zinc-400">
                        {diff.before}
                      </pre>
                      <pre aria-label="当前版本" className="overflow-x-auto rounded-lg border border-white/[0.12] bg-[#16161a] p-3 text-xs whitespace-pre-wrap text-zinc-100">
                        {diff.after}
                      </pre>
                    </div>
                  </article>
                ))}
              </section>

              {!isPromptDesigner && (
                <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
                  <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                    <Play className="h-4 w-4 text-zinc-400" />
                    只读测试
                  </h3>
                  <p className="text-xs text-zinc-400">
                    预览只编译，不调用模型。“启动模型测试”会调用你已配置的模型，推理轮数受版本和平台测试预算限制；不开放提案、委派或媒体生成。
                  </p>
                  <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                    <div className="space-y-1.5">
                      <Label>测试项目</Label>
                      <select
                        value={testProject}
                        disabled={busy}
                        onChange={(event) => { setTestProject(event.target.value); setPreview(null) }}
                        className={selectClass}
                      >
                        <option value="">不绑定项目</option>
                        {projects.map((project) => <option key={project.id} value={project.id}>{project.name}</option>)}
                      </select>
                    </div>
                    <div className="space-y-1.5">
                      <Label>你的文本模型配置</Label>
                      <select
                        value={testModel}
                        disabled={busy}
                        onChange={(event) => { setTestModel(event.target.value); setPreview(null) }}
                        className={selectClass}
                      >
                        <option value="">使用默认文本模型</option>
                        {models.filter((m) => m.enabled && m.modelType === 'TEXT').map((m) => (
                          <option key={m.id} value={m.id}>{m.name} · {m.defaultModel}</option>
                        ))}
                      </select>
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
                    <Button variant="secondary" disabled={busy || !testInstruction.trim() || !detail?.profile.enabled} onClick={() => runTest(false)}>
                      校验并预览
                    </Button>
                    <Button disabled={busy || testActive || !preview || !detail?.profile.enabled} onClick={() => runTest(true)}>
                      启动模型测试
                    </Button>
                  </div>
                  {preview && (
                    <div className="rounded-xl border border-white/[0.08] bg-[#16161a] p-3 text-xs leading-relaxed text-zinc-300">
                      Kernel 指纹：<code className="font-mono text-zinc-100">{preview.fingerprint}</code><br />
                      模型：{preview.model} · 轮数上限：{preview.maxTurns}<br />
                      只读工具：{preview.capabilities.join('、') || '无'}
                    </div>
                  )}
                  {testRun && (
                    <div className="space-y-2 rounded-xl border border-white/[0.08] bg-[#16161a] p-3">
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

              <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
                <h3 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                  <History className="h-4 w-4 text-zinc-400" />
                  操作审计
                </h3>
                <div className="overflow-x-auto rounded-xl border border-white/[0.07]">
                  <table className="w-full border-collapse text-left text-xs">
                    <thead className="bg-white/[0.03] text-zinc-400">
                      <tr>
                        <th className="px-3 py-2 font-medium">操作</th>
                        <th className="px-3 py-2 font-medium">版本</th>
                        <th className="px-3 py-2 font-medium">发布指针</th>
                        <th className="px-3 py-2 font-medium">操作者</th>
                        <th className="px-3 py-2 font-medium">时间与说明</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-white/[0.06] text-zinc-300">
                      {audits.map((audit) => (
                        <tr key={audit.id} className="hover:bg-white/[0.02]">
                          <td className="px-3 py-2 font-medium text-zinc-100">
                            {AGENT_ACTION_LABEL[audit.action] || audit.action}
                          </td>
                          <td className="px-3 py-2">{audit.version || '—'}</td>
                          <td className="px-3 py-2 font-mono">
                            {audit.previousActiveVersion || '—'} → {audit.activeVersion || '—'}
                          </td>
                          <td className="px-3 py-2">{audit.actor}</td>
                          <td className="px-3 py-2 text-zinc-400">
                            <div>{audit.at}</div>
                            {audit.comment && <div className="text-zinc-300">{audit.comment}</div>}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                {moreAudits && (
                  <Button
                    variant="secondary"
                    size="sm"
                    disabled={busy}
                    onClick={() => perform(async () => {
                      const page = await getAgentAudits(token, key, audits.at(-1)?.id)
                      setAudits((current) => [...current, ...page])
                      setMoreAudits(page.length === AGENT_AUDIT_PAGE_SIZE)
                    }, '已加载审计记录。')}
                  >
                    更早记录
                  </Button>
                )}
              </section>
            </div>
          )}
        </main>
      </div>
    </section>
  )
}
