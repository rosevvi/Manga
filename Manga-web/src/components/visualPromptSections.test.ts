import { describe, expect, it } from 'vitest'
import {
  applyTranslatedSections,
  findDirtySectionKeys,
  formatVideoProviderPrompt,
  getVisualPromptSchema,
  parseModularPrompt,
  planPartialChineseSync,
  serializeModularPrompt,
  stripLeadingSectionTag,
  VIDEO_PROMPT_SCHEMA_KEY,
} from './visualPromptSections'

const SAMPLE_EN = [
  '[Framing & View] Official anime character design reference sheet, full-body front view.',
  '[Art Style] Exquisite Chinese xianxia CG illustration style.',
  '[Body & Proportions] Slender 7.5-head proportions, upright posture.',
  '[Face & Expression] Elegant oval face, silver-gray eyes, sheer white veil.',
  '[Hair & Headwear] Long ink-black hair with high bun and matte silver hairpin.',
  '[Costume & Accessories] Layered moon-white silk robes with silver cloud embroidery.',
  '[Palette & Materials] 60% moon white silk, 30% pale blue-gray brocade, 10% matte silver.',
  '[Pose & Action] Neutral standing A-pose with relaxed open fingers.',
  '[Background & Lighting] Pure solid seamless white background (#FFFFFF), flat studio lighting.',
].join('\n')

const SAMPLE_ZH = [
  '【视图与构图】官方动漫角色设定参考图，全身正面视图。',
  '【画风与渲染】精致中国仙侠CG插画风格。',
  '【身份与身材】7.5头身纤细高挑比例，身姿挺拔。',
  '【样貌与神态】优雅鹅蛋脸，淡银灰瞳色，半透明银白面纱。',
  '【发型与发饰】墨黑色长发挽高云髻，配哑光银簪。',
  '【服饰与配饰】层叠月白色丝绸长袍，绣银线云纹。',
  '【配色与材质】主色月白丝绸60%，次色淡蓝灰30%，点缀哑光银10%。',
  '【姿势与动作】标准中性A字站姿，手指自然张开。',
  '【背景与打光】纯白无缝背景（#FFFFFF），棚拍平光无影。',
].join('\n')

