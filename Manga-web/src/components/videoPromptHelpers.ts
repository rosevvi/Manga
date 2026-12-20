import {
  DEFAULT_VIDEO_SETTINGS,
  VIDEO_GENERATION_MODE,
  VIDEO_SECONDS_RANGE,
} from '@/constants/generation'
import type { VideoMediaItem, VideoMediaSelection } from './videoMediaReferences'

export type VideoMentionKind = 'FIRST_FRAME' | 'LAST_FRAME' | 'IMAGE' | 'AUDIO' | 'CHAPTER_ASSET'

export interface VideoMentionOption {
  id: string
  kind: VideoMentionKind
  /** 英文模式下插入的 @ 标记（未绑定资产在选中后会动态分配 @PictureN）。 */
  tokenEn: string
  /** 中文模式下插入的 @ 标记（未绑定资产在选中后会动态分配 @图N）。 */
  tokenZh: string
  /** 主名称（例如「陆江仙 · 正面」「冷峻女声.mp3」）。 */
  label: string
  /** 副说明（例如「首帧」「参考图 1」「角色设定图 · 选中自动关联」）。 */
  subtitle: string
  /** 可选图片预览地址。 */
  previewUrl?: string
  /** 是否已经绑定在当前视频参考面板中。 */
  attached: boolean
  /** 尚未绑定但可直接附加到参考图的媒体对象。 */
  mediaItem?: VideoMediaItem
}

export interface VideoReferenceHintPayload {
  token: string
  kind: 'FIRST_FRAME' | 'LAST_FRAME' | 'IMAGE' | 'AUDIO'
  label: string
}

export interface VideoDurationRecommendation {
  /** 最终建议应用的视频秒数（4–12 秒）。 */
  seconds: number
  /** 未截断的估算需求秒数。 */
  estimatedSeconds: number
  /** 对白有效字/词数。 */
  dialogueUnits: number
  /** 是否存在对白。 */
  hasDialogue: boolean
  /** 对白估算秒数是否超出 12 秒上限。 */
  exceedsMax: boolean
  /** 面向用户的简短建议说明。 */
  reason: string
}

export interface ActiveMentionMatch {
  /** @ 符号在文本中的起始下标。 */
  start: number
  /** 当前光标下标（替换终点）。 */
  end: number
  /** @ 之后已输入的筛选关键词。 */
  query: string
}

const SPEAKER_PREFIX_RE = /^\s*[^\s:："“”「」『』]{1,12}\s*[:：]\s*/gm
const CJK_CHAR_RE = /[\u4e00-\u9fff]/g
const ENGLISH_WORD_RE = /[A-Za-z0-9]+(?:'[A-Za-z]+)?/g
const WORD_CHAR_BEFORE_AT_RE = /[A-Za-z0-9_.]/
const TRAILING_PUNCT_OR_SPACE_RE = /^[\s,.;:!?，。；：！？、）)】\]]/

const CJK_CHARS_PER_SECOND = 4.0
const ENGLISH_WORDS_PER_SECOND = 2.5
const SPEECH_MARGIN_SECONDS = 1.0

const ASSET_KIND_LABELS: Record<string, string> = {
  CHARACTER: '角色',
  SCENE: '场景',
  PROP: '道具',
}

function clampSeconds(value: number): number {
  return Math.max(VIDEO_SECONDS_RANGE.min, Math.min(VIDEO_SECONDS_RANGE.max, value))
}

/**
 * 按与后端 VideoDurationAdvisor 一致的公式估算推荐视频秒数（4–12 秒）：
 * - 对白按中文 4 字/秒、英文 2.5 词/秒 + 1 秒起承留白计算；
 * - 同时参考镜头标注时长与画面描述密度，并在对白超出 12 秒时给出拆镜提醒。
 */
