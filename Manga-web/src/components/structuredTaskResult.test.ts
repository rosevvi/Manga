import { describe, expect, it } from 'vitest'
import { creativeTaskName } from './creativeTaskEvents'
import {
  formatRunDuration,
  parseAssetConceptResult,
  parseModularTextBlocks,
  parseWorldVisualBibleResult,
  splitInlineSubBlocks,
} from './structuredTaskResult'

describe('structuredTaskResult helpers', () => {
  it('parses dual-form character asset concept JSON, strips empty fields, and splits sub-blocks', () => {
    const raw = JSON.stringify({
      displayName: '陆江仙',
      overview: '主角陆江仙，魂穿为古镜器灵。',
      roleLabel: '主角 / 镜灵',
      identityDescription: '原为现代青年，如今寄身于灰青古镜。',
      ageGroup: '青年（约25岁）',
      appearanceDescription: '【人形/神魂形象】半透明青灰色短发青年。【本体/特殊形态】掌心大小的灰青圆镜。',
      costumeDescription: '灰白都市便装轮廓。',
      locationDescription: '',
      environmentDescription: '',
      lightingDescription: '',
      materialDescription: '',
    })

    const parsed = parseAssetConceptResult(raw)
    expect(parsed).not.toBeNull()
    expect(parsed!.displayName).toBe('陆江仙')
    expect(parsed!.kind).toBe('CHARACTER')
    expect(parsed!.kindLabel).toBe('角色概念')
    expect(parsed!.roleLabel).toBe('主角 / 镜灵')
    expect(parsed!.ageGroup).toBe('青年（约25岁）')
    expect(parsed!.sections.map((section) => section.label)).toEqual([
      '资产概述',
      '身份背景',
      '外观特征',
      '服饰风格',
    ])
    const appearance = parsed!.sections.find((s) => s.key === 'appearanceDescription')!
    expect(appearance.subBlocks).toEqual([
      { tag: '人形/神魂形象', body: '半透明青灰色短发青年。' },
      { tag: '本体/特殊形态', body: '掌心大小的灰青圆镜。' },
    ])
    expect(parsed!.copyMarkdown).toContain('# 陆江仙')
    expect(parsed!.copyMarkdown).toContain('## 外观特征')
  })

  it('parses scene and prop JSON and rejects plain prose or unrelated JSON', () => {
    const prop = parseAssetConceptResult(JSON.stringify({
      displayName: '古铜镜',
      overview: '河底沉寂的古镜',
      materialDescription: '灰青古铜带云雷纹与氧化包浆',
    }))
    expect(prop?.kind).toBe('PROP')
    expect(prop?.sections.map((s) => s.label)).toEqual(['资产概述', '结构与材质'])

    expect(parseAssetConceptResult('普通文本段落')).toBeNull()
    expect(parseAssetConceptResult('{"unrelated": 123}')).toBeNull()
  })

  it('parses Chinese and English modular blocks cleanly', () => {
    const staging = parseModularTextBlocks(
      '【演出构思】穿镜入识海。\n【出场主体与表演】陆江仙低头看手。\n【层次景致与氛围】流光与水草。',
    )
    expect(staging).toEqual([
      { tag: '演出构思', body: '穿镜入识海。' },
      { tag: '出场主体与表演', body: '陆江仙低头看手。' },
      { tag: '层次景致与氛围', body: '流光与水草。' },
    ])

    const prompt = parseModularTextBlocks(
      '[Visual Style & Tone] 2D Chinese xianxia anime.\n[Camera & Cinematography] Slow push-in close-up.',
    )
    expect(prompt).toEqual([
      { tag: 'Visual Style & Tone', body: '2D Chinese xianxia anime.' },
      { tag: 'Camera & Cinematography', body: 'Slow push-in close-up.' },
    ])

    expect(parseModularTextBlocks('单行普通文本')).toBeNull()
    expect(splitInlineSubBlocks('普通无标签文本')).toEqual([{ body: '普通无标签文本' }])
  })

  it('parses world visual bible JSON with scene topology and formats task title', () => {
    const raw = JSON.stringify({
      renderingMedium: '统一 2D 墨线与手绘赛璐璐质感',
      colorScript: '土黄暖调与青灰冷影',
      architectureMaterials: '灰黄夯土墙 + 旧枯稻草顶',
      natureLandscape: '青灰远山与清浅溪流',
      avoidRules: '严禁3D写实渲染',
      sceneTopology: [
        { sceneName: '村口大槐树', parentSceneName: '村落与稻田', spatialRelation: '位于村南入口土路边' },
        { sceneName: '村落与稻田', parentSceneName: '', spatialRelation: '全域定场母场景' },
      ],
    })
    const parsed = parseWorldVisualBibleResult(raw)
    expect(parsed).not.toBeNull()
    expect(parsed!.sections).toHaveLength(5)
    expect(parsed!.sceneTopology).toEqual([
      { sceneName: '村口大槐树', parentSceneName: '村落与稻田', spatialRelation: '位于村南入口土路边' },
      { sceneName: '村落与稻田', parentSceneName: undefined, spatialRelation: '全域定场母场景' },
    ])
    expect(parsed!.copyMarkdown).toContain('# 世界美术圣经')
    expect(parsed!.copyMarkdown).toContain('村口大槐树（归属：村落与稻田）')
    expect(creativeTaskName({ operationType: 'GENERATE_WORLD_BIBLE', targetLabel: '世界美术圣经' }))
      .toBe('更新世界美术圣经 · 世界美术圣经')
  })

  it('formats creative task titles with targetLabel and run duration', () => {
    expect(creativeTaskName({ operationType: 'ENHANCE_ASSET_CONCEPT', targetLabel: '陆江仙' }))
      .toBe('深化资产美术设定 · 陆江仙')
    expect(creativeTaskName({ operationType: 'EXTRACT_CHAPTER_ASSETS' }))
      .toBe('识别章节资产')
    expect(formatRunDuration('2026-12-19T22:55:28', '2026-12-19T22:56:10')).toBe('42s')
    expect(formatRunDuration('2026-12-19T22:55:00', '2026-12-19T22:56:15')).toBe('1m 15s')
    expect(formatRunDuration(null, null)).toBeNull()
  })
})
