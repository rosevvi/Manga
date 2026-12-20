import { describe, expect, it } from 'vitest'
import { shouldCollapseAssetDetail } from './ChapterAssetCatalog'

describe('shouldCollapseAssetDetail', () => {
  it('keeps short single-line values expanded without toggle', () => {
    expect(shouldCollapseAssetDetail('')).toBe(false)
    expect(shouldCollapseAssetDetail(null)).toBe(false)
    expect(shouldCollapseAssetDetail('青年（约22岁）')).toBe(false)
    expect(shouldCollapseAssetDetail('现代青年转生为河底古铜镜器灵，性情沉稳冷静。')).toBe(false)
  })

  it('collapses long or multi-line asset descriptions', () => {
    expect(shouldCollapseAssetDetail('一'.repeat(57))).toBe(true)
    expect(shouldCollapseAssetDetail('【人形/神魂形象】清瘦青年\n【本体/特殊形态】古铜圆镜')).toBe(true)
  })
})
