export type AiCapability = 'TEXT' | 'IMAGE' | 'VIDEO'
export type AiProxyType = 'NONE' | 'HTTP' | 'SOCKS5'
export type AiCallTimeout =
  | 'MINUTES_5'
  | 'MINUTES_15'
  | 'MINUTES_30'
  | 'MINUTES_60'
  | 'HOURS_2'
  | 'UNLIMITED'

export interface AiProviderOption {
  value: string
  providerType?: string
  label: string
  baseUrl: string
  defaultBaseUrl?: string
  model: string
  recommendedModel?: string
  modelsByType?: Partial<Record<AiCapability, string>>
  apiKeyRequired: boolean
  capabilities: AiCapability[]
  description: string
}

export interface AiProviderConfig {
  id: number
  name: string
  providerType: string
  providerLabel?: string
  providerDescription?: string
  baseUrl: string
  defaultModel?: string | null
  recommendedModel?: string | null
  modelType?: AiCapability
  callTimeout?: AiCallTimeout | null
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
}

export interface AiProviderConfigPayload {
  name: string
  providerType: string
  modelType: AiCapability
  callTimeout?: AiCallTimeout | null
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
