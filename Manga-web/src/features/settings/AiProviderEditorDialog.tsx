import { useEffect, useMemo, useRef, useState, type FormEvent, type KeyboardEvent } from 'react'
import { useMutation } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  AlertTriangle,
  Check,
  CheckCircle2,
  ChevronDown,
  Eye,
  EyeOff,
  Globe,
  LoaderCircle,
  Network,
  PlugZap,
  RefreshCw,
} from 'lucide-react'
import {
  listAiProviderModels,
  revealAiProviderKey,
  testAiProviderDraftConnection,
} from '@/api/aiProviderApi'
import {
  AI_CONFIG_LIMITS,
  AI_PROXY_OPTIONS,
  MODEL_LIST_UNSUPPORTED_PROVIDERS,
  VECTRON_MODEL_EXAMPLE,
} from '@/constants/aiProvider'
import { toast } from '@/stores/toastStore'
import type {
  AiCallTimeout,
  AiCapability,
  AiConnectionTestResult,
  AiProviderConfig,
  AiProviderConfigPayload,
  AiProviderDraftTestPayload,
  AiProviderModelOption,
  AiProviderOption,
  AiProxyType,
  AiWebSearchMode,
} from '@/types/aiProvider'
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Label } from '@/components/ui/label'
import { Switch } from '@/components/ui/switch'
import { Badge } from '@/components/ui/badge'
import WorkspaceSelect from '@/components/WorkspaceSelect'
import { cn } from '@/lib/utils'
import {
  buildConfigPayload,
  EMPTY_AI_FORM,
  formFromConfig,
  isProxyInvalid,
  MODEL_CALL_TIMEOUTS,
  MODEL_TYPE_LABEL,
  MODEL_WEB_SEARCH_MODES,
  proxyDefaults,
  proxyPortValue,
  validateAiConfigForm,
  type AiProviderFormState,
} from './aiProviderHelpers'

interface AiProviderEditorDialogProps {
  open: boolean
  accessToken: string
  editingConfig: AiProviderConfig | null
  hasExistingConfigs: boolean
  providerOptions: AiProviderOption[]
  providerLookup: Map<string, AiProviderOption>
  saving: boolean
  serverError: string
  onClose: () => void
  onSubmit: (payload: AiProviderConfigPayload, editingId: number | null) => void
}

