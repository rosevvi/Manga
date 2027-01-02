import { describe, expect, it } from 'vitest'
import { parseModularPrompt, serializeModularPrompt } from './visualPromptSections'

describe('按提示词实际标题分段', () => {
  it('拆出资产设定中的行内标题，修改一段不改变其他文字和标点', () => {
    const text = '【资产设定】梦中女子，【体态与轮廓】身形修长。【雾气】轻薄\r\n【识别特征】  浅色  '
    const sections = parseModularPrompt(text)
    expect(sections.map(item => item.title)).toEqual(['资产设定', '体态与轮廓', '雾气', '识别特征'])
    expect(sections[0].value).toBe('梦中女子')
    sections[1].value = '身形模糊。'
    expect(serializeModularPrompt(sections)).toBe(text.replace('修长', '模糊'))
  })

  it('保留前言、重名、空标题段及跨行正文', () => {
    const original = '开场\n【光线】薄雾\n  清晨\n【材质】【光线】逆光'
    const sections = parseModularPrompt(original)
    expect(sections.map(s => s.title)).toEqual(['', '光线', '材质', '光线'])
    expect(serializeModularPrompt(sections)).toEqual(original)
  })

  it('没有标题就只显示正文，空输入不创建预设段', () => {
    expect(parseModularPrompt('')).toEqual([])
    const sections = parseModularPrompt('  湖畔\n\n')
    expect(sections).toHaveLength(1)
    sections.push({ separator: '\n', title: '水纹', value: '波光粼粼' })
    expect(serializeModularPrompt(sections)).toBe('  湖畔\n\n\n【水纹】波光粼粼')
  })
})
