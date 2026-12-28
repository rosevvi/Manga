import { describe, expect, it } from 'vitest'
import { composeImageViewPrompt, defaultVariant, readImageRequest, writeImageRequest } from './imageViewPrompt'
import type { AssetVariant } from './scriptChapterAssetImages'

const base: AssetVariant = {
  id: 1, stateName: '常态', description: '镜背有一圈回纹。', anchors: ['青铜镜缘'],
  clue: '瞬间惊醒。', actions: '漂在水中。', relation: '', edited: false, revision: 1,
}
const human = { ...base, id: 2, stateName: '人身', description: '身着月白长袍。', anchors: ['发带暗红'] }
const asset = { name: '陆江仙', fields: { appearanceDescription: '锈迹斑斑', overview: '前世经历' }, variants: [human, base] }
const style = '【统一画风】写实三维'

describe('图片视图提示词', () => {
  it('根据状态名选择常态，不依赖返回顺序', () => {
    expect(defaultVariant(asset)).toBe(base)
    expect(composeImageViewPrompt({ asset, variant: base })).toBe('【资产设定】陆江仙，镜背有一圈回纹。\n【识别特征】青铜镜缘')
  })

  it('所选形态的完整描述独立使用，其他形态、剧情与动作不会混入', () => {
    expect(composeImageViewPrompt({
      asset, variant: human, style, instruction: '布料有织纹', framing: '全身正面', request: '衣摆自然垂落',
    })).toBe([
      style, '【资产设定】陆江仙（人身），身着月白长袍。', '【识别特征】发带暗红',
      '【分类表现】布料有织纹', '【视图与构图】全身正面', '【补充要求】衣摆自然垂落',
    ].join('\n'))
  })

  it('没有形态或模板时使用用户填写的外观资料', () => {
    expect(composeImageViewPrompt({ asset: { ...asset, variants: [] } })).toBe('【资产设定】陆江仙，锈迹斑斑')
  })

  it.each(['', '  已有的手稿\n\n不添加任何内容  '])('切换模板、形态或画风时保留用户原文 %j', prompt => {
    expect(composeImageViewPrompt({ asset, prompt, style, variant: human, framing: '正面', request: '旧补充' })).toBe(prompt)
  })

  it('补充要求只修改对应行，不改写其他段落和用户格式', () => {
    const source = '主角\n\n  逆光  '
    const original = writeImageRequest(source, '旧要求') + '\n后景'
    const updated = writeImageRequest(original, '保留 $& 符号')
    expect(updated).toBe(source + '\n【补充要求】保留 $& 符号\n后景')
    expect(readImageRequest(updated)).toBe('保留 $& 符号')
    expect(writeImageRequest(updated, '')).not.toContain('【补充要求】')
  })
})