describe('visualPromptSections', () => {
  it('parses and round-trips English and Chinese modular prompts across visual kinds', () => {
    const parsedEn = parseModularPrompt(SAMPLE_EN, 'FRONT')
    expect(parsedEn.structured).toBe(true)
    expect(parsedEn.values.hair).toBe('Long ink-black hair with high bun and matte silver hairpin.')
    expect(parsedEn.values.lighting).toContain('#FFFFFF')
    expect(serializeModularPrompt(parsedEn.values, 'FRONT', 'EN')).toBe(SAMPLE_EN)

    const parsedZh = parseModularPrompt(SAMPLE_ZH, 'FRONT')
    expect(parsedZh.structured).toBe(true)
    expect(parsedZh.values.face).toContain('鹅蛋脸')
    expect(serializeModularPrompt(parsedZh.values, 'FRONT', 'ZH')).toBe(SAMPLE_ZH)
  })

  it('recognizes legacy plain-text prompts as non-structured without dropping text', () => {
    const legacy = '官方动画角色正面设定图，纯白无影底（#FFFFFF），身着青灰长袍。'
    const parsed = parseModularPrompt(legacy, 'FRONT')
    expect(parsed.structured).toBe(false)
    expect(parsed.empty).toBe(false)
  })

  it('plans partial Chinese-to-English sync translating only edited sections', () => {
    const editedZh = SAMPLE_ZH.replace(
      '【发型与发饰】墨黑色长发挽高云髻，配哑光银簪。',
      '【发型与发饰】雪白色齐腰长发披散，额间佩戴青玉抹额。',
    )

    expect(findDirtySectionKeys(SAMPLE_ZH, editedZh, 'FRONT')).toEqual(['hair'])

    const plan = planPartialChineseSync(SAMPLE_EN, SAMPLE_ZH, editedZh, 'FRONT')
    expect(plan.canPartialSync).toBe(true)
    expect(plan.dirtyKeys).toEqual(['hair'])
    expect(plan.toTranslate).toEqual([
      { key: 'hair', zhText: '雪白色齐腰长发披散，额间佩戴青玉抹额。' },
    ])

    const nextEn = applyTranslatedSections(
      plan.enParsed.values,
      plan.dirtyKeys,
      { hair: 'Snow-white waist-length loose hair with a pale jade forehead band.' },
      'FRONT',
    )
    expect(nextEn).toContain('[Hair & Headwear] Snow-white waist-length loose hair with a pale jade forehead band.')
    expect(nextEn).toContain('[Background & Lighting] Pure solid seamless white background (#FFFFFF), flat studio lighting.')
    expect(nextEn).toContain('[Face & Expression] Elegant oval face, silver-gray eyes, sheer white veil.')
  })

  it('clears English section locally without LLM call when a Chinese section is emptied', () => {
    const clearedZh = SAMPLE_ZH.replace('【配色与材质】主色月白丝绸60%，次色淡蓝灰30%，点缀哑光银10%。\n', '')
    const plan = planPartialChineseSync(SAMPLE_EN, SAMPLE_ZH, clearedZh, 'FRONT')
    expect(plan.canPartialSync).toBe(true)
    expect(plan.dirtyKeys).toEqual(['palette'])
    expect(plan.toTranslate).toEqual([])

    const nextEn = applyTranslatedSections(plan.enParsed.values, plan.dirtyKeys, {}, 'FRONT')
    expect(nextEn).not.toContain('[Palette & Materials]')
    expect(nextEn).toContain('[Costume & Accessories]')
  })

  it('provides tailored schemas for BACK, EXPRESSIONS, SCENE_DESIGN, and PROP_DESIGN', () => {
    expect(getVisualPromptSchema('BACK').map((s) => s.key)).not.toContain('face')
    expect(getVisualPromptSchema('EXPRESSIONS').map((s) => s.key)).toContain('expressions')
    expect(getVisualPromptSchema('SCENE_DESIGN').map((s) => s.key)).toContain('space')
    expect(getVisualPromptSchema('PROP_DESIGN').map((s) => s.key)).toContain('form')
  })

  it('strips accidental leading section tags returned by partial snippet translation', () => {
    expect(stripLeadingSectionTag('[Hair & Headwear] Silver-white waist-length hair.')).toBe(
      'Silver-white waist-length hair.',
    )
    expect(stripLeadingSectionTag('【发型与发饰】雪白长发')).toBe('雪白长发')

    const parsed = parseModularPrompt(SAMPLE_EN, 'FRONT')
    const merged = applyTranslatedSections(
      parsed.values,
      ['hair'],
      { hair: '[Hair & Headwear] Silver-white waist-length hair.' },
      'FRONT',
    )
    expect(merged).toContain('[Hair & Headwear] Silver-white waist-length hair.')
    expect(merged).not.toContain('[Hair & Headwear] [Hair & Headwear]')
  })

  it('supports 9-module VIDEO_PROMPT parsing, partial sync, and provider compilation', () => {
    const videoEn = [
      '[Visual Style & Tone] Modern 2D Chinese xianxia anime, dark moody grading.',
      '[Camera & Cinematography] Locked-off close-up pushing smoothly from @FirstFrame to @LastFrame.',
      '[Scene & Environment] Ink-black void filled with shimmering golden seal runes.',
      '[Subject & Appearance] Character @Picture1 gripping the cracked mirror @Picture2.',
      '[Action & Choreography] 0-3s runes ignite; 3-8s darkness shatters like mirror glass.',
      '[Expression & Gaze] Cold narrowed eyes locked forward without blinking.',
      '[Lighting & VFX] Blinding white fissure light, zero subtitles, zero watermarks.',
      '[Audio & SFX] Deep arcane hum layered with @Audio1 and shattering glass.',
      '[Dialogue & Voice] Cold female Mandarin voiceover: "将《太阴吐纳练气诀》交出。"',
    ].join('\n')

    const videoZh = [
      '【画风与质感】新国风2D厚涂仙侠动画，暗黑悬疑色调。',
      '【镜头与运镜】固定特写，由@首帧平滑推入@尾帧。',
      '【场景与空间】墨黑虚空浮现密密麻麻的金色符文。',
      '【主体与外观】@图1角色紧握@图2古铜镜。',
      '【秒级动作编排】0-3秒符文迸发；3-8秒黑暗如镜面碎裂。',
      '【神态与微表情】眼神冰冷微眯，目光死死锁定前方。',
      '【光影与特效】刺眼白光撕裂黑暗，无字幕无水印。',
      '【环境音与音效】低沉符文嗡鸣叠加@音频1与玻璃碎裂声。',
      '【对白与声线】冰冷古风女声画外音：“将《太阴吐纳练气诀》交出。”',
    ].join('\n')

    expect(getVisualPromptSchema(VIDEO_PROMPT_SCHEMA_KEY)).toHaveLength(9)
    const parsedEn = parseModularPrompt(videoEn, VIDEO_PROMPT_SCHEMA_KEY)
    expect(parsedEn.structured).toBe(true)
    expect(serializeModularPrompt(parsedEn.values, VIDEO_PROMPT_SCHEMA_KEY, 'EN')).toBe(videoEn)

    const editedZh = videoZh.replace(
      '【秒级动作编排】0-3秒符文迸发；3-8秒黑暗如镜面碎裂。',
      '【秒级动作编排】0-2秒白光骤亮；2-8秒漫天金符炸裂并伴随镜面崩塌。',
    )
    const plan = planPartialChineseSync(videoEn, videoZh, editedZh, VIDEO_PROMPT_SCHEMA_KEY)
    expect(plan.canPartialSync).toBe(true)
    expect(plan.dirtyKeys).toEqual(['action'])
    expect(plan.toTranslate).toHaveLength(1)

    const compiledEn = formatVideoProviderPrompt(videoEn, 'EN')
    expect(compiledEn).not.toContain('[Visual Style & Tone]')
    expect(compiledEn).not.toContain('@Picture1')
    expect(compiledEn).toContain('from the starting frame to the ending frame.')
    expect(compiledEn).toContain('Character <Picture 1> gripping the cracked mirror <Picture 2>.')
    expect(compiledEn).toContain('layered with <Audio 1>')
    expect(compiledEn).toContain('"将《太阴吐纳练气诀》交出。"')

    const compiledZh = formatVideoProviderPrompt(videoZh, 'ZH')
    expect(compiledZh).not.toContain('【画风与质感】')
    expect(compiledZh).not.toContain('@图1')
    expect(compiledZh).not.toContain('@音频1')
    expect(compiledZh).not.toContain('@首帧')
    expect(compiledZh).not.toContain('@尾帧')
    expect(compiledZh).toContain('由首帧画面平滑推入尾帧画面。')
    expect(compiledZh).toContain('<Picture 1>角色紧握<Picture 2>古铜镜。')
    expect(compiledZh).toContain('叠加<Audio 1>与玻璃碎裂声。')
    expect(compiledZh).toContain('“将《太阴吐纳练气诀》交出。”')
  })
})
