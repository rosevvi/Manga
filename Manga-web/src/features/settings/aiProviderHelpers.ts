import {
  AI_CAPABILITY_LABELS,
  AI_PROVIDER_OPTIONS,
  AI_PROXY_OPTIONS,
} from '@/constants/aiProvider'
import type {
  AiCallTimeout,
  AiCapability,
  AiProviderConfig,
  AiProviderConfigPayload,
  AiProviderOption,
  AiProxyType,
  AiWebSearchMode,
  ModelCapabilityOverride,
} from '@/types/aiProvider'

export const DEFAULT_PROVIDER = AI_PROVIDER_OPTIONS[0] as unknown as AiProviderOption

export const MODEL_TYPE_LABEL: Record<AiCapability, string> = {
  TEXT: '文本模型',
  IMAGE: '图片模型',
}

export const MODEL_CALL_TIMEOUTS: Array<[AiCallTimeout, string]> = [
  ['MINUTES_5', '5'],
  ['MINUTES_15', '15'],
  ['MINUTES_30', '30'],
  ['MINUTES_60', '60'],
  ['HOURS_2', '2h'],
  ['UNLIMITED', 'unlimited'],
]

export const DEFAULT_MODEL_CALL_TIMEOUT: AiCallTimeout = 'MINUTES_30'

export const MODEL_WEB_SEARCH_MODES: Array<[AiWebSearchMode, string]> = [
  ['DISABLED', 'aiConfig.webSearch.disabled'],
  ['AUTO', 'aiConfig.webSearch.auto'],
  ['OPENAI_WEB_SEARCH_OPTIONS', 'aiConfig.webSearch.openai'],
  ['ENABLE_SEARCH_FLAG', 'aiConfig.webSearch.enableSearch'],
]

export const DEFAULT_MODEL_WEB_SEARCH_MODE: AiWebSearchMode = 'DISABLED'

export interface AiProviderFormState {
  name: string
  providerType: string
  baseUrl: string
  defaultModel: string
  modelType: AiCapability
  callTimeout: AiCallTimeout
  webSearchMode: AiWebSearchMode
  apiKey: string
  proxyType: AiProxyType
  proxyHost: string
  proxyPort: string
  proxyUsername: string
  proxyPassword: string
  removeProxyPassword: boolean
  enabled: boolean
  defaultConfig: boolean
  remark: string
  enableCapabilityOverride: boolean
  imageSizes: string
  referenceSizes: string
  imageReferenceLimit: string
}

export const EMPTY_AI_FORM: AiProviderFormState = {
  name: '',
  providerType: DEFAULT_PROVIDER.value,
  baseUrl: DEFAULT_PROVIDER.baseUrl,
  defaultModel: '',
  modelType: 'TEXT',
  callTimeout: DEFAULT_MODEL_CALL_TIMEOUT,
  webSearchMode: DEFAULT_MODEL_WEB_SEARCH_MODE,
  apiKey: '',
  proxyType: 'NONE',
  proxyHost: '',
  proxyPort: '',
  proxyUsername: '',
  proxyPassword: '',
  removeProxyPassword: false,
  enabled: true,
  defaultConfig: false,
  remark: '',
  enableCapabilityOverride: false,
  imageSizes: '',
  referenceSizes: '',
  imageReferenceLimit: '',
}

export function normalizeProviderOption(
  provider: Omit<Partial<AiProviderOption>, 'defaultBaseUrl'> & {
    providerType?: string
    defaultBaseUrl?: string | null
  },
): AiProviderOption {
  const value = provider.value ?? provider.providerType ?? 'CUSTOM'
  return {
    value,
    label: provider.label ?? provider.providerType ?? value,
    baseUrl: provider.baseUrl ?? provider.defaultBaseUrl ?? '',
    apiKeyRequired: Boolean(provider.apiKeyRequired),
    capabilities: (provider.capabilities ?? []) as AiCapability[],
    description: provider.description ?? '',
  }
}

export function proxyPortValue(value: string | number | null | undefined): number | null {
  if (value === null || value === undefined || value === '') return null
  const port = Number(value)
  return Number.isInteger(port) && port >= 1 && port <= 65535 ? port : null
}

export function proxyDefaults(proxyType: AiProxyType): Partial<AiProviderFormState> {
  if (proxyType === 'NONE') {
    return {
      proxyType,
      proxyHost: '',
      proxyPort: '',
      proxyUsername: '',
      proxyPassword: '',
      removeProxyPassword: false,
    }
  }
  return { proxyType }
}

