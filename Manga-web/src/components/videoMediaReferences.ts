import {
  VIDEO_GENERATION_MODE,
  VIDEO_MEDIA_LIMITS,
  type VideoGenerationMode,
} from '@/constants/generation'

export interface VideoMediaItem {
  /** 提交给后端的稳定存储引用（/uploads/... 或公网 http(s) URL）。 */
  value: string
  /** 浏览器预览/试听使用的地址。 */
  previewUrl: string
  /** 面向用户的简短展示名。 */
  label: string
}

export interface VideoMediaSelection {
  mode: VideoGenerationMode
  firstFrame: VideoMediaItem | null
  lastFrame: VideoMediaItem | null
  referenceImages: VideoMediaItem[]
  referenceAudios: VideoMediaItem[]
}

export const EMPTY_VIDEO_MEDIA_SELECTION: VideoMediaSelection = {
  mode: VIDEO_GENERATION_MODE.TEXT,
  firstFrame: null,
  lastFrame: null,
  referenceImages: [],
  referenceAudios: [],
}

/** 按模型计算允许的普通参考图上限（Flash 上限 5 张，标准上限 8 张）。 */
export function maxVideoReferenceImages(model?: string | null): number {
  if (model && model.toLowerCase().includes('flash')) {
    return VIDEO_MEDIA_LIMITS.flashMaxImages
  }
  return VIDEO_MEDIA_LIMITS.standardMaxImages
}

/** 校验当前视频模式的参考素材是否满足互斥与必填规则，合法返回 null。 */
export function validateVideoMediaSelection(
  selection: VideoMediaSelection,
  model?: string | null,
): string | null {
  if (selection.mode === VIDEO_GENERATION_MODE.KEYFRAME) {
    if (!selection.firstFrame && !selection.lastFrame) {
      return '首尾帧模式请至少选择首帧图或尾帧图。'
    }
    return null
  }
  if (selection.mode === VIDEO_GENERATION_MODE.REFERENCE) {
    if (selection.referenceImages.length === 0 && selection.referenceAudios.length === 0) {
      return '参考素材模式请至少添加 1 张参考图或 1 段参考音频。'
    }
    const maxImages = maxVideoReferenceImages(model)
    if (selection.referenceImages.length > maxImages) {
      return `当前模型最多支持 ${maxImages} 张参考图，请先移除多余图片。`
    }
    if (selection.referenceAudios.length > VIDEO_MEDIA_LIMITS.maxAudios) {
      return `最多支持 ${VIDEO_MEDIA_LIMITS.maxAudios} 段参考音频，请先移除多余音频。`
    }
    return null
  }
  return null
}

/** 将界面选择状态转换为严格符合后端契约的视频参数片段。 */
export function buildVideoMediaPayload(selection: VideoMediaSelection): {
  mode: VideoGenerationMode
  firstFrameImage?: string
  lastFrameImage?: string
  referenceImages?: string[]
  referenceAudios?: string[]
} {
  if (selection.mode === VIDEO_GENERATION_MODE.KEYFRAME) {
    return {
      mode: VIDEO_GENERATION_MODE.KEYFRAME,
      ...(selection.firstFrame ? { firstFrameImage: selection.firstFrame.value } : {}),
      ...(selection.lastFrame ? { lastFrameImage: selection.lastFrame.value } : {}),
    }
  }
  if (selection.mode === VIDEO_GENERATION_MODE.REFERENCE) {
    return {
      mode: VIDEO_GENERATION_MODE.REFERENCE,
      ...(selection.referenceImages.length > 0
        ? { referenceImages: selection.referenceImages.map((item) => item.value) }
        : {}),
      ...(selection.referenceAudios.length > 0
        ? { referenceAudios: selection.referenceAudios.map((item) => item.value) }
        : {}),
    }
  }
  return { mode: VIDEO_GENERATION_MODE.TEXT }
}

/** 校验用户手动粘贴的公网媒体链接（允许 http/https，不含凭据和锚点）。 */
export function isValidExternalMediaUrl(raw: string): boolean {
  const trimmed = raw.trim()
  if (!trimmed || trimmed.length > 2048) return false
  try {
    const parsed = new URL(trimmed)
    return (parsed.protocol === 'http:' || parsed.protocol === 'https:')
      && Boolean(parsed.hostname)
      && !parsed.username
      && !parsed.password
      && !parsed.hash
  } catch {
    return false
  }
}

/** 从链接或路径提取简短可读名称。 */
export function formatMediaLabel(url: string, fallback = '外部素材'): string {
  const trimmed = url.trim()
  if (!trimmed) return fallback
  try {
    const parsed = new URL(trimmed, 'http://localhost')
    const segment = parsed.pathname.split('/').filter(Boolean).pop()
    return segment ? decodeURIComponent(segment) : fallback
  } catch {
    return fallback
  }
}

/** 返回提案预览卡片使用的模式中文名。 */
export function videoModeLabel(mode?: string | null): string {
  if (mode === VIDEO_GENERATION_MODE.KEYFRAME) return '首尾帧控制'
  if (mode === VIDEO_GENERATION_MODE.REFERENCE) return '多模态参考'
  return '纯文生视频'
}
