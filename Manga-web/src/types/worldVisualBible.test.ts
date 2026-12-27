import { describe, expect, it } from 'vitest'
import {
  buildAutoRecommendedReferences,
  countFilledWorldBibleSections,
  imageSizeLabel,
  isWorldVisualBibleEmpty,
  nextReferenceRole,
  resolveDefaultReferenceRole,
  resolveRecommendedImageSize,
  type ProjectReferenceVisualOption,
} from './worldVisualBible'

describe('imageSizeLabel', () => {
  it.each([
    ['1280x720', '1280 × 720（16:9）'],
    ['1248x832', '1248 × 832（3:2）'],
    ['720x1280', '720 × 1280（9:16）'],
    ['1024x1024', '1024 × 1024（1:1）'],
  ])('按模型尺寸 %s 显示实际比例', (size, label) => {
    expect(imageSizeLabel(size)).toBe(label)
  })
})

const sampleOptions: ProjectReferenceVisualOption[] = [
  {
    visualId: 10,
    assetId: 1,
    assetKind: 'SCENE',
    assetName: '村落与稻田',
    visualKind: 'SCENE_DESIGN',
    visualName: '黎泾村全景',
    parentAssetId: null,
    primaryVisual: true,
    projectStyleAnchor: true,
    previewUrl: '/village.png',
  },
  {
    visualId: 11,
    assetId: 2,
    assetKind: 'CHARACTER',
    assetName: '田芸',
    visualKind: 'FRONT',
    visualName: '正面',
    parentAssetId: null,
    primaryVisual: true,
    projectStyleAnchor: false,
    previewUrl: '/tianyun.png',
  },
  {
    visualId: 12,
    assetId: 3,
    assetKind: 'SCENE',
    assetName: '小河',
    visualKind: 'SCENE_DESIGN',
    visualName: '河岸',
    parentAssetId: 1,
    primaryVisual: true,
    projectStyleAnchor: false,
    previewUrl: '/river.png',
  },
]

describe('worldVisualBible helpers', () => {
  it('detects empty and filled section counts accurately', () => {
    expect(isWorldVisualBibleEmpty(null)).toBe(true)
    expect(isWorldVisualBibleEmpty({ renderingMedium: '   ' })).toBe(true)
    expect(countFilledWorldBibleSections({ renderingMedium: '2D墨线', colorScript: '青灰暖黄' })).toBe(2)
    expect(isWorldVisualBibleEmpty({ renderingMedium: '2D墨线' })).toBe(false)
  })

  it('resolves smart default reference roles and cycles cleanly', () => {
    expect(resolveDefaultReferenceRole(2, 'CHARACTER', sampleOptions[1])).toBe('SUBJECT')
    expect(resolveDefaultReferenceRole(4, 'SCENE', sampleOptions[2])).toBe('WORLD_ENV')
    expect(resolveDefaultReferenceRole(4, 'SCENE', sampleOptions[0])).toBe('STYLE_ANCHOR')
    expect(nextReferenceRole('SUBJECT')).toBe('STYLE_ANCHOR')
    expect(nextReferenceRole('STYLE_ANCHOR')).toBe('WORLD_ENV')
    expect(nextReferenceRole('WORLD_ENV')).toBe('SUBJECT')
  })

  it('picks recommended default image size matching visual kind and project aspect ratio', () => {
    const agnesSizes = ['1024x1024', '1248x832', '832x1248']
    expect(resolveRecommendedImageSize(agnesSizes, 'SCENE_DESIGN', '16:9')).toBe('1248x832')
    expect(resolveRecommendedImageSize(agnesSizes, 'SCENE_DESIGN', '9:16')).toBe('832x1248')
    expect(resolveRecommendedImageSize(agnesSizes, 'SCENE_DESIGN', '1:1')).toBe('1024x1024')
    expect(resolveRecommendedImageSize(agnesSizes, 'FRONT', '16:9')).toBe('832x1248')
    expect(resolveRecommendedImageSize(agnesSizes, 'TURNAROUND', '16:9')).toBe('1248x832')
  })

  it('分类画法和分类参考可独立设置，优先推荐分类参考，失效后恢复默认推荐', () => {
    expect(isWorldVisualBibleEmpty({ guides: { PROP: { instruction: '表现铜锈' } } })).toBe(false)
    expect(isWorldVisualBibleEmpty({ guides: { SCENE: { visualId: 11 } } })).toBe(false)
    expect(isWorldVisualBibleEmpty({ guides: { SCENE: { instruction: '  ' } } })).toBe(true)
    const scene = {
      targetAssetId: 4, targetAssetKind: 'SCENE', visualKind: 'SCENE_DESIGN',
      options: sampleOptions, styleAnchorVisualId: 10,
    }
    expect(buildAutoRecommendedReferences({ ...scene, guideVisualId: 11 }))
      .toEqual([{ referenceVisualId: 11, role: 'STYLE_ANCHOR' }])
    expect(buildAutoRecommendedReferences({ ...scene, guideVisualId: 99 }))
      .toEqual([{ referenceVisualId: 10, role: 'STYLE_ANCHOR' }])
  })

  it('融合试制优先使用本角色和已选场景，限额不足时仍保留主体', () => {
    const options = [...sampleOptions, { ...sampleOptions[1], visualId: 20, primaryVisual: false }]
    const request = { targetAssetId: 2, targetAssetKind: 'CHARACTER', visualKind: 'CONTEXT',
      options, subjectVisualId: 20, sceneVisualId: 10, guideVisualId: 12 }
    expect(buildAutoRecommendedReferences(request)).toEqual([
      { referenceVisualId: 20, role: 'SUBJECT' },
      { referenceVisualId: 10, role: 'WORLD_ENV' },
      { referenceVisualId: 12, role: 'STYLE_ANCHOR' },
    ])
    expect(buildAutoRecommendedReferences({ ...request, subjectVisualId: 10 })[0].referenceVisualId).toBe(11)
  })

  it('auto-recommends parent scene and style anchor for child scenes without duplicating visual IDs', () => {
    const childSceneRefs = buildAutoRecommendedReferences({
      targetAssetId: 4,
      targetAssetKind: 'SCENE',
      targetParentAssetId: 1,
      visualKind: 'SCENE_DESIGN',
      options: sampleOptions,
      styleAnchorVisualId: 10,
    })
    // 母场景主图与画风锚点为同一张图 10 时去重，保留 WORLD_ENV 角色
    expect(childSceneRefs).toEqual([{ referenceVisualId: 10, role: 'WORLD_ENV' }])

    // 角色实景定妆图自动带入自身主图 + 项目画风锚点
    const contextRefs = buildAutoRecommendedReferences({
      targetAssetId: 2,
      targetAssetKind: 'CHARACTER',
      targetParentAssetId: null,
      visualKind: 'CONTEXT',
      options: sampleOptions,
      styleAnchorVisualId: 10,
    })
    expect(contextRefs).toEqual([
      { referenceVisualId: 11, role: 'SUBJECT' },
      { referenceVisualId: 10, role: 'STYLE_ANCHOR' },
    ])

    // 纯白底正面设定图不强制自动挂入场景锚点，避免背景污染
    const whiteSheetRefs = buildAutoRecommendedReferences({
      targetAssetId: 2,
      targetAssetKind: 'CHARACTER',
      targetParentAssetId: null,
      visualKind: 'FRONT',
      options: sampleOptions,
      styleAnchorVisualId: 10,
    })
    expect(whiteSheetRefs).toEqual([])
  })
})
