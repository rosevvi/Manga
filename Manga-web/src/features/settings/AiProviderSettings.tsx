import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  AlertTriangle,
  Bot,
  CheckCircle2,
  Globe,
  KeyRound,
  LoaderCircle,
  Network,
  Pencil,
  PlugZap,
  Plus,
  Server,
  ShieldCheck,
  Sparkles,
  Star,
  Trash2,
} from 'lucide-react'
import {
  createAiProviderConfig,
  deleteAiProviderConfig,
  getAiProviderConfigs,
  getAiProviderOptions,
  setDefaultAiProviderConfig,
  testAiProviderConnection,
  updateAiProviderConfig,
} from '@/api/aiProviderApi'
import { AI_PROVIDER_OPTIONS } from '@/constants/aiProvider'
import { queryKeys } from '@/lib/queryClient'
import type {
  AiConnectionTestResult,
  AiProviderConfig,
  AiProviderConfigPayload,
  AiProviderOption,
} from '@/types/aiProvider'
import { useWorkspaceConfirm } from '@/components/WorkspaceConfirmDialog'
import { toast } from '@/stores/toastStore'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Switch } from '@/components/ui/switch'
import { cn } from '@/lib/utils'
import AiProviderEditorDialog from './AiProviderEditorDialog'
import AgentModelSettings from './AgentModelSettings'
import {
  MODEL_TYPE_LABEL,
  normalizeProviderOption,
  proxyLabel,
} from './aiProviderHelpers'

interface AiProviderSettingsProps {
  accessToken?: string | null
  isGuest?: boolean
}

const FALLBACK_OPTIONS = AI_PROVIDER_OPTIONS as unknown as AiProviderOption[]

