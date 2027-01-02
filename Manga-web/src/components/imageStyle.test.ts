import { describe, expect, it } from 'vitest'
import { splitImageStyle, withImageStyle, confirmedSamples, slotFor, styleMatch, referencePrompt, withoutReferencePrompt } from './imageStyle'

describe('image style editing', () => {
  const header = '【统一画风】细线薄涂。避免：写实摄影'
  const body = '【分类表现】湖面留白。\n【构图与视角】远景。'

  it('keeps the project line separate and applies it exactly once', () => {
    const full = withImageStyle(header, body)
    expect(splitImageStyle(full)).toEqual({ header, body })
    expect(withImageStyle(header, full)).toBe(full)
  })

  it('preserves manual text and never submits just a style for an empty body', () => {
    expect(splitImageStyle('近景\n画风不变')).toEqual({ header: '', body: '近景\n画风不变' })
    expect(withImageStyle(header, '')).toBe('')
    expect(withImageStyle('', body)).toBe(body)
  })

  it('only recommends the confirmed edition and distinguishes fusion from character sheets', () => {
    const samples = { FUSION: { visualId: 5, artifactId: 14, name: '湖岸' } }
    const edition = { version: 1, createdAt: '', header, confirmed: true, samples }
    const board = { editions: [edition], changed: false, previews: {} }
    expect(slotFor('CHARACTER', 'CONTEXT')).toBe('FUSION')
    expect(slotFor('CHARACTER', 'FRONT')).toBe('CHARACTER')
    expect(confirmedSamples(board)).toEqual(samples)
    const shared = { ...board, editions: [{ ...edition, version: 2 }, edition] }
    expect(styleMatch(shared, withImageStyle(header, body))).toBe('提示词匹配当前画风')
    expect(confirmedSamples({ ...board, changed: true })).toEqual({})
    const next = { ...board, editions: [{ ...edition, version: 2, confirmed: false, header: '新画风' }, edition] }
    expect(confirmedSamples(next)).toEqual({})
    expect(styleMatch(next, withImageStyle(header, body))).toContain('旧画风')
  })

  it('numbers only the selected references and separates the managed line from handwritten text', () => {
    const original = header + '\n' + body + '\n\n参考 @图片1 的发型。  '
    const uses = referencePrompt(['SUBJECT', 'WORLD_ENV', 'STYLE_ANCHOR'])
    expect(uses).toMatch(/^【参考图用途】@图片1（主体一致）.*相容特征.*@图片2（场景联动）.*背景空间.*@图片3（画风锚点）.*渲染质感/)
    expect(withoutReferencePrompt(original + '\n' + uses)).toBe(original)
    expect(withoutReferencePrompt(original)).toBe(original)
    expect(withoutReferencePrompt(original + '\n【参考图用途】手写说明')).toBe(original + '\n【参考图用途】手写说明')
    expect(referencePrompt(['STYLE_ANCHOR'])).toMatch(/^【参考图用途】@图片1（画风锚点）/)
    expect(referencePrompt([])).toBe('')
  })
})
