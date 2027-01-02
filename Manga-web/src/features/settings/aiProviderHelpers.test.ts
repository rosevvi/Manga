import { describe, expect, it } from 'vitest'
import {
  buildConfigPayload,
  DEFAULT_MODEL_WEB_SEARCH_MODE,
  EMPTY_AI_FORM,
  formFromConfig,
  validateAiConfigForm,
} from './aiProviderHelpers'
import type { AiProviderConfig } from '@/types/aiProvider'

it('保存需要具体的模型 ID，允许自定义模型并去掉首尾空白', () => {
  const form = { ...EMPTY_AI_FORM, name: 'Agnes AI', defaultModel: '   ' }
  expect(validateAiConfigForm(form, key => key).defaultModel).toBe('aiConfig.modelRequired')
  form.defaultModel = '  my-chat-model  '
  expect(validateAiConfigForm(form, key => key).defaultModel).toBeUndefined()
  expect(buildConfigPayload(form).defaultModel).toBe('my-chat-model')
})

describe('aiProviderHelpers webSearchMode', () => {
  it('preserves webSearchMode for TEXT configs and disables it for non-TEXT configs', () => {
    const textPayload = buildConfigPayload({
      ...EMPTY_AI_FORM,
      name: 'DashScope',
      providerType: 'DASHSCOPE',
      modelType: 'TEXT',
      baseUrl: 'https://dashscope.aliyuncs.com',
      defaultModel: 'qwen-max',
    })
    expect(textPayload.webSearchMode).toBe('AUTO')

    const imagePayload = buildConfigPayload({
      ...EMPTY_AI_FORM,
      name: 'Image Gen',
      providerType: 'OPENAI',
      modelType: 'IMAGE',
      callTimeout: 'MINUTES_60',
      webSearchMode: 'AUTO',
      baseUrl: 'https://api.openai.com',
      defaultModel: 'gpt-image-1',
    })
    expect(imagePayload.webSearchMode).toBe('DISABLED')
    expect(imagePayload.callTimeout).toBe('MINUTES_60')
  })

  it('maps webSearchMode cleanly in formFromConfig with AUTO default', () => {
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
    expect(formFromConfig({ ...config, webSearchMode: 'DISABLED' }).webSearchMode).toBe('DISABLED')
    expect(formFromConfig({ ...config, webSearchMode: undefined }).webSearchMode).toBe(DEFAULT_MODEL_WEB_SEARCH_MODE)
  })
})

describe('图像配置能力', () => {
  it('按生成模式分别回填尺寸，并保留零参考图限制', () => {
    const form = { ...EMPTY_AI_FORM, modelType: 'IMAGE' as const, enableCapabilityOverride: true,
      imageSizes: '1248 × 832，1024X1024', referenceSizes: '1248x832', imageReferenceLimit: '0' }
    const payload = buildConfigPayload(form)
    expect(payload.capabilityOverride).toEqual({
      resolutions: ['1248x832', '1024x1024'], referenceSizes: ['1248x832'], maxReferenceImages: 0,
    })
    const restored = formFromConfig({ ...payload, id: 2 } as AiProviderConfig)
    expect(restored.imageReferenceLimit).toBe('0')
    expect(restored.referenceSizes).toBe('1248x832')
    expect(buildConfigPayload({ ...restored, enableCapabilityOverride: false }).capabilityOverride).toBeNull()
  })
})
