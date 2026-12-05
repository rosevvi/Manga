import { apiRequest } from './httpClient'
import {
  AI_PROVIDER_ENDPOINTS,
  aiProviderConfigEndpoint,
  aiProviderDefaultEndpoint,
  aiProviderTestEndpoint,
} from '@/constants/aiProvider'
import type {
  AiConnectionTestResult,
  AiProviderConfig,
  AiProviderConfigPayload,
  AiProviderDraftTestPayload,
  AiProviderModelOption,
  AiProviderOption,
  RevealAiProviderKeyResponse,
} from '@/types/aiProvider'

export function getAiProviderOptions(accessToken: string): Promise<AiProviderOption[]> {
  return apiRequest<AiProviderOption[]>({
    url: AI_PROVIDER_ENDPOINTS.providers,
    method: 'GET',
    accessToken,
  })
}

export function getAiProviderConfigs(accessToken: string): Promise<AiProviderConfig[]> {
  return apiRequest<AiProviderConfig[]>({
    url: AI_PROVIDER_ENDPOINTS.configs,
    method: 'GET',
    accessToken,
  })
}

/** 仅在用户点击眼睛时获取密钥，不缓存。 */
export function revealAiProviderKey(
  accessToken: string,
  configId: number,
): Promise<RevealAiProviderKeyResponse> {
  return apiRequest<RevealAiProviderKeyResponse>({
    url: `${aiProviderConfigEndpoint(configId)}/reveal-key`,
    method: 'POST',
    headers: { 'Cache-Control': 'no-store' },
    accessToken,
  })
}

export function createAiProviderConfig(
  accessToken: string,
  config: AiProviderConfigPayload,
): Promise<AiProviderConfig> {
  return apiRequest<AiProviderConfig>({
    url: AI_PROVIDER_ENDPOINTS.configs,
    method: 'POST',
    data: config,
    accessToken,
  })
}

export function updateAiProviderConfig(
  accessToken: string,
  configId: number,
  config: AiProviderConfigPayload,
): Promise<AiProviderConfig> {
  return apiRequest<AiProviderConfig>({
    url: aiProviderConfigEndpoint(configId),
    method: 'PUT',
    data: config,
    accessToken,
  })
}

export function deleteAiProviderConfig(accessToken: string, configId: number): Promise<void> {
  return apiRequest<void>({
    url: aiProviderConfigEndpoint(configId),
    method: 'DELETE',
    accessToken,
  })
}

export function setDefaultAiProviderConfig(accessToken: string, configId: number): Promise<void> {
  return apiRequest<void>({
    url: aiProviderDefaultEndpoint(configId),
    method: 'PUT',
    accessToken,
  })
}

export function testAiProviderConnection(
  accessToken: string,
  configId: number,
): Promise<AiConnectionTestResult> {
  return apiRequest<AiConnectionTestResult>({
    url: aiProviderTestEndpoint(configId),
    method: 'POST',
    accessToken,
  })
}

export function testAiProviderDraftConnection(
  accessToken: string,
  config: AiProviderDraftTestPayload,
): Promise<AiConnectionTestResult> {
  return apiRequest<AiConnectionTestResult>({
    url: AI_PROVIDER_ENDPOINTS.testConnection,
    method: 'POST',
    data: config,
    accessToken,
  })
}

/** 按当前编辑草稿拉取上游可用模型列表（支持未保存配置）。 */
export function listAiProviderModels(
  accessToken: string,
  config: AiProviderDraftTestPayload,
): Promise<AiProviderModelOption[]> {
  return apiRequest<AiProviderModelOption[]>({
    url: AI_PROVIDER_ENDPOINTS.models,
    method: 'POST',
    data: config,
    accessToken,
  })
}