/** 新增/编辑 AI 供应商配置弹窗（左栏服务商列表 + 右栏紧凑双列表单，常规桌面单屏直显无需滚动）。 */
export default function AiProviderEditorDialog({
  open,
  accessToken,
  editingConfig,
  hasExistingConfigs,
  providerOptions,
  providerLookup,
  saving,
  serverError: _serverError,
  onClose,
  onSubmit,
}: AiProviderEditorDialogProps) {
  const { t } = useTranslation()
  const [form, setForm] = useState<AiProviderFormState>(EMPTY_AI_FORM)
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<'name' | 'baseUrl', string>>>({})
  const [connectionResult, setConnectionResult] = useState<AiConnectionTestResult | null>(null)
  const [showApiKey, setShowApiKey] = useState(false)
  const [revealedKey, setRevealedKey] = useState('')
  const [replacingKey, setReplacingKey] = useState(false)
  const [revealingKey, setRevealingKey] = useState(false)
  const [showProxyPassword, setShowProxyPassword] = useState(false)

  // 模型目录拉取与可输入下拉状态
  const [fetchedModels, setFetchedModels] = useState<AiProviderModelOption[] | null>(null)
  const [fetchingModels, setFetchingModels] = useState(false)
  const [modelDropdownOpen, setModelDropdownOpen] = useState(false)
  const [isTypingFilter, setIsTypingFilter] = useState(false)
  const [highlightedIndex, setHighlightedIndex] = useState(-1)

  const keyGeneration = useRef(0)
  const modelRequestSeq = useRef(0)
  const modelBoxRef = useRef<HTMLDivElement>(null)

  const proxyEnabled = form.proxyType !== 'NONE'
  const proxyInvalid = isProxyInvalid(form)
  const modelListSupported = !MODEL_LIST_UNSUPPORTED_PROVIDERS.has(form.providerType)
  const gatewayAddressChanged = editingConfig?.providerType === form.providerType
    && ['MINIMAX', 'VECTRON_MINIMAX'].includes(form.providerType)
    && form.baseUrl.trim().replace(/\/+$/, '') !== editingConfig.baseUrl
  const savedKey = Boolean(
    editingConfig?.hasApiKey && !replacingKey && !gatewayAddressChanged && form.providerType === editingConfig.providerType,
  )

  const buildDraftPayload = (targetForm: AiProviderFormState, configId?: number): AiProviderDraftTestPayload => ({
    configId,
    providerType: targetForm.providerType,
    modelType: targetForm.modelType,
    baseUrl: targetForm.baseUrl,
    defaultModel: targetForm.defaultModel,
    apiKey: targetForm.apiKey,
    proxyType: targetForm.proxyType,
    proxyHost: targetForm.proxyHost,
    proxyPort: proxyPortValue(targetForm.proxyPort),
    proxyUsername: targetForm.proxyUsername,
    proxyPassword: targetForm.proxyPassword,
    removeProxyPassword: targetForm.removeProxyPassword,
  })

  const resetFetchedModels = () => {
    modelRequestSeq.current += 1
    setFetchedModels(null)
    setFetchingModels(false)
    setModelDropdownOpen(false)
    setIsTypingFilter(false)
    setHighlightedIndex(-1)
  }

  const fetchModelList = async (
    targetForm: AiProviderFormState,
    configId: number | undefined,
    { silent = false, openMenu = true }: { silent?: boolean; openMenu?: boolean } = {},
  ) => {
    if (MODEL_LIST_UNSUPPORTED_PROVIDERS.has(targetForm.providerType)) {
      if (!silent) toast.info(t('aiConfig.modelListUnsupported'))
      return
    }
    if (!targetForm.baseUrl.trim() || isProxyInvalid(targetForm)) {
      return
    }

    const seq = ++modelRequestSeq.current
    setFetchingModels(true)
    try {
      const models = await listAiProviderModels(accessToken, buildDraftPayload(targetForm, configId))
      if (seq !== modelRequestSeq.current) return
      setFetchedModels(models)
      setIsTypingFilter(false)
      setHighlightedIndex(-1)
      if (openMenu) {
        if (models.length > 0) {
          setModelDropdownOpen(true)
        } else {
          setModelDropdownOpen(false)
          if (!silent) toast.info(t('aiConfig.modelListEmpty'))
        }
      }
    } catch (failure) {
      if (seq !== modelRequestSeq.current) return
      if (!silent) {
        const message = failure instanceof Error ? failure.message : String(failure)
        toast.error(message, '获取模型列表失败')
      }
    } finally {
      if (seq === modelRequestSeq.current) setFetchingModels(false)
    }
  }

  useEffect(() => {
    if (!open) return
    keyGeneration.current += 1
    setRevealedKey('')
    setShowApiKey(false)
    setReplacingKey(false)
    setRevealingKey(false)
    setShowProxyPassword(false)
    setFieldErrors({})
    setConnectionResult(null)
    resetFetchedModels()

    if (editingConfig) {
      const initialForm = formFromConfig(editingConfig)
      setForm(initialForm)
      // 编辑已有配置时静默预拉取模型列表，点击模型框即可直接选择
      if (initialForm.baseUrl.trim() && !MODEL_LIST_UNSUPPORTED_PROVIDERS.has(initialForm.providerType)) {
        void fetchModelList(initialForm, editingConfig.id, { silent: true, openMenu: false })
      }
    } else {
      const firstProvider = providerOptions[0]
      setForm({
        ...EMPTY_AI_FORM,
        providerType: firstProvider?.value ?? EMPTY_AI_FORM.providerType,
        baseUrl: firstProvider?.baseUrl ?? EMPTY_AI_FORM.baseUrl,
        defaultModel: '',
        modelType: firstProvider?.capabilities[0] ?? 'TEXT',
        defaultConfig: !hasExistingConfigs,
      })
    }
  }, [open, editingConfig, hasExistingConfigs, providerOptions])

  // 切换服务商或卸载时使迟到的明文响应失效
  useEffect(() => {
    keyGeneration.current += 1
    setRevealedKey('')
    setShowApiKey(false)
    setReplacingKey(false)
    setRevealingKey(false)
    return () => { keyGeneration.current += 1 }
  }, [editingConfig, form.providerType])

  // 关闭弹窗或卸载时丢弃在途模型列表响应
  useEffect(() => {
    if (!open) resetFetchedModels()
    return () => { modelRequestSeq.current += 1 }
  }, [open])

  // 点击下拉框外部时收起模型选项
  useEffect(() => {
    if (!modelDropdownOpen) return undefined
    const handlePointerDown = (event: MouseEvent) => {
      if (modelBoxRef.current && !modelBoxRef.current.contains(event.target as Node)) {
        setModelDropdownOpen(false)
        setIsTypingFilter(false)
      }
    }
    document.addEventListener('mousedown', handlePointerDown)
    return () => document.removeEventListener('mousedown', handlePointerDown)
  }, [modelDropdownOpen])

  const filteredModels = useMemo(() => {
    if (!fetchedModels) return []
    const keyword = isTypingFilter ? form.defaultModel.trim().toLowerCase() : ''
    if (!keyword) return fetchedModels
    return fetchedModels.filter(
      (item) => item.id.toLowerCase().includes(keyword) || item.name.toLowerCase().includes(keyword),
    )
  }, [fetchedModels, form.defaultModel, isTypingFilter])

  const draftTestMutation = useMutation({
    mutationFn: () => testAiProviderDraftConnection(accessToken, buildDraftPayload(form, editingConfig?.id)),
    onMutate: () => {
      setConnectionResult(null)
    },
    onSuccess: (result) => {
      setConnectionResult(result)
      if (!result.reachable) {
        toast.error(result.message, '连接检测未通过')
      }
    },
    onError: (err: Error) => {
      toast.error(err.message, '连接测试失败')
    },
  })

  const updateForm = <K extends keyof AiProviderFormState>(field: K, value: AiProviderFormState[K]) => {
    if (field === 'baseUrl' && value !== form.baseUrl) {
      resetFetchedModels()
      setConnectionResult(null)
      keyGeneration.current += 1
      setRevealedKey('')
      setRevealingKey(false)
      setShowApiKey(false)
    }
    setForm((current) => ({ ...current, [field]: value }))
    if (field === 'name' || field === 'baseUrl') {
      const errorField: 'name' | 'baseUrl' = field
      setFieldErrors((current) => {
        if (!current[errorField]) return current
        const next = { ...current }
        delete next[errorField]
        return next
      })
    }
  }

  const selectProvider = (providerType: string, usePresetName = false) => {
    const provider = providerLookup.get(providerType)
    if (!provider) return
    keyGeneration.current += 1
    setRevealedKey('')
    setShowApiKey(false)
    setRevealingKey(false)
    if (providerType !== form.providerType) {
      resetFetchedModels()
      setConnectionResult(null)
    }
    setForm((current) => {
      const changed = providerType !== current.providerType
      const previousProvider = providerLookup.get(current.providerType)
      const vectron = providerType === 'VECTRON_MINIMAX'
      const applyUrl = !current.baseUrl || current.baseUrl === previousProvider?.baseUrl || (changed && vectron)
      const modelType: AiCapability = provider.capabilities.includes(current.modelType)
        ? current.modelType
        : provider.capabilities[0] ?? 'TEXT'
      return {
        ...current,
        providerType,
        modelType,
        apiKey: changed ? '' : current.apiKey,
        name: usePresetName && !current.name ? provider.label : current.name,
        baseUrl: applyUrl ? provider.baseUrl ?? '' : current.baseUrl,
        defaultModel: changed ? (vectron ? VECTRON_MODEL_EXAMPLE : '') : current.defaultModel,
      }
    })
  }

  const selectModelType = (modelType: AiCapability) => {
    if (modelType === form.modelType) return
    setConnectionResult(null)
    if (['MINIMAX', 'APIMART'].includes(form.providerType)) resetFetchedModels()
    setForm((current) => ({
      ...current,
      modelType,
      defaultModel: ['AGNES', 'MINIMAX', 'APIMART'].includes(current.providerType) ? '' : current.defaultModel,
      defaultConfig: false,
    }))
  }

  const selectModelOption = (model: AiProviderModelOption) => {
    setForm((current) => ({ ...current, defaultModel: model.id }))
    setModelDropdownOpen(false)
    setIsTypingFilter(false)
    setHighlightedIndex(-1)
  }

  const handleModelKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (!modelDropdownOpen || filteredModels.length === 0) {
      if (event.key === 'ArrowDown' && fetchedModels && fetchedModels.length > 0) {
        event.preventDefault()
        setModelDropdownOpen(true)
        setHighlightedIndex(0)
      }
      return
    }
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      setHighlightedIndex((prev) => (prev + 1) % filteredModels.length)
    } else if (event.key === 'ArrowUp') {
      event.preventDefault()
      setHighlightedIndex((prev) => (prev <= 0 ? filteredModels.length - 1 : prev - 1))
    } else if (event.key === 'Enter' && highlightedIndex >= 0 && highlightedIndex < filteredModels.length) {
      event.preventDefault()
      selectModelOption(filteredModels[highlightedIndex])
    } else if (event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
      setModelDropdownOpen(false)
      setIsTypingFilter(false)
    }
  }

  const toggleApiKey = async () => {
    if (showApiKey) {
      setShowApiKey(false)
      setRevealedKey('')
      return
    }
    if (!savedKey || !editingConfig) {
      setShowApiKey(true)
      return
    }
    const generation = keyGeneration.current
    setRevealingKey(true)
    try {
      const result = await revealAiProviderKey(accessToken, editingConfig.id)
      if (generation !== keyGeneration.current) return
      setRevealedKey(result.apiKey)
      setShowApiKey(true)
    } catch (failure) {
      if (generation === keyGeneration.current) {
        toast.error(failure instanceof Error ? failure.message : String(failure), '读取密钥失败')
      }
    } finally {
      if (generation === keyGeneration.current) setRevealingKey(false)
    }
  }

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault()
    const nextFieldErrors = validateAiConfigForm(form, t)
    if (Object.keys(nextFieldErrors).length > 0) {
      setFieldErrors(nextFieldErrors)
      toast.warning(t('common.fieldRequired'))
      return
    }
    onSubmit(buildConfigPayload(form), editingConfig?.id ?? null)
  }

  const vectron = form.providerType === 'VECTRON_MINIMAX'
  const miniMax = form.providerType === 'MINIMAX'
  const miniMaxExample = { TEXT: 'MiniMax-M3', IMAGE: 'MiniMax-H3-Image', VIDEO: 'MiniMax-H3' }[form.modelType]
  const currentProvider = providerLookup.get(form.providerType)
  const currentCapabilities = currentProvider?.capabilities ?? ['TEXT']
  const canFetchModels = Boolean(modelListSupported && form.baseUrl.trim() && !proxyInvalid && !fetchingModels && !saving)

  return (
    <Dialog
      open={open}
      onOpenChange={(nextOpen) => {
        if (!nextOpen) onClose()
      }}
    >
      <DialogContent
        closeLabel={t('common.close')}
        className="flex max-h-[92dvh] max-w-[980px] flex-col gap-0 overflow-hidden p-0"
      >
        <form onSubmit={handleSubmit} noValidate className="flex min-h-0 flex-1 flex-col">
          {/* 顶部紧凑固定栏 */}
          <DialogHeader className="shrink-0 border-b border-white/[0.08] px-5 py-3 pr-12">
            <div className="flex flex-wrap items-center gap-2.5">
              <span className="text-[10px] font-medium tracking-[0.16em] text-zinc-500 uppercase">
                {t('aiConfig.editorEyebrow')}
              </span>
              <span className="h-3 w-px bg-white/[0.12]" aria-hidden="true" />
              <DialogTitle className="truncate text-base">
                {t(editingConfig ? 'aiConfig.editTitle' : 'aiConfig.createTitle')}
              </DialogTitle>
              {currentProvider && (
                <Badge variant="secondary" className="text-[10px]">
                  {currentProvider.label}
                </Badge>
              )}
            </div>
          </DialogHeader>

          {/* 主体双栏：左侧服务商列表 + 右侧紧凑表单 */}
          <div className="grid min-h-0 flex-1 grid-cols-1 overflow-hidden lg:grid-cols-[214px_minmax(0,1fr)]">
            {/* 桌面左侧服务商目录 */}
            <aside
              aria-label={t('aiConfig.field.provider')}
              className="hidden min-h-0 flex-col border-r border-white/[0.08] bg-[#0e0e11] lg:flex"
            >
              <div className="shrink-0 border-b border-white/[0.06] px-3 py-2 text-[11px] font-medium text-zinc-400">
                {t('aiConfig.field.provider')}
              </div>
              <div className="relative min-h-0 flex-1">
                <div className="space-y-1 overflow-y-auto overscroll-contain p-2 lg:absolute lg:inset-0">
                {providerOptions.map((provider) => {
                  const active = form.providerType === provider.value
                  return (
                    <button
                      key={provider.value}
                      type="button"
                      aria-pressed={active}
                      onClick={() => selectProvider(provider.value, true)}
                      className={cn(
                        'flex w-full cursor-pointer flex-col items-start rounded-lg border px-2.5 py-1.5 text-left transition-all duration-150',
                        active
                          ? 'border-white/30 bg-white/[0.1] text-white'
                          : 'border-transparent bg-transparent text-zinc-300 hover:bg-white/[0.04] hover:text-zinc-100',
                      )}
                    >
                      <span className="flex w-full items-center justify-between gap-1.5">
                        <strong className="truncate text-xs font-medium">{provider.label}</strong>
                        {active && <Check size={12} className="shrink-0 text-white" />}
                      </span>
                      <small className="line-clamp-1 text-[10px] leading-tight text-zinc-500">
                        {provider.description}
                      </small>
                    </button>
                  )
                })}
                </div>
              </div>
            </aside>

            {/* 右侧紧凑表单区 */}
            <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain px-5 py-3.5">
              <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                {/* 窄屏显示服务商下拉（桌面端已在左侧目录常驻展示） */}
                <div className="space-y-1 sm:col-span-2 lg:hidden">
                  <Label className="text-xs">{t('aiConfig.field.provider')}</Label>
                  <WorkspaceSelect
                    label={t('aiConfig.field.provider')}
                    value={form.providerType}
                    options={providerOptions.map((provider) => ({
                      value: provider.value,
                      label: provider.label,
                      description: provider.description,
                    }))}
                    onChange={(val) => selectProvider(String(val))}
                  />
                </div>

                <div className="space-y-1">
                  <Label htmlFor="ai-config-name" className="text-xs">{t('aiConfig.field.name')}</Label>
                  <Input
                    id="ai-config-name"
                    maxLength={AI_CONFIG_LIMITS.name}
                    value={form.name}
                    onChange={(event) => updateForm('name', event.target.value)}
                    className="h-8.5 text-[13px]"
                  />
                  {fieldErrors.name && <p className="text-[11px] text-danger">{fieldErrors.name}</p>}
                </div>

                <div className="space-y-1">
                  <Label className="text-xs">{t('aiConfig.modelType')}</Label>
                  <WorkspaceSelect
                    label={t('aiConfig.modelType')}
                    value={form.modelType}
                    options={currentCapabilities.map((type) => ({
                      value: type,
                      label: MODEL_TYPE_LABEL[type],
                    }))}
                    onChange={(val) => selectModelType(val as AiCapability)}
                  />
                </div>

                <div className="space-y-1 sm:col-span-2">
                  <Label htmlFor="ai-config-base-url" className="text-xs">{t('aiConfig.field.baseUrl')}</Label>
                  <Input
                    id="ai-config-base-url"
                    type="url"
                    maxLength={AI_CONFIG_LIMITS.baseUrl}
                    value={form.baseUrl}
                    onChange={(event) => updateForm('baseUrl', event.target.value)}
                    placeholder="https://api.example.com"
                    className="h-8.5 text-[13px]"
                  />
                  {vectron && (
                    <p className="text-[11px] text-zinc-400">
                      支持 Vectron 或自建网关，填写根地址或 /v2 地址。测试连接只查询任务列表。
                      {gatewayAddressChanged && '更换地址后请重新填写该网关的 API Key。'}
                    </p>
                  )}
                  {miniMax && (
                    <p className="text-[11px] text-zinc-400">
                      支持 MiniMax 官方地址或自建 HTTP / HTTPS 网关，例如 https://ai.example.com:8443/minimax/v1。请为文本、图片、视频分别保存配置。
                      {gatewayAddressChanged && '更换地址后请重新填写该网关的 API Key。'}
                      {form.modelType !== 'TEXT' && '媒体模型列表仅供参考，可手动输入其他模型名。连接测试仅检查服务访问，不会生成内容。'}
                    </p>
                  )}
                  {fieldErrors.baseUrl && <p className="text-[11px] text-danger">{fieldErrors.baseUrl}</p>}
                </div>

                <div className="space-y-1">
                  <div className="flex h-5 items-center justify-between gap-2">
                    <Label htmlFor="ai-config-api-key" className="text-xs">{t('aiConfig.field.apiKey')}</Label>
                    {savedKey && (
                      <button
                        type="button"
                        onClick={() => {
                          keyGeneration.current += 1
                          setRevealedKey('')
                          setShowApiKey(false)
                          setReplacingKey(true)
                        }}
                        className="cursor-pointer text-[11px] font-medium text-zinc-300 hover:text-white hover:underline"
                      >
                        更换密钥
                      </button>
                    )}
                  </div>
                  <div className="relative flex items-center">
                    <Input
                      id="ai-config-api-key"
                      type={savedKey || showApiKey ? 'text' : 'password'}
                      autoComplete="new-password"
                      maxLength={AI_CONFIG_LIMITS.apiKey}
                      value={savedKey ? (showApiKey ? revealedKey : (editingConfig?.apiKeyHint ?? '')) : form.apiKey}
                      readOnly={savedKey}
                      onChange={(event) => updateForm('apiKey', event.target.value)}
                      placeholder={gatewayAddressChanged ? '请输入新地址的 API Key' : (editingConfig?.apiKeyHint ?? 'sk-...')}
                      className="h-8.5 pr-9 text-[13px]"
                    />
                    <button
                      type="button"
                      aria-label={t(showApiKey ? 'aiConfig.hideApiKey' : 'aiConfig.showApiKey')}
                      title={t(showApiKey ? 'aiConfig.hideApiKey' : 'aiConfig.showApiKey')}
                      disabled={revealingKey}
                      onClick={toggleApiKey}
                      className="absolute right-1.5 inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-md text-muted-foreground transition-colors hover:bg-white/[0.06] hover:text-foreground disabled:opacity-50"
                    >
                      {revealingKey
                        ? <LoaderCircle className="h-3.5 w-3.5 animate-spin" />
                        : showApiKey ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
                    </button>
                  </div>
                </div>

                {/* 模型选择 + 自由手动输入组合框 */}
                <div ref={modelBoxRef} className="space-y-1">
                  <div className="flex h-5 items-center justify-between gap-1.5">
                    <div className="flex min-w-0 items-center gap-1.5">
                      <Label htmlFor="ai-config-model" className="text-xs">{t('aiConfig.field.model')}</Label>
                      {fetchedModels && fetchedModels.length > 0 && (
                        <span className="rounded bg-white/[0.06] px-1.5 py-0.5 text-[10px] leading-none tabular-nums text-zinc-400">
                          {t('aiConfig.modelCount', { count: fetchedModels.length })}
                        </span>
                      )}
                    </div>
                    {modelListSupported && (
                      <button
                        type="button"
                        disabled={!canFetchModels}
                        onClick={() => { void fetchModelList(form, editingConfig?.id, { silent: false, openMenu: true }) }}
                        className="inline-flex h-5 shrink-0 cursor-pointer items-center gap-1 rounded border border-white/[0.1] bg-white/[0.04] px-1.5 text-[10px] font-medium text-zinc-200 transition-colors hover:border-white/[0.22] hover:bg-white/[0.09] hover:text-white disabled:cursor-not-allowed disabled:opacity-45"
                      >
                        {fetchingModels
                          ? <LoaderCircle className="h-2.5 w-2.5 animate-spin" />
                          : <RefreshCw className="h-2.5 w-2.5" />}
                        <span>{t(fetchingModels ? 'aiConfig.fetchingModels' : 'aiConfig.fetchModels')}</span>
                      </button>
                    )}
                  </div>

                  <div className="relative">
                    <Input
                      id="ai-config-model"
                      role="combobox"
                      aria-expanded={modelDropdownOpen}
                      aria-controls="ai-model-options-listbox"
                      aria-autocomplete="list"
                      autoComplete="off"
                      maxLength={AI_CONFIG_LIMITS.model}
                      value={form.defaultModel}
                      onFocus={() => {
                        if (fetchedModels && fetchedModels.length > 0) {
                          setIsTypingFilter(false)
                          setModelDropdownOpen(true)
                        }
                      }}
                      onChange={(event) => {
                        updateForm('defaultModel', event.target.value)
                        if (fetchedModels && fetchedModels.length > 0) {
                          setIsTypingFilter(true)
                          setModelDropdownOpen(true)
                          setHighlightedIndex(-1)
                        }
                      }}
                      onKeyDown={handleModelKeyDown}
                      placeholder={vectron ? VECTRON_MODEL_EXAMPLE : miniMax ? miniMaxExample : t('aiConfig.modelPlaceholder')}
                      className={cn('h-8.5 text-[13px]', fetchedModels && fetchedModels.length > 0 && 'pr-8')}
                    />

                    {fetchedModels && fetchedModels.length > 0 && (
                      <button
                        type="button"
                        aria-label={t('aiConfig.field.model')}
                        onClick={() => {
                          setIsTypingFilter(false)
                          setModelDropdownOpen((openState) => !openState)
                        }}
                        className="absolute right-1.5 top-1/2 inline-flex h-6 w-6 -translate-y-1/2 cursor-pointer items-center justify-center rounded-md text-zinc-400 transition-colors hover:bg-white/[0.06] hover:text-zinc-100"
                      >
                        <ChevronDown
                          size={13}
                          className={cn('transition-transform duration-150', modelDropdownOpen && 'rotate-180')}
                        />
                      </button>
                    )}

                    {modelDropdownOpen && fetchedModels && (
                      <div
                        id="ai-model-options-listbox"
                        role="listbox"
                        aria-label={t('aiConfig.field.model')}
                        className="absolute left-0 right-0 top-[calc(100%+5px)] z-50 max-h-52 overflow-y-auto rounded-xl border border-white/[0.12] bg-[#141418] p-1 shadow-[0_18px_48px_rgba(0,0,0,0.85)] animate-studio-popover"
                      >
                        {filteredModels.length > 0 ? (
                          filteredModels.map((model, index) => {
                            const selected = form.defaultModel === model.id
                            const highlighted = index === highlightedIndex
                            const showSecondaryName = model.name && model.name !== model.id
                            return (
                              <button
                                key={model.id}
                                type="button"
                                role="option"
                                aria-selected={selected}
                                onMouseDown={(event) => {
                                  event.preventDefault()
                                  selectModelOption(model)
                                }}
                                onMouseEnter={() => setHighlightedIndex(index)}
                                className={cn(
                                  'flex w-full cursor-pointer items-center justify-between gap-2 rounded-lg px-2.5 py-1.5 text-left text-xs transition-colors',
                                  selected
                                    ? 'bg-white/[0.12] text-white'
                                    : highlighted
                                      ? 'bg-white/[0.07] text-zinc-100'
                                      : 'text-zinc-300 hover:bg-white/[0.06] hover:text-zinc-100',
                                )}
                              >
                                <span className="min-w-0 flex-1">
                                  <span className="block truncate font-mono text-[11px] font-medium">
                                    {model.id}
                                  </span>
                                  {showSecondaryName && (
                                    <span className="block truncate text-[10px] text-zinc-500">
                                      {model.name}
                                    </span>
                                  )}
                                </span>
                                {selected && <Check size={12} className="shrink-0 text-white" />}
                              </button>
                            )
                          })
                        ) : (
                          <p className="px-2.5 py-2.5 text-center text-[11px] text-zinc-400">
                            {t('aiConfig.modelSearchEmpty')}
                          </p>
                        )}
                      </div>
                    )}
                  </div>

                  {vectron && (
                    <p className="text-[10px] leading-tight text-muted-foreground">
                      Vectron 推荐填写 {VECTRON_MODEL_EXAMPLE}，可改为网关实际使用的模型名。
                    </p>
                  )}
                </div>

                <div
                  className={cn(
                    'grid grid-cols-1 gap-3 sm:col-span-2',
                    form.modelType === 'TEXT' && !miniMax ? 'sm:grid-cols-3' : 'sm:grid-cols-2',
                  )}
                >
                  <div className="space-y-1">
                    <Label className="text-xs">{t('aiConfig.callTimeout')}</Label>
                    <WorkspaceSelect
                      label={t('aiConfig.callTimeout')}
                      value={form.callTimeout}
                      options={MODEL_CALL_TIMEOUTS.map(([value, key]) => ({
                        value,
                        label: ['2h', 'unlimited'].includes(key)
                          ? t(`aiConfig.callTimeout.${key}`)
                          : t('aiConfig.callTimeout.minutes', { count: key }),
                      }))}
                      onChange={(value) => updateForm('callTimeout', value as AiCallTimeout)}
                    />
                    {form.callTimeout === 'UNLIMITED' && (
                      <p className="text-[10px] leading-tight text-muted-foreground">{t('aiConfig.callTimeout.hint')}</p>
                    )}
                  </div>

                  {form.modelType === 'TEXT' && !miniMax && (
                    <div className="space-y-1">
                      <Label className="inline-flex items-center gap-1.5 text-xs">
                        <Globe className="h-3 w-3 text-muted-foreground" />
                        {t('aiConfig.webSearch')}
                      </Label>
                      <WorkspaceSelect
                        label={t('aiConfig.webSearch')}
                        value={form.webSearchMode}
                        options={MODEL_WEB_SEARCH_MODES.map(([value, labelKey]) => ({
                          value,
                          label: t(labelKey),
                        }))}
                        onChange={(value) => updateForm('webSearchMode', value as AiWebSearchMode)}
                      />
                    </div>
                  )}

                  <div className="space-y-1">
                    <Label className="inline-flex items-center gap-1.5 text-xs">
                      <Network className="h-3 w-3 text-muted-foreground" />
                      {t('aiConfig.proxy.title')}
                    </Label>
                    <WorkspaceSelect
                      label={t('aiConfig.proxy.title')}
                      value={form.proxyType}
                      options={AI_PROXY_OPTIONS.map((option) => ({
                        value: option.value,
                        label: t(option.labelKey),
                      }))}
                      onChange={(proxyType) =>
                        setForm((current) => ({ ...current, ...proxyDefaults(proxyType as AiProxyType) }))
                      }
                    />
                  </div>
                </div>

                {proxyEnabled && (
                  <div className="space-y-2 rounded-xl border border-white/[0.08] bg-[#151519] p-2.5 sm:col-span-2">
                    <div className="grid grid-cols-1 gap-2 sm:grid-cols-[1.25fr_82px_1fr_1fr]">
                      <div className="space-y-1">
                        <Label htmlFor="ai-proxy-host" className="text-[11px]">{t('aiConfig.proxy.host')}</Label>
                        <Input
                          id="ai-proxy-host"
                          maxLength={AI_CONFIG_LIMITS.proxyHost}
                          value={form.proxyHost}
                          onChange={(event) => updateForm('proxyHost', event.target.value)}
                          placeholder="127.0.0.1"
                          className="h-8 text-xs"
                        />
                      </div>
                      <div className="space-y-1">
                        <Label htmlFor="ai-proxy-port" className="text-[11px]">{t('aiConfig.proxy.port')}</Label>
                        <Input
                          id="ai-proxy-port"
                          type="number"
                          min={1}
                          max={65535}
                          value={form.proxyPort}
                          onChange={(event) => updateForm('proxyPort', event.target.value)}
                          placeholder="7890"
                          className="h-8 text-xs"
                        />
                      </div>
                      <div className="space-y-1">
                        <Label htmlFor="ai-proxy-user" className="text-[11px]">{t('aiConfig.proxy.username')}</Label>
                        <Input
                          id="ai-proxy-user"
                          maxLength={AI_CONFIG_LIMITS.proxyUsername}
                          value={form.proxyUsername}
                          onChange={(event) => updateForm('proxyUsername', event.target.value)}
                          placeholder={t('aiConfig.proxy.optional')}
                          className="h-8 text-xs"
                        />
                      </div>
                      <div className="space-y-1">
                        <Label htmlFor="ai-proxy-pass" className="text-[11px]">{t('aiConfig.proxy.password')}</Label>
                        <div className="relative flex items-center">
                          <Input
                            id="ai-proxy-pass"
                            type={showProxyPassword ? 'text' : 'password'}
                            autoComplete="new-password"
                            maxLength={AI_CONFIG_LIMITS.proxyPassword}
                            value={form.proxyPassword}
                            disabled={form.removeProxyPassword}
                            onChange={(event) => updateForm('proxyPassword', event.target.value)}
                            placeholder={
                              editingConfig?.hasProxyPassword
                                ? t('aiConfig.proxy.keepExistingPassword')
                                : t('aiConfig.proxy.optional')
                            }
                            className="h-8 pr-8 text-xs"
                          />
                          <button
                            type="button"
                            aria-label={t(showProxyPassword ? 'aiConfig.proxy.hidePassword' : 'aiConfig.proxy.showPassword')}
                            title={t(showProxyPassword ? 'aiConfig.proxy.hidePassword' : 'aiConfig.proxy.showPassword')}
                            disabled={form.removeProxyPassword}
                            onClick={() => setShowProxyPassword((visible) => !visible)}
                            className="absolute right-1.5 inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-md text-muted-foreground hover:bg-white/[0.06] hover:text-foreground disabled:opacity-50"
                          >
                            {showProxyPassword ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
                          </button>
                        </div>
                      </div>
                    </div>
                    {editingConfig?.hasProxyPassword && (
                      <label className="inline-flex cursor-pointer items-center gap-2 text-[11px] text-muted-foreground">
                        <input
                          type="checkbox"
                          checked={form.removeProxyPassword}
                          onChange={(event) =>
                            setForm((current) => ({
                              ...current,
                              removeProxyPassword: event.target.checked,
                              proxyPassword: '',
                            }))
                          }
                        />
                        <span>{t('aiConfig.proxy.removePassword')}</span>
                      </label>
                    )}
                    {proxyInvalid && (
                      <p className="text-[11px] text-danger">{t('aiConfig.proxy.invalid')}</p>
                    )}
                  </div>
                )}

                {form.modelType === 'VIDEO' && (
                  <div className="space-y-2 rounded-xl border border-sky-500/25 bg-sky-500/[0.05] p-2.5 sm:col-span-2">
                    <div className="flex items-center justify-between gap-2">
                      <div>
                        <strong className="block text-xs font-medium text-sky-100">自定义视频模型能力声明（可选覆盖）</strong>
                        <small className="block text-[10px] text-zinc-400">
                          适用于新上线模型或私有网关，开启后精确控制首尾帧、多图参考、原生音频与动作参考支持，不再依赖模型名猜测。
                        </small>
                      </div>
                      <Switch
                        checked={form.enableCapabilityOverride}
                        onCheckedChange={(checked) => updateForm('enableCapabilityOverride', checked)}
                        aria-label="启用自定义视频能力声明"
                      />
                    </div>
                    {form.enableCapabilityOverride && (
                      <div className="space-y-2 border-t border-white/[0.08] pt-2">
                        <div className="grid grid-cols-2 gap-1.5 text-[11px] text-zinc-200 sm:grid-cols-4">
                          <label className="inline-flex items-center gap-1.5">
                            <input type="checkbox" checked={form.capSupportsLastFrame} onChange={(e) => updateForm('capSupportsLastFrame', e.target.checked)} />
                            <span>支持尾帧 (FLF2V)</span>
                          </label>
                          <label className="inline-flex items-center gap-1.5">
                            <input type="checkbox" checked={form.capSupportsAudio} onChange={(e) => updateForm('capSupportsAudio', e.target.checked)} />
                            <span>支持音频生成</span>
                          </label>
                          <label className="inline-flex items-center gap-1.5">
                            <input type="checkbox" checked={form.capSupportsSeed} onChange={(e) => updateForm('capSupportsSeed', e.target.checked)} />
                            <span>支持固定 Seed</span>
                          </label>
                          <label className="inline-flex items-center gap-1.5">
                            <input type="checkbox" checked={form.capSupportsMotionRef} onChange={(e) => updateForm('capSupportsMotionRef', e.target.checked)} />
                            <span>支持动作参考 (P5)</span>
                          </label>
                        </div>
                        <div className="grid grid-cols-2 gap-2 sm:grid-cols-5">
                          <div className="space-y-0.5 sm:col-span-2">
                            <Label className="text-[10px] text-zinc-400">支持分辨率 (逗号分隔)</Label>
                            <Input value={form.capResolutions} onChange={(e) => updateForm('capResolutions', e.target.value)} placeholder="720P,1080P" className="h-7 text-xs" />
                          </div>
                          <div className="space-y-0.5">
                            <Label className="text-[10px] text-zinc-400">最短秒数</Label>
                            <Input type="number" min={1} max={30} value={form.capMinSeconds} onChange={(e) => updateForm('capMinSeconds', e.target.value)} placeholder="4" className="h-7 text-xs" />
                          </div>
                          <div className="space-y-0.5">
                            <Label className="text-[10px] text-zinc-400">最长秒数</Label>
                            <Input type="number" min={1} max={60} value={form.capMaxSeconds} onChange={(e) => updateForm('capMaxSeconds', e.target.value)} placeholder="12" className="h-7 text-xs" />
                          </div>
                          <div className="space-y-0.5">
                            <Label className="text-[10px] text-zinc-400">最大参考图数</Label>
                            <Input type="number" min={0} max={12} value={form.capMaxRefImages} onChange={(e) => updateForm('capMaxRefImages', e.target.value)} placeholder="4" className="h-7 text-xs" />
                          </div>
                        </div>
                      </div>
                    )}
                  </div>
                )}

                <div className="space-y-1 sm:col-span-2">
                  <Label htmlFor="ai-config-remark" className="text-xs">{t('aiConfig.field.remark')}</Label>
                  <Textarea
                    id="ai-config-remark"
                    maxLength={AI_CONFIG_LIMITS.remark}
                    rows={2}
                    value={form.remark}
                    onChange={(event) => updateForm('remark', event.target.value)}
                    className="min-h-[54px] text-xs leading-relaxed"
                  />
                </div>

                <div className="flex items-center justify-between gap-2.5 rounded-xl border border-border/80 bg-muted/60 px-3 py-2">
                  <div className="min-w-0">
                    <strong className="block text-xs font-medium text-foreground">{t('aiConfig.enabled')}</strong>
                    <small className="block truncate text-[10px] text-muted-foreground">{t('aiConfig.enabledHint')}</small>
                  </div>
                  <Switch
                    checked={form.enabled}
                    onCheckedChange={(checked) => updateForm('enabled', checked)}
                    aria-label={t('aiConfig.enabled')}
                  />
                </div>

                <div className="flex items-center justify-between gap-2.5 rounded-xl border border-border/80 bg-muted/60 px-3 py-2">
                  <div className="min-w-0">
                    <strong className="block text-xs font-medium text-foreground">{t('aiConfig.default')}</strong>
                    <small className="block truncate text-[10px] text-muted-foreground">{t('aiConfig.defaultHint')}</small>
                  </div>
                  <Switch
                    checked={form.defaultConfig}
                    onCheckedChange={(checked) =>
                      setForm((current) => ({
                        ...current,
                        defaultConfig: checked,
                        enabled: checked || current.enabled,
                      }))
                    }
                    aria-label={t('aiConfig.default')}
                  />
                </div>
              </div>
            </div>
          </div>

          {/* 底部固定操作栏（检测结果直接内联在左侧，不增加弹窗高度） */}
          <DialogFooter className="shrink-0 items-center justify-between gap-2 border-t border-white/[0.08] bg-[#101013] px-5 py-3">
            <div className="min-w-0 flex-1">
              {connectionResult && (
                <div
                  data-full-message={connectionResult.message}
                  className={cn(
                    'inline-flex max-w-full items-center gap-2 rounded-lg border px-2.5 py-1 text-[11px]',
                    connectionResult.reachable
                      ? 'border-success/35 bg-success/10 text-success'
                      : 'border-danger/35 bg-danger/10 text-danger',
                  )}
                >
                  {connectionResult.reachable
                    ? <CheckCircle2 className="h-3.5 w-3.5 shrink-0" />
                    : <AlertTriangle className="h-3.5 w-3.5 shrink-0" />}
                  <span className="min-w-0 truncate" title={connectionResult.message}>
                    {connectionResult.message}
                  </span>
                  <small className="shrink-0 opacity-80">
                    {connectionResult.httpStatus
                      ? `HTTP ${connectionResult.httpStatus}`
                      : `${connectionResult.durationMillis ?? 0}ms`}
                  </small>
                </div>
              )}
            </div>

            <div className="flex shrink-0 items-center gap-2">
              <Button variant="secondary" size="sm" onClick={onClose}>
                {t('common.cancel')}
              </Button>
              <Button
                variant="outline"
                size="sm"
                disabled={draftTestMutation.isPending || saving || !form.baseUrl || proxyInvalid}
                onClick={() => draftTestMutation.mutate()}
              >
                {draftTestMutation.isPending
                  ? <LoaderCircle className="h-3.5 w-3.5 animate-spin" />
                  : <PlugZap className="h-3.5 w-3.5" />}
                <span>{t(draftTestMutation.isPending ? 'aiConfig.testing' : 'aiConfig.testConnection')}</span>
              </Button>
              <Button type="submit" size="sm" disabled={saving || proxyInvalid}>
                {saving && <LoaderCircle className="h-3.5 w-3.5 animate-spin" />}
                <span>{t(saving ? 'common.saving' : 'common.save')}</span>
              </Button>
            </div>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
