import { describe, expect, it } from 'vitest'
import {
  buildConfigPayload,
  DEFAULT_MODEL_WEB_SEARCH_MODE,
  EMPTY_AI_FORM,
  formFromConfig,
} from './aiProviderHelpers'
import type { AiProviderConfig } from '@/types/aiProvider'

describe('aiProviderHelpers webSearchMode', () => {
  it('preserves webSearchMode for TEXT configs and disables it for non-TEXT configs', () => {
    const textPayload = buildConfigPayload({
      ...EMPTY_AI_FORM,
      name: 'DashScope',
      providerType: 'DASHSCOPE',
      modelType: 'TEXT',
      webSearchMode: 'AUTO',
      baseUrl: 'https://dashscope.aliyuncs.com',
      defaultModel: 'qwen-max',
    })
    expect(textPayload.webSearchMode).toBe('AUTO')

    const imagePayload = buildConfigPayload({
      ...EMPTY_AI_FORM,
      name: 'Image Gen',
      providerType: 'OPENAI',
      modelType: 'IMAGE',
      webSearchMode: 'AUTO',
      baseUrl: 'https://api.openai.com',
      defaultModel: 'gpt-image-1',
    })
    expect(imagePayload.webSearchMode).toBe(DEFAULT_MODEL_WEB_SEARCH_MODE)
  })

  it('maps webSearchMode cleanly in formFromConfig with DISABLED default', () => {
    const config: AiProviderConfig = {
      id: 1,
      name: 'Qwen',
      providerType: 'DASHSCOPE',
      baseUrl: 'https://dashscope.aliyuncs.com',
      defaultModel: 'qwen-max',
      modelType: 'TEXT',
      webSearchMode: 'ENABLE_SEARCH_FLAG',
      enabled: true,
      defaultConfig: true,
    }
    expect(formFromConfig(config).webSearchMode).toBe('ENABLE_SEARCH_FLAG')
    expect(formFromConfig({ ...config, webSearchMode: undefined }).webSearchMode).toBe('DISABLED')
  })
})