/** 管理 AI 调用使用的多供应商连接配置（TS + Tailwind + shadcn/ui + TanStack Query + Axios）。 */
export default function AiProviderSettings({ accessToken, isGuest = false }: AiProviderSettingsProps) {
  const { t } = useTranslation()
  const confirm = useWorkspaceConfirm()
  const queryClient = useQueryClient()
  const [editorState, setEditorState] = useState<{ open: boolean; config: AiProviderConfig | null }>({
    open: false,
    config: null,
  })
  const [showAgents, setShowAgents] = useState(false)
  const [actionError, setActionError] = useState('')
  const [testingConfigId, setTestingConfigId] = useState<number | null>(null)
  const [connectionResults, setConnectionResults] = useState<Record<number, AiConnectionTestResult>>({})

  const enabled = Boolean(accessToken && !isGuest)
  const token = accessToken ?? ''

  const optionsQuery = useQuery({
    queryKey: queryKeys.aiProviders.options(token),
    queryFn: async () => {
      const items = await getAiProviderOptions(token)
      const normalized = items.map(normalizeProviderOption)
      return normalized.length > 0 ? normalized : FALLBACK_OPTIONS
    },
    enabled,
    placeholderData: FALLBACK_OPTIONS,
  })

  const configsQuery = useQuery({
    queryKey: queryKeys.aiProviders.configs(token),
    queryFn: () => getAiProviderConfigs(token),
    enabled,
  })

  const providerOptions = optionsQuery.data ?? FALLBACK_OPTIONS
  const configs = configsQuery.data ?? []

  const providerLookup = useMemo(
    () => new Map(providerOptions.map((provider) => [provider.value, provider])),
    [providerOptions],
  )

  const invalidateConfigs = () =>
    queryClient.invalidateQueries({ queryKey: queryKeys.aiProviders.all })

  const saveMutation = useMutation({
    mutationFn: ({ payload, editingId }: { payload: AiProviderConfigPayload; editingId: number | null }) =>
      editingId !== null
        ? updateAiProviderConfig(token, editingId, payload)
        : createAiProviderConfig(token, payload),
    onSuccess: async () => {
      setActionError('')
      setEditorState({ open: false, config: null })
      await invalidateConfigs()
    },
    onError: (err: Error) => {
      setActionError(err.message)
      toast.error(err.message, '保存配置失败')
    },
  })

  const deleteMutation = useMutation({
    mutationFn: (configId: number) => deleteAiProviderConfig(token, configId),
    onSuccess: async () => {
      setActionError('')
      await invalidateConfigs()
    },
    onError: (err: Error) => {
      setActionError(err.message)
      toast.error(err.message, '删除配置失败')
    },
  })

  const defaultMutation = useMutation({
    mutationFn: (configId: number) => setDefaultAiProviderConfig(token, configId),
    onSuccess: async () => {
      setActionError('')
      await invalidateConfigs()
    },
    onError: (err: Error) => {
      setActionError(err.message)
      toast.error(err.message, '设置默认配置失败')
    },
  })

  const toggleMutation = useMutation({
    mutationFn: (config: AiProviderConfig) =>
      updateAiProviderConfig(token, config.id, {
        name: config.name,
        providerType: config.providerType,
        baseUrl: config.baseUrl,
        defaultModel: config.defaultModel ?? '',
        modelType: config.modelType ?? 'TEXT',
        callTimeout: config.callTimeout ?? null,
        webSearchMode: config.webSearchMode ?? null,
        apiKey: '',
        proxyType: config.proxyType ?? 'NONE',
        proxyHost: config.proxyHost ?? '',
        proxyPort: config.proxyPort ?? null,
        proxyUsername: config.proxyUsername ?? '',
        proxyPassword: '',
        removeProxyPassword: false,
        enabled: !config.enabled,
        defaultConfig: false,
        remark: config.remark ?? '',
      }),
    onSuccess: async () => {
      setActionError('')
      await invalidateConfigs()
    },
    onError: (err: Error) => {
      setActionError(err.message)
      toast.error(err.message, '切换启用状态失败')
    },
  })

  const testMutation = useMutation({
    mutationFn: (configId: number) => testAiProviderConnection(token, configId),
    onMutate: (configId) => {
      setTestingConfigId(configId)
      setActionError('')
    },
    onSuccess: (result, configId) => {
      setConnectionResults((current) => ({ ...current, [configId]: result }))
    },
    onError: (err: Error) => {
      setActionError(err.message)
      toast.error(err.message, '连接测试失败')
    },
    onSettled: () => setTestingConfigId(null),
  })

  const openCreate = () => {
    setActionError('')
    setEditorState({ open: true, config: null })
  }

  const openEdit = (config: AiProviderConfig) => {
    setActionError('')
    setEditorState({ open: true, config })
  }

  const removeConfig = async (config: AiProviderConfig) => {
    const accepted = await confirm({
      title: t('confirm.deleteProviderTitle'),
      message: t('aiConfig.deleteConfirm', { name: config.name }),
      confirmLabel: t('common.delete'),
      danger: true,
    })
    if (!accepted) return
    deleteMutation.mutate(config.id)
  }

  const errorMessage = actionError || (isGuest ? t('aiConfig.guestDenied') : configsQuery.error?.message ?? '')

  return (
    <section
      aria-labelledby="ai-config-title"
      className="mx-auto w-full max-w-[1260px] space-y-5 px-1 pb-10 text-[13px] animate-studio-fade"
    >
      {/* 页头 */}
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div className="space-y-1">
          <span className="block text-[11px] font-medium tracking-[0.16em] text-zinc-500 uppercase">
            {t('aiConfig.eyebrow')}
          </span>
          <h1 id="ai-config-title" className="text-[19px] font-semibold leading-tight text-zinc-50">
            {t('aiConfig.title')}
          </h1>
          <p className="text-xs text-zinc-400">{t('aiConfig.description')}</p>
        </div>

        {!isGuest && (
          <Button onClick={openCreate}>
            <Plus className="h-4 w-4" />
            <span>{t('aiConfig.create')}</span>
          </Button>
        )}
      </header>

      {enabled && (
        <div role="group" aria-label={t('aiConfig.title')} className="inline-flex gap-1 rounded-xl border border-white/10 bg-[#101013] p-1">
          <Button size="sm" variant={showAgents ? 'ghost' : 'default'} aria-pressed={!showAgents}
            onClick={() => setShowAgents(false)}>
            <Server size={14} /> {t('aiConfig.services')}
          </Button>
          <Button size="sm" variant={showAgents ? 'default' : 'ghost'} aria-pressed={showAgents}
            onClick={() => setShowAgents(true)}>
            <Bot size={14} /> {t('aiConfig.agentModels')}
          </Button>
        </div>
      )}

      {/* 安全提示条 */}
      {!showAgents && <div className="flex items-start gap-3 rounded-xl border border-white/[0.09] bg-[#121215] px-4 py-3 text-zinc-300">
        <ShieldCheck className="mt-0.5 h-[18px] w-[18px] shrink-0 text-zinc-200" />
        <div className="space-y-1">
          <strong className="block text-[13px] font-medium text-zinc-100">
            {t('aiConfig.securityTitle')}
          </strong>
          <p className="text-xs leading-relaxed text-zinc-400">
            {t('aiConfig.securityHint')}
          </p>
        </div>
      </div>}

      {/* 支持服务商条带 */}
      {!showAgents && !isGuest && providerOptions.length > 0 && (
        <div
          aria-label={t('aiConfig.providerPresets')}
          className="flex flex-wrap gap-2"
        >
          {providerOptions.slice(0, 7).map((provider) => (
            <span
              key={provider.value}
              className="inline-flex h-7 items-center gap-1.5 rounded-lg border border-border/80 bg-white/[0.025] px-2.5 text-[11px] text-muted-foreground"
            >
              <Sparkles className="h-3 w-3 text-accent-foreground" />
              {provider.label}
            </span>
          ))}
        </div>
      )}

      {errorMessage && (
        <div
          role="alert"
          className="rounded-xl border border-danger/35 bg-danger/10 px-4 py-3 text-xs text-danger"
        >
          {errorMessage}
        </div>
      )}

      {configsQuery.isLoading ? (
        <div className="flex items-center justify-center gap-2 rounded-xl border border-border/80 bg-card/60 py-14 text-sm text-muted-foreground">
          <LoaderCircle className="h-4 w-4 animate-spin text-accent-foreground" />
          <span>{t('common.loading')}</span>
        </div>
      ) : enabled && showAgents ? (
        <AgentModelSettings token={token} configs={configs} onEdit={openEdit} />
      ) : configs.length === 0 ? (
        <div className="flex flex-col items-center justify-center gap-3 rounded-2xl border border-dashed border-border bg-card/50 px-6 py-14 text-center">
          <span className="inline-flex h-12 w-12 items-center justify-center rounded-2xl border border-primary/30 bg-primary/15 text-accent-foreground">
            <KeyRound className="h-6 w-6" />
          </span>
          <h2 className="text-base font-semibold text-foreground">{t('aiConfig.empty')}</h2>
          <p className="max-w-md text-xs leading-relaxed text-muted-foreground">
            {t(isGuest ? 'aiConfig.guestDenied' : 'aiConfig.emptyHint')}
          </p>
          {!isGuest && (
            <Button variant="secondary" onClick={openCreate} className="mt-1">
              <Plus className="h-4 w-4" />
              <span>{t('aiConfig.create')}</span>
            </Button>
          )}
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
          {configs.map((config) => {
            const provider = providerLookup.get(config.providerType) ?? normalizeProviderOption(config)
            const result = connectionResults[config.id]

            return (
              <article
                key={config.id}
                className={cn(
                  'flex flex-col gap-3.5 rounded-2xl border p-4 transition-all duration-150',
                  'bg-[#111113] hover:bg-[#141417]',
                  config.defaultConfig
                    ? 'border-white/[0.24] shadow-[inset_0_1px_0_rgba(255,255,255,0.08),0_12px_32px_rgba(0,0,0,0.45)]'
                    : 'border-white/[0.08] hover:border-white/[0.15]',
                )}
              >
                <header className="grid grid-cols-[40px_minmax(0,1fr)_auto] items-center gap-3">
                  <span className="inline-flex h-10 w-10 items-center justify-center rounded-xl border border-white/[0.1] bg-[#1a1a1e] text-zinc-100">
                    <Bot className="h-5 w-5" />
                  </span>
                  <div className="min-w-0">
                    <span className="block truncate text-[11px] text-muted-foreground">
                      {config.providerLabel || provider.label}
                    </span>
                    <h2 className="truncate text-[15px] font-semibold text-foreground">{config.name}</h2>
                  </div>
                  {config.defaultConfig && (
                    <Badge variant="default" className="shrink-0">
                      <Star className="h-3 w-3 fill-current" />
                      {t('aiConfig.default')}
                    </Badge>
                  )}
                </header>

                <div className="flex flex-wrap gap-1.5">
                  {config.modelType && <Badge variant="secondary">{MODEL_TYPE_LABEL[config.modelType]}</Badge>}
                  {config.modelType === 'TEXT' && config.webSearchMode && config.webSearchMode !== 'DISABLED' && (
                    <Badge variant="secondary" className="gap-1 border-white/[0.16] bg-white/[0.06] text-zinc-100">
                      <Globe className="h-3 w-3" />
                      {t('aiConfig.webSearch.badge')}
                    </Badge>
                  )}
                </div>

                <div className="grid grid-cols-1 gap-2 rounded-lg border border-white/[0.06] bg-black/25 p-3 sm:grid-cols-2">
                  <InfoRow icon={Server} label={t('aiConfig.baseUrl')} value={config.baseUrl} />
                  <InfoRow
                    icon={Bot}
                    label={t('aiConfig.field.model')}
                    value={config.defaultModel?.trim() || t('aiConfig.modelUnset')}
                  />
                  <InfoRow
                    icon={KeyRound}
                    label={t('aiConfig.apiKey')}
                    value={
                      config.hasApiKey
                        ? (config.apiKeyHint ?? '••••')
                        : t(config.apiKeyRequired ? 'aiConfig.keyRequired' : 'aiConfig.keyUnset')
                    }
                  />
                  <InfoRow
                    icon={Network}
                    label={t('aiConfig.proxy.title')}
                    value={proxyLabel(config.proxyType, t)}
                  />
                </div>

                {result && (
                  <div
                    data-full-message={result.message}
                    className={cn(
                      'flex items-center gap-2 rounded-lg border px-3 py-2 text-xs',
                      result.reachable
                        ? 'border-success/35 bg-success/10 text-success'
                        : 'border-danger/35 bg-danger/10 text-danger',
                    )}
                  >
                    {result.reachable
                      ? <CheckCircle2 className="h-3.5 w-3.5 shrink-0" />
                      : <AlertTriangle className="h-3.5 w-3.5 shrink-0" />}
                    <span className="min-w-0 flex-1 truncate" title={result.message}>
                      {result.message}
                    </span>
                    <small className="shrink-0 opacity-85">
                      {result.httpStatus ? `HTTP ${result.httpStatus}` : `${result.durationMillis ?? 0}ms`}
                    </small>
                  </div>
                )}

                {config.remark && (
                  <p className="rounded-lg border border-white/[0.05] bg-white/[0.02] px-3 py-2 text-xs text-muted-foreground">
                    {config.remark}
                  </p>
                )}

                <footer className="mt-auto flex flex-wrap items-center justify-between gap-2 border-t border-white/[0.06] pt-3">
                  <div className="inline-flex items-center gap-2">
                    <Switch
                      checked={config.enabled}
                      disabled={config.defaultConfig || toggleMutation.isPending}
                      onCheckedChange={() => toggleMutation.mutate(config)}
                      aria-label={t(config.enabled ? 'aiConfig.enabled' : 'aiConfig.disabled')}
                    />
                    <span className="text-xs text-muted-foreground">
                      {t(config.enabled ? 'aiConfig.enabled' : 'aiConfig.disabled')}
                    </span>
                  </div>

                  <div className="flex flex-wrap items-center gap-1.5">
                    <Button
                      variant="outline"
                      size="sm"
                      disabled={testingConfigId === config.id}
                      onClick={() => testMutation.mutate(config.id)}
                    >
                      {testingConfigId === config.id
                        ? <LoaderCircle className="h-3.5 w-3.5 animate-spin" />
                        : <PlugZap className="h-3.5 w-3.5" />}
                      <span>{t(testingConfigId === config.id ? 'aiConfig.testing' : 'aiConfig.testConnection')}</span>
                    </Button>

                    {!config.defaultConfig && (
                      <Button
                        variant="secondary"
                        size="sm"
                        disabled={defaultMutation.isPending}
                        onClick={() => defaultMutation.mutate(config.id)}
                      >
                        <Star className="h-3.5 w-3.5" />
                        <span>{t('aiConfig.setDefault')}</span>
                      </Button>
                    )}

                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label={t('common.edit')}
                      onClick={() => openEdit(config)}
                    >
                      <Pencil className="h-3.5 w-3.5" />
                    </Button>

                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label={t('common.delete')}
                      className="hover:bg-danger/12 hover:text-danger"
                      onClick={() => { void removeConfig(config) }}
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </Button>
                  </div>
                </footer>
              </article>
            )
          })}
        </div>
      )}

      <AiProviderEditorDialog
        open={editorState.open}
        accessToken={token}
        editingConfig={editorState.config}
        hasExistingConfigs={configs.length > 0}
        providerOptions={providerOptions}
        providerLookup={providerLookup}
        saving={saveMutation.isPending}
        serverError={actionError}
        onClose={() => {
          setActionError('')
          setEditorState({ open: false, config: null })
        }}
        onSubmit={(payload, editingId) => saveMutation.mutate({ payload, editingId })}
      />
    </section>
  )
}

function InfoRow({
  icon: Icon,
  label,
  value,
}: {
  icon: typeof Server
  label: string
  value: string
}) {
  return (
    <div className="flex min-w-0 items-start gap-2">
      <Icon className="mt-0.5 h-3.5 w-3.5 shrink-0 text-muted-foreground" />
      <div className="min-w-0 flex-1">
        <small className="block text-[10px] text-muted-foreground">{label}</small>
        <strong className="block truncate text-xs font-medium text-foreground" title={value}>
          {value}
        </strong>
      </div>
    </div>
  )
}
