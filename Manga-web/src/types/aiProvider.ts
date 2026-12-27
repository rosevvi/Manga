export type AiCapability = 'TEXT' | 'IMAGE'
export type AiProxyType = 'NONE' | 'HTTP' | 'SOCKS5'
export type AiCallTimeout =
  | 'MINUTES_5'
  | 'MINUTES_15'
  | 'MINUTES_30'
  | 'MINUTES_60'
  | 'HOURS_2'
  | 'UNLIMITED'
export type AiWebSearchMode =
  | 'DISABLED'
  | 'AUTO'
  | 'OPENAI_WEB_SEARCH_OPTIONS'
  | 'ENABLE_SEARCH_FLAG'

/** 用户显式声明的自定义图像模型能力覆盖（优先级高于模型名前缀推断，与后端 ModelCapabilityOverride 1:1 对齐）。 */
export interface ModelCapabilityOverride {
  referenceSizes?: string[] | null
  resolutions?: string[] | null
  maxReferenceImages?: number | null
}

export interface AiProviderOption {
  value: string
  providerType?: string
  label: string
  baseUrl: string
  defaultBaseUrl?: string
  apiKeyRequired: boolean
  capabilities: AiCapability[]
  description: string
}

export interface AiProviderModelOption {
  id: string
  name: string
}

export interface AiProviderConfig {
  id: number
  name: string
  providerType: string
  providerLabel?: string
  providerDescription?: string
  baseUrl: string
  defaultModel?: string | null
  modelType?: AiCapability
  callTimeout?: AiCallTimeout | null
  webSearchMode?: AiWebSearchMode | null
  hasApiKey?: boolean
  apiKeyHint?: string | null
  apiKeyRequired?: boolean
  capabilities?: AiCapability[]
  proxyType?: AiProxyType
  proxyHost?: string | null
  proxyPort?: number | null
  proxyUsername?: string | null
  hasProxyPassword?: boolean
  enabled: boolean
  defaultConfig: boolean
  remark?: string | null
  capabilityOverride?: ModelCapabilityOverride | null
}

export interface AiProviderConfigPayload {
  name: string
  providerType: string
  modelType: AiCapability
  callTimeout?: AiCallTimeout | null
  webSearchMode?: AiWebSearchMode | null
  baseUrl: string
  defaultModel: string
  apiKey: string
  proxyType: AiProxyType
  proxyHost: string
  proxyPort: number | null
  proxyUsername: string
  proxyPassword: string
  removeProxyPassword: boolean
  enabled: boolean
  defaultConfig: boolean
  remark: string
  capabilityOverride?: ModelCapabilityOverride | null
}

export interface AiProviderDraftTestPayload {
  configId?: number
  providerType: string
  modelType: AiCapability
  baseUrl: string
  defaultModel: string
  apiKey: string
  proxyType: AiProxyType
  proxyHost: string
  proxyPort: number | null
  proxyUsername: string
  proxyPassword: string
  removeProxyPassword: boolean
}

export interface AiConnectionTestResult {
  reachable: boolean
  message: string
  httpStatus?: number | null
  durationMillis?: number | null
}

export interface RevealAiProviderKeyResponse {
  apiKey: string
}
