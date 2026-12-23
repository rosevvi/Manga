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
  VideoCapabilityOverride,
} from '@/types/aiProvider'

export const DEFAULT_PROVIDER = AI_PROVIDER_OPTIONS[0] as unknown as AiProviderOption

export const MODEL_TYPE_LABEL: Record<AiCapability, string> = {
  TEXT: '文本模型',
  IMAGE: '图片模型',
  VIDEO: '视频模型',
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
  capResolutions: string
  capMinSeconds: string
  capMaxSeconds: string
  capMaxRefImages: string
  capSupportsSeed: boolean
  capSupportsAudio: boolean
  capSupportsLastFrame: boolean
  capSupportsMotionRef: boolean
  capPreferredLanguage: string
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
  capResolutions: '720P,1080P',
  capMinSeconds: '4',
  capMaxSeconds: '12',
  capMaxRefImages: '4',
  capSupportsSeed: true,
  capSupportsAudio: true,
  capSupportsLastFrame: true,
  capSupportsMotionRef: false,
  capPreferredLanguage: 'zh',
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

function parseVideoCapabilityOverride(form: AiProviderFormState): VideoCapabilityOverride | null {
  if (form.modelType !== 'VIDEO' || !form.enableCapabilityOverride) {
    return null
  }
  const resolutions = form.capResolutions
    .split(/[,，\s]+/)
    .map((s) => s.trim())
    .filter(Boolean)
  const minSec = Number(form.capMinSeconds)
  const maxSec = Number(form.capMaxSeconds)
  const maxRef = Number(form.capMaxRefImages)
  return {
    resolutions: resolutions.length > 0 ? resolutions : null,
    minSeconds: Number.isInteger(minSec) && minSec >= 1 ? minSec : null,
    maxSeconds: Number.isInteger(maxSec) && maxSec >= 1 ? maxSec : null,
    maxReferenceImages: Number.isInteger(maxRef) && maxRef >= 0 ? maxRef : null,
    supportsSeed: form.capSupportsSeed,
    supportsAudio: form.capSupportsAudio,
    supportsLastFrame: form.capSupportsLastFrame,
    supportsMotionRef: form.capSupportsMotionRef,
    preferredLanguage: form.capPreferredLanguage.trim() || null,
  }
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
    capabilityOverride: parseVideoCapabilityOverride(form),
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
    capResolutions: cap?.resolutions?.length ? cap.resolutions.join(',') : '720P,1080P',
    capMinSeconds: cap?.minSeconds != null ? String(cap.minSeconds) : '4',
    capMaxSeconds: cap?.maxSeconds != null ? String(cap.maxSeconds) : '12',
    capMaxRefImages: cap?.maxReferenceImages != null ? String(cap.maxReferenceImages) : '4',
    capSupportsSeed: cap?.supportsSeed ?? true,
    capSupportsAudio: cap?.supportsAudio ?? true,
    capSupportsLastFrame: cap?.supportsLastFrame ?? true,
    capSupportsMotionRef: cap?.supportsMotionRef ?? false,
    capPreferredLanguage: cap?.preferredLanguage ?? 'zh',
  }
}

export function proxyLabel(proxyType: AiProxyType | undefined, t: (key: string) => string): string {
  const option = AI_PROXY_OPTIONS.find((item) => item.value === (proxyType ?? 'NONE'))
  return t(option?.labelKey ?? 'aiConfig.proxy.none')
}

export function webSearchLabel(mode: AiWebSearchMode | null | undefined, t: (key: string) => string): string {
  const option = MODEL_WEB_SEARCH_MODES.find(([value]) => value === (mode ?? DEFAULT_MODEL_WEB_SEARCH_MODE))
  return t(option?.[1] ?? 'aiConfig.webSearch.disabled')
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
