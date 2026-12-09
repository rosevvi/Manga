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

  it('keeps English 9-module video prompts with verbatim Chinese dialogue classified as English', () => {
    const videoPromptEn = [
      '[Visual Style & Tone] Modern 2D Chinese xianxia anime, dark suspense film grading.',
      '[Camera & Cinematography] Locked-off extreme close-up with micro-shiver tension.',
      '[Scene & Environment] Boundless ink-black darkness fractured by floating golden seal runes.',
      '[Subject & Appearance] Swirling golden arcane calligraphy filling the dark void.',
      '[Action & Choreography] 0-2s blinding white beam erupts; 2-5s runes cascade; 5-8s darkness shatters like glass.',
      '[Expression & Gaze] Cold eerie stillness vibrating with oppressive spiritual pressure.',
      '[Lighting & VFX] High-contrast cold white key light and warm gold rune glow, zero subtitles, zero watermarks.',
      '[Audio & SFX] Deep resonant seal hum followed by crisp glass-shattering echoes.',
      '[Dialogue & Voice] Cold intimidating female voiceover in Mandarin Chinese: "将《太阴吐纳练气诀》与《月华纪要秘旨》交出，我等可以只废去你修为。"',
    ].join('\n')
    expect(isLikelyChinesePrompt(videoPromptEn)).toBe(false)
  })
})