export function recommendVideoDuration(input: {
  dialogue?: string | null
  durationSeconds?: number | null
  content?: string | null
}): VideoDurationRecommendation {
  const rawDuration = Number(input.durationSeconds ?? 0)
  const base = Number.isFinite(rawDuration) && rawDuration > 0
    ? clampSeconds(Math.round(rawDuration))
    : DEFAULT_VIDEO_SETTINGS.seconds

  const contentLen = (input.content ?? '').trim().length
  const contentHint = contentLen >= 140 ? 7 : contentLen >= 75 ? 6 : 0

  const rawDialogue = (input.dialogue ?? '').trim()
  const spoken = rawDialogue ? rawDialogue.replace(SPEAKER_PREFIX_RE, '') : ''
  const cjkCount = (spoken.match(CJK_CHAR_RE) ?? []).length
  const englishWords = (spoken.match(ENGLISH_WORD_RE) ?? []).length
  const dialogueUnits = cjkCount + englishWords
  const hasDialogue = dialogueUnits > 0

  const speechNeeded = hasDialogue
    ? Math.ceil(cjkCount / CJK_CHARS_PER_SECOND + englishWords / ENGLISH_WORDS_PER_SECOND + SPEECH_MARGIN_SECONDS)
    : 0

  const estimatedSeconds = Math.max(base, contentHint, speechNeeded)
  const seconds = clampSeconds(estimatedSeconds)
  const exceedsMax = speechNeeded > VIDEO_SECONDS_RANGE.max

  let reason: string
  if (exceedsMax) {
    reason = `${dialogueUnits} 字对白估需约 ${speechNeeded} 秒，已超 12 秒上限，建议拆镜或精简`
  } else if (hasDialogue && speechNeeded >= base && speechNeeded >= contentHint) {
    reason = `${dialogueUnits} 字对白`
  } else if (contentHint > base) {
    reason = '画面动作细节较丰富'
  } else if (hasDialogue) {
    reason = `${dialogueUnits} 字对白 · 贴合镜头时长`
  } else {
    reason = '贴合镜头标注时长'
  }

  return {
    seconds,
    estimatedSeconds,
    dialogueUnits,
    hasDialogue,
    exceedsMax,
    reason,
  }
}

/** 将视频面板当前激活模式下的已选素材打包为后端 AI 提示词起草上下文所需的 videoReferences。 */
export function buildVideoReferenceHints(selection: VideoMediaSelection): VideoReferenceHintPayload[] {
  if (selection.mode === VIDEO_GENERATION_MODE.KEYFRAME) {
    const hints: VideoReferenceHintPayload[] = []
    if (selection.firstFrame) {
      hints.push({
        token: '@FirstFrame',
        kind: 'FIRST_FRAME',
        label: selection.firstFrame.label,
      })
    }
    if (selection.lastFrame) {
      hints.push({
        token: '@LastFrame',
        kind: 'LAST_FRAME',
        label: selection.lastFrame.label,
      })
    }
    return hints
  }
  if (selection.mode === VIDEO_GENERATION_MODE.REFERENCE) {
    return [
      ...selection.referenceImages.map((item, idx) => ({
        token: `@Picture${idx + 1}`,
        kind: 'IMAGE' as const,
        label: item.label,
      })),
      ...selection.referenceAudios.map((item, idx) => ({
        token: `@Audio${idx + 1}`,
        kind: 'AUDIO' as const,
        label: item.label,
      })),
    ]
  }
  return []
}

