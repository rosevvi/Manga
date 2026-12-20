import type { ReactNode } from 'react'
import { cn } from '@/lib/utils'
import type { VideoMentionOption } from './videoPromptHelpers'

/** 匹配提示词与导演方案中所有参考素材引用（@图N/@PictureN/@音频N/@AudioN/@首帧/@尾帧 及编译后的 <Picture N>/<Audio N>）。 */
export const REFERENCE_TOKEN_SPLIT_RE =
  /(<(?:Picture|Audio)\s+\d+>|@(?:Picture\s*\d+|Audio\s*\d+|FirstFrame|LastFrame|图\s*\d+|音频\s*\d+|首帧|尾帧))/gi

export type MentionTokenCategory = 'IMAGE' | 'AUDIO' | 'KEYFRAME'

export interface ResolvedReferenceToken {
  raw: string
  category: MentionTokenCategory
  /** 是否已在当前右侧视频面板中实际关联。 */
  attached: boolean
  /** 关联到的具体资产/素材名称（如「陆江仙 · 正面」）。 */
  label?: string
}

/** 将不同写法的引用标记归一化为可比对键（如 @图 1 / @Picture1 / <Picture 1> -> image:1）。 */
export function normalizeReferenceTokenKey(token: string): { key: string; category: MentionTokenCategory } | null {
  const trimmed = token.trim()
  const imageMatch = /^(?:@(?:Picture|图)|<Picture)\s*(\d+)>?$/i.exec(trimmed)
  if (imageMatch) {
    return { key: `image:${Number(imageMatch[1])}`, category: 'IMAGE' }
  }
  const audioMatch = /^(?:@(?:Audio|音频)|<Audio)\s*(\d+)>?$/i.exec(trimmed)
  if (audioMatch) {
    return { key: `audio:${Number(audioMatch[1])}`, category: 'AUDIO' }
  }
  if (/^@(?:FirstFrame|首帧)$/i.test(trimmed)) {
    return { key: 'frame:first', category: 'KEYFRAME' }
  }
  if (/^@(?:LastFrame|尾帧)$/i.test(trimmed)) {
    return { key: 'frame:last', category: 'KEYFRAME' }
  }
  return null
}

/** 构建已关联素材的归一化索引表，供只读渲染与编辑态高亮共用。 */
export function buildAttachedMentionMap(
  mentionOptions?: VideoMentionOption[],
): Map<string, VideoMentionOption> {
  const map = new Map<string, VideoMentionOption>()
  if (!mentionOptions?.length) return map
  for (const option of mentionOptions) {
    if (!option.attached) continue
    const enKey = normalizeReferenceTokenKey(option.tokenEn)
    if (enKey) map.set(enKey.key, option)
    const zhKey = normalizeReferenceTokenKey(option.tokenZh)
    if (zhKey) map.set(zhKey.key, option)
  }
  return map
}

/** 解析单个引用标记的类别、关联状态及对应素材名。 */
export function resolveReferenceToken(
  token: string,
  attachedMap: Map<string, VideoMentionOption>,
): ResolvedReferenceToken | null {
  const normalized = normalizeReferenceTokenKey(token)
  if (!normalized) return null
  const matched = attachedMap.get(normalized.key)
  return {
    raw: token,
    category: normalized.category,
    attached: Boolean(matched),
    label: matched?.label,
  }
}

/** 提取文本中出现过的所有唯一引用标记（保持首次出现顺序），供编辑框下方实时展示关联映射。 */
export function extractReferencedTokens(
  text: string,
  mentionOptions?: VideoMentionOption[],
): ResolvedReferenceToken[] {
  if (!text) return []
  const attachedMap = buildAttachedMentionMap(mentionOptions)
  const parts = text.split(REFERENCE_TOKEN_SPLIT_RE)
  const seen = new Set<string>()
  const result: ResolvedReferenceToken[] = []
  for (let i = 1; i < parts.length; i += 2) {
    const raw = parts[i]
    const normalized = normalizeReferenceTokenKey(raw)
    if (!normalized || seen.has(normalized.key)) continue
    seen.add(normalized.key)
    const resolved = resolveReferenceToken(raw, attachedMap)
    if (resolved) result.push(resolved)
  }
  return result
}

