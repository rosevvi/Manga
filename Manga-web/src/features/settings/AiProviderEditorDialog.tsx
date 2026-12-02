import { useEffect, useRef, useState, type FormEvent } from 'react'
import { useMutation } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  AlertTriangle,
  CheckCircle2,
  Eye,
  EyeOff,
  LoaderCircle,
  Network,
  PlugZap,
} from 'lucide-react'
import {
  revealAiProviderKey,
  testAiProviderDraftConnection,
} from '@/api/aiProviderApi'
import { AI_CONFIG_LIMITS, AI_PROXY_OPTIONS } from '@/constants/aiProvider'
import type {
  AiCallTimeout,
  AiCapability,
  AiConnectionTestResult,
  AiProviderConfig,
  AiProviderConfigPayload,
  AiProviderOption,
  AiProxyType,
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
import WorkspaceSelect from '@/components/WorkspaceSelect'
import { cn } from '@/lib/utils'
import {
  buildConfigPayload,
  EMPTY_AI_FORM,
  formFromConfig,
  isProxyInvalid,
  MODEL_CALL_TIMEOUTS,
  MODEL_TYPE_LABEL,
  proxyDefaults,
  proxyPortValue,
  suggestedModel,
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

/** 新增/编辑 AI 供应商配置弹窗（TS + Tailwind + shadcn/ui）。 */
export default function AiProviderEditorDialog({
  open,
  accessToken,
  editingConfig,
  hasExistingConfigs,
  providerOptions,
  providerLookup,
  saving,
  serverError,
  onClose,
  onSubmit,
}: AiProviderEditorDialogProps) {
  const { t } = useTranslation()
  const [form, setForm] = useState<AiProviderFormState>(EMPTY_AI_FORM)
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<'name' | 'baseUrl', string>>>({})
  const [localError, setLocalError] = useState('')
  const [connectionResult, setConnectionResult] = useState<AiConnectionTestResult | null>(null)
  const [showApiKey, setShowApiKey] = useState(false)
  const [revealedKey, setRevealedKey] = useState('')
  const [replacingKey, setReplacingKey] = useState(false)
  const [revealingKey, setRevealingKey] = useState(false)
  const [showProxyPassword, setShowProxyPassword] = useState(false)
  const keyGeneration = useRef(0)

  const proxyEnabled = form.proxyType !== 'NONE'
  const proxyInvalid = isProxyInvalid(form)
  const savedKey = Boolean(
    editingConfig?.hasApiKey && !replacingKey && form.providerType === editingConfig.providerType,
  )

  useEffect(() => {
    if (!open) return
    keyGeneration.current += 1
    setRevealedKey('')
    setShowApiKey(false)
    setReplacingKey(false)
    setRevealingKey(false)
    setShowProxyPassword(false)
    setFieldErrors({})
    setLocalError('')
    setConnectionResult(null)

    if (editingConfig) {
      setForm(formFromConfig(editingConfig))
    } else {
      const firstProvider = providerOptions[0]
      setForm({
        ...EMPTY_AI_FORM,
        providerType: firstProvider?.value ?? EMPTY_AI_FORM.providerType,
        baseUrl: firstProvider?.baseUrl ?? EMPTY_AI_FORM.baseUrl,
        defaultModel: firstProvider?.model ?? EMPTY_AI_FORM.defaultModel,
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

  const draftTestMutation = useMutation({
    mutationFn: () =>
      testAiProviderDraftConnection(accessToken, {
        configId: editingConfig?.id,
        providerType: form.providerType,
        modelType: form.modelType,
        baseUrl: form.baseUrl,
        defaultModel: form.defaultModel,
        apiKey: form.apiKey,
        proxyType: form.proxyType,
        proxyHost: form.proxyHost,
        proxyPort: proxyPortValue(form.proxyPort),
        proxyUsername: form.proxyUsername,
        proxyPassword: form.proxyPassword,
        removeProxyPassword: form.removeProxyPassword,
      }),
    onMutate: () => {
      setLocalError('')
      setConnectionResult(null)
    },
    onSuccess: (result) => setConnectionResult(result),
    onError: (err: Error) => setLocalError(err.message),
  })

  const updateForm = <K extends keyof AiProviderFormState>(field: K, value: AiProviderFormState[K]) => {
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

  const selectProvider = (providerType: string) => {
    keyGeneration.current += 1
    setRevealedKey('')
    setShowApiKey(false)
    setRevealingKey(false)
    const previousProvider = providerLookup.get(form.providerType)
    const nextProvider = providerLookup.get(providerType)
    const canApplyDefaultUrl = !form.baseUrl || form.baseUrl === previousProvider?.baseUrl
    const canApplyDefaultModel = !form.defaultModel
      || form.defaultModel === suggestedModel(previousProvider, form.modelType)
      || Boolean(previousProvider?.modelsByType)
      || Boolean(nextProvider?.modelsByType)
    const modelType: AiCapability = nextProvider?.capabilities.includes(form.modelType)
      ? form.modelType
      : nextProvider?.capabilities[0] ?? 'TEXT'

    setForm((current) => ({
      ...current,
      providerType,
      modelType,
      baseUrl: canApplyDefaultUrl || providerType === 'AGNES'
        ? nextProvider?.baseUrl ?? ''
        : current.baseUrl,
      defaultModel: providerType !== current.providerType && canApplyDefaultModel
        ? suggestedModel(nextProvider, modelType)
        : current.defaultModel,
      apiKey: providerType === current.providerType ? current.apiKey : '',
    }))
  }

  const applyProviderPreset = (provider: AiProviderOption) => {
    keyGeneration.current += 1
    setRevealedKey('')
    setShowApiKey(false)
    setRevealingKey(false)
    setForm((current) => {
      const modelType: AiCapability = provider.capabilities.includes(current.modelType)
        ? current.modelType
        : provider.capabilities[0] ?? 'TEXT'
      return {
        ...current,
        providerType: provider.value,
        modelType,
        apiKey: provider.value === current.providerType ? current.apiKey : '',
        name: current.name || provider.label,
        baseUrl: provider.baseUrl || current.baseUrl,
        defaultModel: suggestedModel(provider, modelType) || current.defaultModel,
      }
    })
  }

  const selectModelType = (modelType: AiCapability) => {
    setForm((current) => {
      if (modelType === current.modelType) return current
      const provider = providerLookup.get(current.providerType)
      const defaultModel = provider?.modelsByType ? suggestedModel(provider, modelType) : current.defaultModel
      return { ...current, modelType, defaultModel, defaultConfig: false }
    })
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
    setLocalError('')
    try {
      const result = await revealAiProviderKey(accessToken, editingConfig.id)
      if (generation !== keyGeneration.current) return
      setRevealedKey(result.apiKey)
      setShowApiKey(true)
    } catch (failure) {
      if (generation === keyGeneration.current) {
        setLocalError(failure instanceof Error ? failure.message : String(failure))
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
      return
    }
    setLocalError('')
    onSubmit(buildConfigPayload(form), editingConfig?.id ?? null)
  }

  const displayError = localError || serverError
  const currentCapabilities = providerLookup.get(form.providerType)?.capabilities ?? ['TEXT']

  return (
    <Dialog
      open={open}
      onOpenChange={(nextOpen) => {
        if (!nextOpen) onClose()
      }}
    >
      <DialogContent closeLabel={t('common.close')} className="max-w-[780px] p-6">
        <form onSubmit={handleSubmit} noValidate className="space-y-5">
          <DialogHeader className="border-b border-border/70 pb-3.5">
            <span className="text-[11px] font-semibold tracking-[0.16em] text-accent-foreground uppercase">
              {t('aiConfig.editorEyebrow')}
            </span>
            <DialogTitle className="text-[19px]">
              {t(editingConfig ? 'aiConfig.editTitle' : 'aiConfig.createTitle')}
            </DialogTitle>
          </DialogHeader>

          {/* 服务商预设快选条 */}
          <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 lg:grid-cols-4">
            {providerOptions.map((provider) => {
              const active = form.providerType === provider.value
              return (
                <button
                  key={provider.value}
                  type="button"
                  onClick={() => applyProviderPreset(provider)}
                  className={cn(
                    'flex cursor-pointer flex-col items-start rounded-xl border px-3 py-2 text-left transition-all duration-150',
                    active
                      ? 'border-white/35 bg-white/[0.1] text-white shadow-[inset_0_1px_0_rgba(255,255,255,0.1)]'
                      : 'border-white/[0.08] bg-[#161619] text-zinc-300 hover:border-white/[0.18] hover:bg-[#1c1c21]',
                  )}
                >
                  <strong className="truncate text-xs font-semibold text-foreground">
                    {provider.label}
                  </strong>
                  <small className="mt-0.5 line-clamp-1 text-[10px] text-muted-foreground">
                    {provider.description}
                  </small>
                </button>
              )
            })}
          </div>

          {/* 表单主体 */}
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <Label htmlFor="ai-config-name">{t('aiConfig.field.name')}</Label>
              <Input
                id="ai-config-name"
                maxLength={AI_CONFIG_LIMITS.name}
                value={form.name}
                onChange={(event) => updateForm('name', event.target.value)}
              />
              {fieldErrors.name && <p className="text-xs text-danger">{fieldErrors.name}</p>}
            </div>

            <div className="space-y-1.5">
              <Label>{t('aiConfig.field.provider')}</Label>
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

            <div className="space-y-1.5 sm:col-span-2">
              <Label htmlFor="ai-config-base-url">{t('aiConfig.field.baseUrl')}</Label>
              <Input
                id="ai-config-base-url"
                type="url"
                maxLength={AI_CONFIG_LIMITS.baseUrl}
                value={form.baseUrl}
                onChange={(event) => updateForm('baseUrl', event.target.value)}
                placeholder="https://api.example.com"
              />
              {fieldErrors.baseUrl && <p className="text-xs text-danger">{fieldErrors.baseUrl}</p>}
            </div>

            <div className="space-y-1.5">
              <Label>{t('aiConfig.modelType')}</Label>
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

            <div className="space-y-1.5">
              <Label htmlFor="ai-config-model">{t('aiConfig.field.model')}</Label>
              <Input
                id="ai-config-model"
                maxLength={AI_CONFIG_LIMITS.model}
                value={form.defaultModel}
                onChange={(event) => updateForm('defaultModel', event.target.value)}
                placeholder={
                  suggestedModel(providerLookup.get(form.providerType), form.modelType)
                  || t('aiConfig.modelPlaceholder')
                }
              />
            </div>

            {form.modelType === 'TEXT' && (
              <div className="space-y-1.5 sm:col-span-2">
                <Label>{t('aiConfig.callTimeout')}</Label>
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
                  <p className="text-[11px] text-muted-foreground">{t('aiConfig.callTimeout.hint')}</p>
                )}
              </div>
            )}

            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <Label htmlFor="ai-config-api-key">{t('aiConfig.field.apiKey')}</Label>
                {savedKey && (
                  <button
                    type="button"
                    onClick={() => {
                      keyGeneration.current += 1
                      setRevealedKey('')
                      setShowApiKey(false)
                      setReplacingKey(true)
                    }}
                    className="cursor-pointer text-[11px] font-medium text-accent-foreground hover:underline"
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
                  placeholder={editingConfig?.hasApiKey ? (editingConfig.apiKeyHint ?? 'sk-...') : 'sk-...'}
                  className="pr-10"
                />
                <button
                  type="button"
                  aria-label={t(showApiKey ? 'aiConfig.hideApiKey' : 'aiConfig.showApiKey')}
                  title={t(showApiKey ? 'aiConfig.hideApiKey' : 'aiConfig.showApiKey')}
                  disabled={revealingKey}
                  onClick={toggleApiKey}
                  className="absolute right-2 inline-flex h-7 w-7 cursor-pointer items-center justify-center rounded-md text-muted-foreground transition-colors hover:bg-white/[0.06] hover:text-foreground disabled:opacity-50"
                >
                  {revealingKey
                    ? <LoaderCircle className="h-3.5 w-3.5 animate-spin" />
                    : showApiKey ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                </button>
              </div>
            </div>

            <div className="space-y-1.5">
              <Label className="inline-flex items-center gap-1.5">
                <Network className="h-3.5 w-3.5 text-muted-foreground" />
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

            {proxyEnabled && (
              <>
                <div className="space-y-1.5">
                  <Label htmlFor="ai-proxy-host">{t('aiConfig.proxy.host')}</Label>
                  <Input
                    id="ai-proxy-host"
                    maxLength={AI_CONFIG_LIMITS.proxyHost}
                    value={form.proxyHost}
                    onChange={(event) => updateForm('proxyHost', event.target.value)}
                    placeholder="127.0.0.1"
                  />
                </div>
                <div className="space-y-1.5">
                  <Label htmlFor="ai-proxy-port">{t('aiConfig.proxy.port')}</Label>
                  <Input
                    id="ai-proxy-port"
                    type="number"
                    min={1}
                    max={65535}
                    value={form.proxyPort}
                    onChange={(event) => updateForm('proxyPort', event.target.value)}
                    placeholder="7890"
                  />
                </div>
                <div className="space-y-1.5">
                  <Label htmlFor="ai-proxy-user">{t('aiConfig.proxy.username')}</Label>
                  <Input
                    id="ai-proxy-user"
                    maxLength={AI_CONFIG_LIMITS.proxyUsername}
                    value={form.proxyUsername}
                    onChange={(event) => updateForm('proxyUsername', event.target.value)}
                    placeholder={t('aiConfig.proxy.optional')}
                  />
                </div>
                <div className="space-y-1.5">
                  <Label htmlFor="ai-proxy-pass">{t('aiConfig.proxy.password')}</Label>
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
                      className="pr-10"
                    />
                    <button
                      type="button"
                      aria-label={t(showProxyPassword ? 'aiConfig.proxy.hidePassword' : 'aiConfig.proxy.showPassword')}
                      title={t(showProxyPassword ? 'aiConfig.proxy.hidePassword' : 'aiConfig.proxy.showPassword')}
                      disabled={form.removeProxyPassword}
                      onClick={() => setShowProxyPassword((visible) => !visible)}
                      className="absolute right-2 inline-flex h-7 w-7 cursor-pointer items-center justify-center rounded-md text-muted-foreground hover:bg-white/[0.06] hover:text-foreground disabled:opacity-50"
                    >
                      {showProxyPassword ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                    </button>
                  </div>
                </div>
                {editingConfig?.hasProxyPassword && (
                  <label className="inline-flex cursor-pointer items-center gap-2 text-xs text-muted-foreground sm:col-span-2">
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
                  <p className="text-xs text-danger sm:col-span-2">{t('aiConfig.proxy.invalid')}</p>
                )}
              </>
            )}

            <div className="space-y-1.5 sm:col-span-2">
              <Label htmlFor="ai-config-remark">{t('aiConfig.field.remark')}</Label>
              <Textarea
                id="ai-config-remark"
                maxLength={AI_CONFIG_LIMITS.remark}
                rows={3}
                value={form.remark}
                onChange={(event) => updateForm('remark', event.target.value)}
              />
            </div>

            <div className="flex items-center justify-between gap-3 rounded-xl border border-border/80 bg-muted/60 px-3.5 py-2.5">
              <div>
                <strong className="block text-xs font-medium text-foreground">{t('aiConfig.enabled')}</strong>
                <small className="text-[11px] text-muted-foreground">{t('aiConfig.enabledHint')}</small>
              </div>
              <Switch
                checked={form.enabled}
                onCheckedChange={(checked) => updateForm('enabled', checked)}
                aria-label={t('aiConfig.enabled')}
              />
            </div>

            <div className="flex items-center justify-between gap-3 rounded-xl border border-border/80 bg-muted/60 px-3.5 py-2.5">
              <div>
                <strong className="block text-xs font-medium text-foreground">{t('aiConfig.default')}</strong>
                <small className="text-[11px] text-muted-foreground">{t('aiConfig.defaultHint')}</small>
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

          {connectionResult && (
            <div
              data-full-message={connectionResult.message}
              className={cn(
                'flex items-center gap-2.5 rounded-lg border px-3 py-2 text-xs',
                connectionResult.reachable
                  ? 'border-success/35 bg-success/10 text-success'
                  : 'border-danger/35 bg-danger/10 text-danger',
              )}
            >
              {connectionResult.reachable
                ? <CheckCircle2 className="h-4 w-4 shrink-0" />
                : <AlertTriangle className="h-4 w-4 shrink-0" />}
              <span className="min-w-0 flex-1 truncate" title={connectionResult.message}>
                {connectionResult.message}
              </span>
              <small className="shrink-0 opacity-85">
                {connectionResult.httpStatus
                  ? `HTTP ${connectionResult.httpStatus}`
                  : `${connectionResult.durationMillis ?? 0}ms`}
              </small>
            </div>
          )}

          {displayError && (
            <div
              role="alert"
              className="rounded-lg border border-danger/35 bg-danger/10 px-3.5 py-2.5 text-xs text-danger"
            >
              {displayError}
            </div>
          )}

          <DialogFooter className="border-t border-border/70 pt-4">
            <Button variant="secondary" onClick={onClose}>
              {t('common.cancel')}
            </Button>
            <Button
              variant="outline"
              disabled={draftTestMutation.isPending || saving || !form.baseUrl || proxyInvalid}
              onClick={() => draftTestMutation.mutate()}
            >
              {draftTestMutation.isPending
                ? <LoaderCircle className="h-3.5 w-3.5 animate-spin" />
                : <PlugZap className="h-3.5 w-3.5" />}
              <span>{t(draftTestMutation.isPending ? 'aiConfig.testing' : 'aiConfig.testConnection')}</span>
            </Button>
            <Button type="submit" disabled={saving || proxyInvalid}>
              {saving && <LoaderCircle className="h-3.5 w-3.5 animate-spin" />}
              <span>{t(saving ? 'common.saving' : 'common.save')}</span>
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
