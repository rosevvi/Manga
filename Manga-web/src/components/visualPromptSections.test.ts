import { describe, expect, it } from 'vitest'
import {
  applyTranslatedSections,
  findDirtySectionKeys,
  getVisualPromptSchema,
  parseModularPrompt,
  planPartialChineseSync,
  serializeModularPrompt,
  stripLeadingSectionTag,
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
})
