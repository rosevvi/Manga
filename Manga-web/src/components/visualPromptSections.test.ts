import { describe, expect, it } from 'vitest'
import {
  getVisualPromptSchema,
  parseModularPrompt,
  serializeModularPrompt,
} from './visualPromptSections'

const SAMPLE_ZH = [
  '【统一画风】水彩薄涂。',
  '【视图与构图】官方动漫角色设定参考图，全身正面视图。',
  '【分类表现】衣褶明暗简练。',
  '【身份与身材】7.5头身纤细高挑比例，身姿挺拔。',
  '【样貌与神态】优雅鹅蛋脸，淡银灰瞳色，半透明银白面纱。',
  '【发型与发饰】墨黑色长发挽高云髻，配哑光银簪。',
  '【服饰与配饰】层叠月白色丝绸长袍，绣银线云纹。',
  '【配色与材质】主色月白丝绸60%，次色淡蓝灰30%，点缀哑光银10%。',
  '【姿势与动作】标准中性A字站姿，手指自然张开。',
  '【背景与打光】纯白无缝背景（#FFFFFF），棚拍平光无影。',
].join('\n')

describe('visualPromptSections', () => {
  it('round-trips Chinese image prompt modules', () => {
    const parsedZh = parseModularPrompt(SAMPLE_ZH, 'FRONT')
    expect(parsedZh.structured).toBe(true)
    expect(parsedZh.values.face).toContain('鹅蛋脸')
    expect(serializeModularPrompt(parsedZh.values, 'FRONT')).toBe(SAMPLE_ZH)
  })

  it('recognizes legacy plain-text prompts as non-structured without dropping text', () => {
    const legacy = '官方动画角色正面设定图，纯白无影底（#FFFFFF），身着青灰长袍。'
    const parsed = parseModularPrompt(legacy, 'FRONT')
    expect(parsed.structured).toBe(false)
    expect(parsed.empty).toBe(false)
  })

  it('edits a single module without changing the other instructions', () => {
    const { values } = parseModularPrompt(SAMPLE_ZH, 'FRONT')
    values.hair = '雪白长发'
    expect(serializeModularPrompt(values, 'FRONT')).toBe(SAMPLE_ZH.replace(/【发型与发饰】.*/, '【发型与发饰】雪白长发'))
  })

  it('omits empty modules after editing', () => {
    const { values } = parseModularPrompt(SAMPLE_ZH, 'FRONT')
    values.palette = ''
    expect(serializeModularPrompt(values, 'FRONT')).not.toContain('【配色与材质】')
  })

  it('provides tailored schemas for BACK, EXPRESSIONS, SCENE_DESIGN, and PROP_DESIGN', () => {
    expect(getVisualPromptSchema('BACK').map((s) => s.key)).not.toContain('face')
    expect(getVisualPromptSchema('EXPRESSIONS').map((s) => s.key)).toContain('expressions')
    expect(getVisualPromptSchema('SCENE_DESIGN').map((s) => s.key)).toContain('space')
    expect(getVisualPromptSchema('PROP_DESIGN').map((s) => s.key)).toContain('form')
  })

  it('retains custom Chinese labels in the submission', () => {
    const { values, extras } = parseModularPrompt(SAMPLE_ZH + '\n【外观补充】镜缘有裂痕。', 'FRONT')
    expect(serializeModularPrompt(values, 'FRONT', extras)).toContain('【外观补充】镜缘有裂痕。')
  })

  it('keeps free-form leading lines in raw mode when tagged sections follow', () => {
    expect(parseModularPrompt('保留这一行。\n' + SAMPLE_ZH, 'FRONT').structured).toBe(false)
  })
})
