import { describe, expect, it } from 'vitest'
import { isLikelyChinesePrompt } from './useBilingualPrompt'

describe('isLikelyChinesePrompt', () => {
  it('identifies pure English image prompts as non-Chinese', () => {
    expect(
      isLikelyChinesePrompt(
        'Official anime character design reference sheet, full-body front view, pure solid seamless white background (#FFFFFF).',
      ),
    ).toBe(false)
  })

  it('identifies Chinese prompts and legacy mixed-Chinese prompts accurately', () => {
    expect(isLikelyChinesePrompt('官方动画角色正面全身设定图，纯白无影底（#FFFFFF）。')).toBe(true)
    expect(isLikelyChinesePrompt('古风青铜镜三视图，纯白底 #FFFFFF，无人物手部')).toBe(true)
  })

  it('returns false for empty or whitespace-only text', () => {
    expect(isLikelyChinesePrompt('')).toBe(false)
    expect(isLikelyChinesePrompt('   \n\t  ')).toBe(false)
  })
})
