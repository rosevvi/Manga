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
      callTimeout: 'MINUTES_60',
      webSearchMode: 'AUTO',
      baseUrl: 'https://api.openai.com',
      defaultModel: 'gpt-image-1',
    })
    expect(imagePayload.webSearchMode).toBe(DEFAULT_MODEL_WEB_SEARCH_MODE)
    expect(imagePayload.callTimeout).toBe('MINUTES_60')

    const videoPayload = buildConfigPayload({
      ...EMPTY_AI_FORM,
      name: 'Video Gen',
      providerType: 'AGNES',
      modelType: 'VIDEO',
      callTimeout: 'HOURS_2',
      baseUrl: 'https://apihub.agnes-ai.com',
      defaultModel: 'agnes-video-2.5-flash',
    })
    expect(videoPayload.callTimeout).toBe('HOURS_2')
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

  it('serializes and restores custom VIDEO capability overrides cleanly', () => {
    const payload = buildConfigPayload({
      ...EMPTY_AI_FORM,
      name: 'Custom Video Gateway',
      providerType: 'CUSTOM',
      modelType: 'VIDEO',
      baseUrl: 'https://video.example.com',
      defaultModel: 'my-flf2v-motion-v3',
      enableCapabilityOverride: true,
      capResolutions: '720P,1080P',
      capMinSeconds: '4',
      capMaxSeconds: '10',
      capMaxRefImages: '4',
      capSupportsSeed: true,
      capSupportsAudio: true,
      capSupportsLastFrame: true,
      capSupportsMotionRef: true,
      capPreferredLanguage: 'zh',
    })
    expect(payload.capabilityOverride).toEqual({
      resolutions: ['720P', '1080P'],
      minSeconds: 4,
      maxSeconds: 10,
      maxReferenceImages: 4,
      supportsSeed: true,
      supportsAudio: true,
      supportsLastFrame: true,
      supportsMotionRef: true,
      preferredLanguage: 'zh',
    })

    const roundTripped = formFromConfig({
      id: 9,
      name: 'Custom Video Gateway',
      providerType: 'CUSTOM',
      baseUrl: 'https://video.example.com',
      defaultModel: 'my-flf2v-motion-v3',
      modelType: 'VIDEO',
      enabled: true,
      defaultConfig: false,
      capabilityOverride: payload.capabilityOverride,
    })
    expect(roundTripped.enableCapabilityOverride).toBe(true)
    expect(roundTripped.capSupportsLastFrame).toBe(true)
    expect(roundTripped.capSupportsMotionRef).toBe(true)
    expect(roundTripped.capResolutions).toBe('720P,1080P')
    expect(roundTripped.capMaxSeconds).toBe('10')
    expect(roundTripped.capMaxRefImages).toBe('4')
  })
})