/** 返回只读胶囊和素材标签条使用的按类别着色样式。 */
export function referenceTokenBadgeClass(category: MentionTokenCategory, attached: boolean): string {
  if (!attached) {
    return 'border-amber-400/40 bg-amber-500/15 text-amber-200'
  }
  switch (category) {
    case 'IMAGE':
      return 'border-sky-400/40 bg-sky-500/15 text-sky-200'
    case 'AUDIO':
      return 'border-violet-400/40 bg-violet-500/15 text-violet-200'
    case 'KEYFRAME':
      return 'border-emerald-400/40 bg-emerald-500/15 text-emerald-200'
  }
}

/**
 * 返回编辑态镜像背景层 <mark> 样式：
 * 严格禁止添加任何水平 padding/margin/border 或改变字重，仅用背景色 + 0 占位 box-shadow，
 * 确保与透明前景 <textarea> 的字符宽度与折行位置 100% 像素对齐。
 */
export function referenceTokenOverlayMarkClass(category: MentionTokenCategory, attached: boolean): string {
  if (!attached) {
    return 'rounded-[3px] bg-amber-500/20 text-amber-200 shadow-[0_0_0_1px_rgba(251,191,36,0.38)]'
  }
  switch (category) {
    case 'IMAGE':
      return 'rounded-[3px] bg-sky-500/22 text-sky-200 shadow-[0_0_0_1px_rgba(56,189,248,0.42)]'
    case 'AUDIO':
      return 'rounded-[3px] bg-violet-500/22 text-violet-200 shadow-[0_0_0_1px_rgba(167,139,250,0.42)]'
    case 'KEYFRAME':
      return 'rounded-[3px] bg-emerald-500/22 text-emerald-200 shadow-[0_0_0_1px_rgba(52,211,153,0.42)]'
  }
}

/** 在只读文本中渲染彩色 @资产 / <Picture N> 高亮胶囊，已关联时可选内联展示素材名称。 */
export function renderHighlightedMentions(
  text: string,
  mentionOptions?: VideoMentionOption[],
  options?: { showInlineLabel?: boolean },
): ReactNode {
  if (!text) return text
  const parts = text.split(REFERENCE_TOKEN_SPLIT_RE)
  if (parts.length <= 1) return text
  const attachedMap = buildAttachedMentionMap(mentionOptions)
  const showInlineLabel = options?.showInlineLabel ?? true

  return parts.map((part, index) => {
    if (index % 2 !== 1) return part
    const resolved = resolveReferenceToken(part, attachedMap)
    if (!resolved) return part
    const tooltip = resolved.attached && resolved.label
      ? `已关联：${resolved.label}`
      : '右侧视频面板尚未挂载此参考素材'
    return (
      <span
        key={`${part}-${index}`}
        title={tooltip}
        className={cn(
          'mx-0.5 inline-flex max-w-full items-center gap-1 rounded border px-1.5 py-px align-baseline text-[11px] leading-tight',
          referenceTokenBadgeClass(resolved.category, resolved.attached),
        )}
      >
        <span className="shrink-0 font-mono font-medium">{part}</span>
        {showInlineLabel && resolved.attached && resolved.label && (
          <span className="max-w-[130px] truncate text-[10px] opacity-80">{resolved.label}</span>
        )}
      </span>
    )
  })
}

/** 编辑态镜像背景层纯文本高亮渲染（字符宽度严格等于原文本，保证光标不偏移）。 */
export function renderOverlayHighlightedText(
  text: string,
  mentionOptions?: VideoMentionOption[],
): ReactNode {
  const attachedMap = buildAttachedMentionMap(mentionOptions)
  const parts = text.split(REFERENCE_TOKEN_SPLIT_RE)
  const rendered = parts.map((part, index) => {
    if (index % 2 !== 1) return part
    const resolved = resolveReferenceToken(part, attachedMap)
    if (!resolved) return part
    return (
      <mark
        key={`${part}-${index}`}
        className={referenceTokenOverlayMarkClass(resolved.category, resolved.attached)}
      >
        {part}
      </mark>
    )
  })
  // 末尾以换行符结束时补一个空格占位，保证背景层与 textarea 滚动高度完全一致
  return text.endsWith('\n') ? [...rendered, ' '] : rendered
}
