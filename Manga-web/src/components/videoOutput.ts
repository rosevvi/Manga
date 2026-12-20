export interface VideoOutputOptions {
  resolutions: string[]
  minSeconds: number
  maxSeconds?: number
  maxReferenceImages?: number
  supportsSeed: boolean
  supportsAudio: boolean
  promptExpansionModes: string[]
}

export const EXPANSION_LABELS: Record<string, string> = {
  balanced: '均衡扩写',
  quality: '质量优先',
  disabled: '关闭扩写',
}

export interface VideoOutputDraft {
  resolution?: string
  seed?: string
  generateAudio?: boolean
  promptExpansionMode?: string
}

export function videoOutput(options: VideoOutputOptions | undefined, draft: VideoOutputDraft, ratio: string) {
  if (!options) return undefined
  const sizes = options.resolutions.filter((size) => size !== '1K' || ratio === '1:1')
  const modes = options.promptExpansionModes
  return {
    resolution: sizes.find((value) => value === draft.resolution) ?? sizes[0],
    ...(options.supportsSeed && draft.seed?.trim() ? { seed: Number(draft.seed) } : {}),
    ...(options.supportsAudio ? { generateAudio: draft.generateAudio ?? true } : {}),
    ...(modes.length ? { promptExpansionMode: modes.find((value) => value === draft.promptExpansionMode) ?? modes[0] } : {}),
  }
}

export function usesAdaptiveKeyframes(provider?: string) {
  return provider === 'MINIMAX' || provider === 'VECTRON_MINIMAX'
}

export function videoSummary(proposal: {
  configSnapshot?: { providerType?: string }
  model?: string
  seconds?: number
  aspectRatio?: string
  mode?: string
  output?: { resolution?: string; seed?: number; generateAudio?: boolean; promptExpansionMode?: string }
}) {
  const { model, seconds, aspectRatio, mode, output } = proposal
  const provider = proposal.configSnapshot?.providerType
  const adaptive = mode === 'KEYFRAME' && (provider ? usesAdaptiveKeyframes(provider) : model?.startsWith('MiniMax-H3'))
  return [
    model, seconds && String(seconds) + ' 秒', adaptive ? '跟随首尾帧' : aspectRatio,
    output?.resolution,
    output?.generateAudio == null ? null : output.generateAudio ? '有声' : '无声',
    output?.seed != null && '种子 ' + output.seed,
    output?.promptExpansionMode && EXPANSION_LABELS[output.promptExpansionMode],
  ].filter(Boolean).join(' · ')
}
