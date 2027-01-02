import { describe, expect, it } from 'vitest'
import { VISUAL_THEME_GUIDES } from '@/constants/project'
import { composeImageViewPrompt, defaultVariant, mergeGeneratedImagePrompt } from './imageViewPrompt'
import { parseModularPrompt } from './visualPromptSections'
import type { AssetVariant } from './scriptChapterAssetImages'

const base: AssetVariant = {
  id: 1, stateName: '常态', description: '镜背有一圈回纹。', anchors: ['青铜镜缘'],
  clue: '瞬间惊醒。', actions: '漂在水中。', relation: '', edited: false, revision: 1,
}
const human = { ...base, id: 2, stateName: '人身', description: '身着月白长袍。', anchors: ['发带暗红'] }
const asset = { name: '陆江仙', fields: { appearanceDescription: '锈迹斑斑', overview: '前世经历' }, variants: [human, base] }
const style = '【统一画风】写实三维'
const projectTheme = '【题材风格】仙侠｜' + VISUAL_THEME_GUIDES.get('仙侠')

describe('图片视图提示词', () => {
  it('根据状态名选择常态，不依赖返回顺序', () => {
    expect(defaultVariant(asset)).toBe(base)
    expect(composeImageViewPrompt({ asset, variant: base })).toBe('【资产设定】陆江仙，镜背有一圈回纹。\n【识别特征】青铜镜缘')
  })

  it('所选形态的完整描述独立使用，其他形态、剧情与动作不会混入', () => {
    expect(composeImageViewPrompt({
      asset, variant: human, style, theme: '仙侠', instruction: '布料有织纹', framing: '全身正面',
    })).toBe([
      style, projectTheme, '【资产设定】陆江仙（人身），身着月白长袍。', '【识别特征】发带暗红',
      '【分类表现】布料有织纹', '【视图与构图】全身正面',
    ].join('\n'))
  })

  it('形态设定自带标题时，保留标题并让资产名独立成段', () => {
    const variant = { ...human, description: '【衣着】月白长袍。【体态】修长。' }
    expect(composeImageViewPrompt({ asset, variant })).toBe(
      '【资产设定】陆江仙（人身）\n【衣着】月白长袍。【体态】修长。\n【识别特征】发带暗红',
    )
  })

  it('没有形态或模板时使用用户填写的外观资料', () => {
    expect(composeImageViewPrompt({ asset: { ...asset, variants: [] } })).toBe('【资产设定】陆江仙，锈迹斑斑')
  })

  it('题材与画面媒介相互独立，支持自定义题材和空题材', () => {
    expect(composeImageViewPrompt({ asset, theme: ' 都市仙侠 ' })).toBe('【题材风格】都市仙侠\n【资产设定】陆江仙，锈迹斑斑')
    expect(composeImageViewPrompt({ asset, style, theme: '  ' })).toBe(style + '\n【资产设定】陆江仙，锈迹斑斑')
  })

  it('新图在画风下方写入题材本身的说明，保留各个器物分节', () => {
    const theme = '【题材风格】仙侠｜河底灰青古镜以沉静器形承载初醒灵识，月华微光与清浅水纹透出修真边缘的隐秘气息。'
    const shape = '【主体与器型】灰青古鉴\n【结构与比例】镜面平整，背面微隆。\n【纹饰与工艺】沿口阴刻云纹。'
    const variant = { ...base, description: theme + '\n' + shape }
    expect(composeImageViewPrompt({ asset, variant, style, theme: '仙侠' })).toBe(
      [style, projectTheme, '【资产设定】陆江仙', shape, '【识别特征】青铜镜缘'].join('\n'),
    )
    expect(projectTheme).toContain('修仙问道与江湖侠义')
    expect(projectTheme).not.toMatch(/陆江仙|古镜|月华|河底/)
    const changed = composeImageViewPrompt({ asset, variant, theme: '都市' })
    expect(changed).toMatch(/^【题材风格】都市｜.+\n/)
    expect(changed).not.toContain('初醒灵识')
    expect(composeImageViewPrompt({ asset, variant, theme: null })).not.toContain('【题材风格】')
  })

  it('AI 由器物改画人身，题材说明不随形态改变并保留全部人物分节', () => {
    const current = style + '\n【题材风格】仙侠｜镜背刻有云纹。\n【结构与比例】薄圆镜'
    const body = [
      '【身份与体态】清瘦青年', '【五官与神态】眉眼清朗', '【发型与发饰】素带束发',
      '【服饰与配饰】青灰交领袍', '【配色与材质】月白细纹', '【姿态与动作】负手而立', '【光影与构图】正面柔光',
    ].join('\n')
    const result = '【题材风格】仙侠｜素带束发，青灰交领袍袖缘织有月白细纹。\n' + body
    const merged = mergeGeneratedImagePrompt(current, result, '仙侠')
    expect(merged).toBe([style, projectTheme, body].join('\n'))
    expect(parseModularPrompt(merged).map(section => section.title)).toEqual([
      '统一画风', '题材风格', '身份与体态', '五官与神态', '发型与发饰', '服饰与配饰', '配色与材质', '姿态与动作', '光影与构图',
    ])
  })

  it('场景与人物共用题材说明，用户手写的题材行原样保存', () => {
    const prompt = '【题材风格】仙侠｜自定风格。\n【空间布局】青山环绕。'
    expect(composeImageViewPrompt({ asset, theme: '仙侠', prompt })).toBe(prompt)
    expect(mergeGeneratedImagePrompt('', prompt, '仙侠')).toBe(projectTheme + '\n【空间布局】青山环绕。')
  })

  it('自定义题材沿用模型对同名题材的概括，未设置题材时忽略模型臆造的题材', () => {
    const result = '【题材风格】海港奇幻｜融合航海文化与海洋神话，以潮汐节律和海生纹样表现魔法传统。\n【空间布局】栈桥向远海延伸'
    expect(mergeGeneratedImagePrompt('', result, '海港奇幻')).toBe(result)
    expect(mergeGeneratedImagePrompt('', result)).toBe('【空间布局】栈桥向远海延伸')
  })

  it('单图改写沿用手改的题材和媒介，移除模型重复的标题与原形态', () => {
    const current = style + '\n【题材风格】都市\n【本体】灰青铜镜'
    const result = '【统一画风】油画\n【题材风格】仙侠\n【前世】身穿白衬衣\n【题材风格】古风'
    expect(mergeGeneratedImagePrompt(current, result, '仙侠')).toBe(
      style + '\n【题材风格】都市｜' + VISUAL_THEME_GUIDES.get('都市') + '\n【前世】身穿白衬衣',
    )
  })

  it('点击 AI 改写可为没有题材的旧稿带入项目题材，不能把空正文当成成功', () => {
    const human = '【人物】灰青长袍'
    expect(mergeGeneratedImagePrompt('古镜', human, '仙侠')).toBe(projectTheme + '\n' + human)
    expect(mergeGeneratedImagePrompt('古镜', human)).toBe(human)
    expect(mergeGeneratedImagePrompt('古镜', style + '\n【题材风格】仙侠', '仙侠')).toBe('')
  })

  it('未分节的正文与题材行分开，改写人身后不会残留原形态', () => {
    expect(mergeGeneratedImagePrompt('【题材风格】仙侠\n河底的古镜', '【题材风格】仙侠\n素带束发的青年'))
      .toBe(projectTheme + '\n素带束发的青年')
  })

  it.each(['', '  已有的手稿\n\n不添加任何内容  '])('切换模板、形态或画风时保留用户原文 %j', prompt => {
    expect(composeImageViewPrompt({ asset, prompt, style, theme: '仙侠', variant: human, framing: '正面' })).toBe(prompt)
  })
})
