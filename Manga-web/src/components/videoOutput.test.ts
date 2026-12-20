import { describe, expect, it } from 'vitest'
import { videoOutput, videoSummary } from './videoOutput'

const agnes = {
  resolutions: ['720P', '1080P', '1K', '2K'],
  supportsAudio: false, supportsSeed: true, minSeconds: 4, promptExpansionModes: [],
}

const h3 = {
  resolutions: ['768P', '480P'],
  supportsAudio: true, supportsSeed: false, minSeconds: 5, promptExpansionModes: ['balanced', 'quality', 'disabled'],
}

describe('分镜视频输出', () => {
  it('切换模型时不发送不支持的参数，保留零种子和无声设置', () => {
    const draft = { resolution: '2K', seed: '0', generateAudio: false, promptExpansionMode: 'quality' }
    expect(videoOutput(agnes, draft, '16:9')).toEqual({ resolution: '2K', seed: 0 })
    expect(videoOutput(h3, draft, '9:16')).toEqual({
      resolution: '768P', generateAudio: false, promptExpansionMode: 'quality',
    })
  })

  it('方形分辨率仅在方形画幅生效，随机种子缺省时不发送', () => {
    expect(videoOutput(agnes, { resolution: '1K' }, '1:1')).toEqual({ resolution: '1K' })
    expect(videoOutput(agnes, { resolution: '1K' }, '21:9')).toEqual({ resolution: '720P' })
    expect(videoOutput(undefined, {}, '16:9')).toBeUndefined()
  })

  it('自定义模型按 Vectron 服务商识别首尾帧', () => {
    expect(videoSummary({ model: 'Custom/Video', mode: 'KEYFRAME', aspectRatio: '16:9',
      configSnapshot: { providerType: 'VECTRON_MINIMAX' },
    })).toBe('Custom/Video · 跟随首尾帧')
  })

  it('预览展示真实输出，首尾帧不显示无效画幅', () => {
    expect(videoSummary({ model: 'MiniMax-H3-Max', seconds: 6, aspectRatio: '16:9', mode: 'KEYFRAME',
      output: { resolution: '480P', generateAudio: false, promptExpansionMode: 'quality' },
    })).toBe('MiniMax-H3-Max · 6 秒 · 跟随首尾帧 · 480P · 无声 · 质量优先')
  })
})
