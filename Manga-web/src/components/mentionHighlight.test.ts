import { describe, expect, it } from 'vitest'
import {
  buildAttachedMentionMap,
  extractReferencedTokens,
  normalizeReferenceTokenKey,
  referenceTokenBadgeClass,
  referenceTokenOverlayMarkClass,
} from './mentionHighlight'
import type { VideoMentionOption } from './videoPromptHelpers'

const SAMPLE_OPTIONS: VideoMentionOption[] = [
  {
    id: 'bound:first-frame',
    kind: 'FIRST_FRAME',
    tokenEn: '@FirstFrame',
    tokenZh: '@首帧',
    label: '河底夜景首帧',
    subtitle: '首帧',
    attached: true,
  },
  {
    id: 'bound:image:1',
    kind: 'IMAGE',
    tokenEn: '@Picture1',
    tokenZh: '@图1',
    label: '陆江仙 · 正面',
    subtitle: '参考图 1',
    attached: true,
  },
  {
    id: 'bound:audio:1',
    kind: 'AUDIO',
    tokenEn: '@Audio1',
    tokenZh: '@音频1',
    label: '水下空灵声.mp3',
    subtitle: '参考音频 1',
    attached: true,
  },
  {
    id: 'attach:asset:2',
    kind: 'CHAPTER_ASSET',
    tokenEn: '@Picture+',
    tokenZh: '@图+',
    label: '小河 · 场景设定图',
    subtitle: '未挂载',
    attached: false,
  },
]

describe('mentionHighlight helpers', () => {
  it('normalizes Chinese, English, and compiled reference tokens to matching keys', () => {
    expect(normalizeReferenceTokenKey('@图1')).toEqual({ key: 'image:1', category: 'IMAGE' })
    expect(normalizeReferenceTokenKey('@Picture 1')).toEqual({ key: 'image:1', category: 'IMAGE' })
    expect(normalizeReferenceTokenKey('<Picture 1>')).toEqual({ key: 'image:1', category: 'IMAGE' })
    expect(normalizeReferenceTokenKey('@音频2')).toEqual({ key: 'audio:2', category: 'AUDIO' })
    expect(normalizeReferenceTokenKey('<Audio 2>')).toEqual({ key: 'audio:2', category: 'AUDIO' })
    expect(normalizeReferenceTokenKey('@首帧')).toEqual({ key: 'frame:first', category: 'KEYFRAME' })
    expect(normalizeReferenceTokenKey('@LastFrame')).toEqual({ key: 'frame:last', category: 'KEYFRAME' })
    expect(normalizeReferenceTokenKey('普通文本')).toBeNull()
  })

  it('extracts deduplicated referenced tokens with attached labels and unbound warnings', () => {
    const map = buildAttachedMentionMap(SAMPLE_OPTIONS)
    expect(map.has('image:1')).toBe(true)
    expect(map.has('audio:1')).toBe(true)
    expect(map.has('frame:first')).toBe(true)

    const text = '由@首帧切入，@图1陆江仙神魂现身，重复提及<Picture 1>与@音频1，并误写未挂载的@图3。'
    const refs = extractReferencedTokens(text, SAMPLE_OPTIONS)
    expect(refs).toEqual([
      { raw: '@首帧', category: 'KEYFRAME', attached: true, label: '河底夜景首帧' },
      { raw: '@图1', category: 'IMAGE', attached: true, label: '陆江仙 · 正面' },
      { raw: '@音频1', category: 'AUDIO', attached: true, label: '水下空灵声.mp3' },
      { raw: '@图3', category: 'IMAGE', attached: false, label: undefined },
    ])
  })

  it('uses distinct semantic colors and keeps overlay marks layout-neutral for caret alignment', () => {
    expect(referenceTokenBadgeClass('IMAGE', true)).toContain('sky-')
    expect(referenceTokenBadgeClass('AUDIO', true)).toContain('violet-')
    expect(referenceTokenBadgeClass('KEYFRAME', true)).toContain('emerald-')
    expect(referenceTokenBadgeClass('IMAGE', false)).toContain('amber-')

    // 编辑态镜像层 mark 绝对不能包含水平 padding/margin/border，否则会导致光标偏移
    for (const [cat, attached] of [
      ['IMAGE', true],
      ['AUDIO', true],
      ['KEYFRAME', true],
      ['IMAGE', false],
    ] as const) {
      const cls = referenceTokenOverlayMarkClass(cat, attached)
      expect(cls).not.toMatch(/\b(px-|mx-|border-)/)
    }
  })
})