export function isProxyInvalid(form: AiProviderFormState): boolean {
  if (form.proxyType === 'NONE') return false
  return Boolean(
    !form.proxyHost.trim()
      || proxyPortValue(form.proxyPort) === null
      || (Boolean(form.proxyPassword) && !form.proxyUsername.trim()),
  )
}

function parseModelCapabilityOverride(form: AiProviderFormState): ModelCapabilityOverride | null {
  if (form.modelType === 'IMAGE' && form.enableCapabilityOverride) {
    const sizes = (value: string) => value.toLowerCase().replace(/\s*[×x]\s*/g, 'x').split(/[,，\s]+/).filter(Boolean)
    return {
      resolutions: sizes(form.imageSizes),
      referenceSizes: sizes(form.referenceSizes),
      maxReferenceImages: form.imageReferenceLimit.trim() ? Number(form.imageReferenceLimit) : null,
    }
  }
  return null
}

export function buildConfigPayload(form: AiProviderFormState): AiProviderConfigPayload {
  const proxyEnabled = form.proxyType !== 'NONE'
  return {
    name: form.name,
    providerType: form.providerType,
    modelType: form.modelType,
    callTimeout: form.callTimeout,
    webSearchMode: form.modelType === 'TEXT' && form.providerType !== 'MINIMAX' ? form.webSearchMode : DEFAULT_MODEL_WEB_SEARCH_MODE,
    baseUrl: form.baseUrl,
    defaultModel: form.defaultModel,
    apiKey: form.apiKey,
    proxyType: form.proxyType,
    proxyHost: proxyEnabled ? form.proxyHost : '',
    proxyPort: proxyEnabled ? proxyPortValue(form.proxyPort) : null,
    proxyUsername: proxyEnabled ? form.proxyUsername : '',
    proxyPassword: proxyEnabled ? form.proxyPassword : '',
    removeProxyPassword: proxyEnabled ? form.removeProxyPassword : false,
    enabled: form.enabled,
    defaultConfig: form.defaultConfig,
    remark: form.remark,
    capabilityOverride: parseModelCapabilityOverride(form),
  }
}

export function formFromConfig(config: AiProviderConfig): AiProviderFormState {
  const cap = config.capabilityOverride
  return {
    name: config.name,
    providerType: config.providerType,
    baseUrl: config.baseUrl,
    defaultModel: config.defaultModel ?? '',
    modelType: config.modelType ?? 'TEXT',
    callTimeout: config.callTimeout ?? DEFAULT_MODEL_CALL_TIMEOUT,
    webSearchMode: config.webSearchMode ?? DEFAULT_MODEL_WEB_SEARCH_MODE,
    apiKey: '',
    proxyType: config.proxyType ?? 'NONE',
    proxyHost: config.proxyHost ?? '',
    proxyPort: config.proxyPort ? String(config.proxyPort) : '',
    proxyUsername: config.proxyUsername ?? '',
    proxyPassword: '',
    removeProxyPassword: false,
    enabled: config.enabled,
    defaultConfig: config.defaultConfig,
    remark: config.remark ?? '',
    enableCapabilityOverride: Boolean(cap),
    imageSizes: config.modelType === 'IMAGE' ? cap?.resolutions?.join(',') ?? '' : '',
    referenceSizes: cap?.referenceSizes?.join(',') ?? '',
    imageReferenceLimit: config.modelType === 'IMAGE' ? String(cap?.maxReferenceImages ?? '') : '',
  }
}

export function proxyLabel(proxyType: AiProxyType | undefined, t: (key: string) => string): string {
  const option = AI_PROXY_OPTIONS.find((item) => item.value === (proxyType ?? 'NONE'))
  return t(option?.labelKey ?? 'aiConfig.proxy.none')
}

export function capabilityLabel(capability: string): string {
  return (AI_CAPABILITY_LABELS as Record<string, string>)[capability] ?? capability
}

export function validateAiConfigForm(
  form: AiProviderFormState,
  t: (key: string) => string,
): Partial<Record<'name' | 'baseUrl', string>> {
  const errors: Partial<Record<'name' | 'baseUrl', string>> = {}
  if (!form.name.trim()) errors.name = t('common.fieldRequired')
  if (!form.baseUrl.trim()) errors.baseUrl = t('common.fieldRequired')
  return errors
}