/** 构建视频提示词编辑器中输入 @ 时的候选列表：已绑定素材优先，其次为可自动关联的镜头图与章节资产。 */
export function buildVideoMentionOptions(
  selection: VideoMediaSelection,
  chapterAssets: any[] | null | undefined,
  shotImageItem?: VideoMediaItem | null,
): VideoMentionOption[] {
  const keyframeItems: VideoMentionOption[] = []
  if (selection.firstFrame) {
    keyframeItems.push({
      id: 'bound:first-frame',
      kind: 'FIRST_FRAME',
      tokenEn: '@FirstFrame',
      tokenZh: '@首帧',
      label: selection.firstFrame.label,
      subtitle: '首帧图',
      previewUrl: selection.firstFrame.previewUrl,
      attached: true,
      mediaItem: selection.firstFrame,
    })
  }
  if (selection.lastFrame) {
    keyframeItems.push({
      id: 'bound:last-frame',
      kind: 'LAST_FRAME',
      tokenEn: '@LastFrame',
      tokenZh: '@尾帧',
      label: selection.lastFrame.label,
      subtitle: '尾帧图',
      previewUrl: selection.lastFrame.previewUrl,
      attached: true,
      mediaItem: selection.lastFrame,
    })
  }

  const refItems: VideoMentionOption[] = [
    ...selection.referenceImages.map((item, index): VideoMentionOption => ({
      id: `bound:image:${index}:${item.value}`,
      kind: 'IMAGE',
      tokenEn: `@Picture${index + 1}`,
      tokenZh: `@图${index + 1}`,
      label: item.label,
      subtitle: `参考图 ${index + 1} · <Picture ${index + 1}>`,
      previewUrl: item.previewUrl,
      attached: true,
      mediaItem: item,
    })),
    ...selection.referenceAudios.map((item, index): VideoMentionOption => ({
      id: `bound:audio:${index}:${item.value}`,
      kind: 'AUDIO',
      tokenEn: `@Audio${index + 1}`,
      tokenZh: `@音频${index + 1}`,
      label: item.label,
      subtitle: `参考音频 ${index + 1} · <Audio ${index + 1}>`,
      attached: true,
      mediaItem: item,
    })),
  ]

  const bound = selection.mode === VIDEO_GENERATION_MODE.KEYFRAME
    ? [...keyframeItems, ...refItems]
    : [...refItems, ...keyframeItems]

  const attachedImageValues = new Set(selection.referenceImages.map((item) => item.value))
  const attachable: VideoMentionOption[] = []

  if (shotImageItem && !attachedImageValues.has(shotImageItem.value)) {
    attachable.push({
      id: `attach:shot:${shotImageItem.value}`,
      kind: 'CHAPTER_ASSET',
      tokenEn: '@Picture+',
      tokenZh: '@图+',
      label: shotImageItem.label,
      subtitle: '当前镜头图 · 选中自动添加为参考图',
      previewUrl: shotImageItem.previewUrl,
      attached: false,
      mediaItem: shotImageItem,
    })
  }

  for (const asset of chapterAssets ?? []) {
    const assetName = asset?.fields?.displayName || asset?.displayName || '未命名资产'
    const kindLabel = ASSET_KIND_LABELS[asset?.assetKind] || '资产'
    for (const visual of asset?.visuals ?? []) {
      const previewUrl = visual?.previewUrl?.trim()
      if (!previewUrl || attachedImageValues.has(previewUrl)) continue
      const visualLabel = visual.displayName || visual.visualKind || '设定图'
      const mediaItem: VideoMediaItem = {
        value: previewUrl,
        previewUrl,
        label: `${assetName} · ${visualLabel}`,
      }
      attachable.push({
        id: `attach:asset:${asset.id}:${visual.id}`,
        kind: 'CHAPTER_ASSET',
        tokenEn: '@Picture+',
        tokenZh: '@图+',
        label: mediaItem.label,
        subtitle: `${kindLabel}设定图 · 选中自动添加为参考图`,
        previewUrl,
        attached: false,
        mediaItem,
      })
    }
  }

  return [...bound, ...attachable]
}

/** 检测光标位置前是否处于活跃的 @ 引用输入态。 */
export function findActiveMentionQuery(text: string, cursorPos: number): ActiveMentionMatch | null {
  if (cursorPos < 0 || cursorPos > text.length) return null
  const before = text.slice(0, cursorPos)
  const atIndex = before.lastIndexOf('@')
  if (atIndex < 0) return null
  if (atIndex > 0 && WORD_CHAR_BEFORE_AT_RE.test(before[atIndex - 1])) {
    return null
  }
  const query = before.slice(atIndex + 1)
  if (query.length > 24 || /\s/.test(query)) {
    return null
  }
  return { start: atIndex, end: cursorPos, query }
}

/** 按用户输入的 @ 关键词过滤候选素材。 */
export function filterVideoMentionOptions(
  options: VideoMentionOption[],
  query: string,
): VideoMentionOption[] {
  const normalized = query.trim().toLowerCase()
  if (!normalized) return options
  return options.filter((option) => {
    const haystack = [
      option.tokenEn,
      option.tokenZh,
      option.label,
      option.subtitle,
      option.kind === 'AUDIO' ? 'audio 音频 声音' : '',
      option.kind === 'FIRST_FRAME' ? 'first 首帧 开始' : '',
      option.kind === 'LAST_FRAME' ? 'last 尾帧 结束' : '',
      option.kind === 'IMAGE' ? 'picture image 图 参考图' : '',
    ]
      .join(' ')
      .toLowerCase()
    return haystack.includes(normalized)
  })
}

/** 将活跃的 @query 区间替换为最终引用标记，并智能补足尾随空格。 */
export function insertMentionToken(
  text: string,
  start: number,
  end: number,
  token: string,
): { nextText: string; nextCursor: number } {
  const before = text.slice(0, start)
  const after = text.slice(end)
  const needsSpace = after.length === 0 || !TRAILING_PUNCT_OR_SPACE_RE.test(after)
  const inserted = needsSpace ? `${token} ` : token
  return {
    nextText: `${before}${inserted}${after}`,
    nextCursor: before.length + inserted.length,
  }
}

export interface StagingTreatmentBlock {
  tag: string
  content: string
}

const STAGING_BLOCK_LINE_RE = /^【([^】]{1,20})】\s*[：:]?\s*(.*)$/

/** 解析视觉演出导演产出的【模块】单行结构；不足两段时返回空数组以按普通文本展示。 */
export function parseStagingBlocks(text?: string | null): StagingTreatmentBlock[] {
  const raw = (text ?? '').trim()
  if (!raw) return []
  const lines = raw.split(/\r?\n/).map((line) => line.trim()).filter(Boolean)
  const parsed: StagingTreatmentBlock[] = []
  for (const line of lines) {
    const match = STAGING_BLOCK_LINE_RE.exec(line)
    if (match) {
      parsed.push({ tag: match[1].trim(), content: match[2].trim() })
    } else if (parsed.length > 0) {
      parsed[parsed.length - 1].content = `${parsed[parsed.length - 1].content}\n${line}`.trim()
    } else {
      return []
    }
  }
  return parsed.length >= 2 ? parsed : []
}

/** 从导演演出方案中识别提及但尚未挂载到右侧视频面板的章节资产参考图，供用户一键关联。 */
export function findRecommendedUnattachedAssets(
  stagingText: string | null | undefined,
  mentionOptions: VideoMentionOption[],
  limit = 4,
): VideoMentionOption[] {
  const raw = (stagingText ?? '').trim()
  if (!raw || !mentionOptions.length) return []

  const blocks = parseStagingBlocks(raw)
  const refBlock = blocks.find((block) => block.tag.includes('参考') || block.tag.includes('素材'))
  const searchPrimary = refBlock?.content || raw
  const searchSecondary = raw

  const attachable = mentionOptions.filter(
    (option) => !option.attached && option.kind === 'CHAPTER_ASSET' && option.mediaItem,
  )
  if (!attachable.length) return []

  const scored: Array<{ option: VideoMentionOption; score: number; assetName: string }> = []
  for (const option of attachable) {
    const [rawAssetName = '', rawVisualName = ''] = option.label.split(' · ')
    const assetName = rawAssetName.trim()
    const visualName = rawVisualName.trim()
    if (!assetName || assetName.length < 2) continue

    const inPrimaryAsset = searchPrimary.includes(assetName)
    const inSecondaryAsset = inPrimaryAsset || searchSecondary.includes(assetName)
    if (!inSecondaryAsset) continue

    const visualHitPrimary = visualName.length >= 2 && searchPrimary.includes(visualName)
    const visualHitSecondary = visualHitPrimary || (visualName.length >= 2 && searchSecondary.includes(visualName))

    let score = 0
    if (inPrimaryAsset && visualHitPrimary) score = 4
    else if (inPrimaryAsset) score = 3
    else if (visualHitSecondary) score = 2
    else score = 1

    scored.push({ option, score, assetName })
  }

  scored.sort((left, right) => right.score - left.score)

  const picked: VideoMentionOption[] = []
  const pickedExactAssets = new Set<string>()
  const pickedFallbackAssets = new Set<string>()
  for (const entry of scored) {
    if (picked.length >= limit) break
    if (entry.score >= 4) {
      picked.push(entry.option)
      pickedExactAssets.add(entry.assetName)
      continue
    }
    if (pickedExactAssets.has(entry.assetName) || pickedFallbackAssets.has(entry.assetName)) {
      continue
    }
    picked.push(entry.option)
    pickedFallbackAssets.add(entry.assetName)
  }
  return picked
}
