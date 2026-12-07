import { describe, expect, it } from 'vitest'
import { CHAPTER_ASSET_CATEGORY } from '@/constants/project'
import { chapterAssetView, flattenChapterImageGroups } from './scriptChapterAssetImages'

describe('scriptChapterAssetImages', () => {
  it('propagates generating state onto the asset view and exact busy image group', () => {
    const view = chapterAssetView(
      {
        id: 12,
        assetKind: 'CHARACTER',
        fields: { displayName: '林青', roleLabel: '主角' },
        visuals: [
          { id: 1, visualKind: 'FRONT', displayName: '正面', previewUrl: '/media/front.png', busy: false },
          { id: 2, visualKind: 'TURNAROUND', displayName: '三视图', previewUrl: null, busy: true },
          { id: 3, visualKind: 'STATE', displayName: '古铜镜形态', previewUrl: null, busy: false },
        ],
      },
      CHAPTER_ASSET_CATEGORY.CHARACTER,
    )

    expect(view.generating).toBe(true)
    const groups = flattenChapterImageGroups(view.groups)
    expect(groups.find((g) => g.id === 'design')?.busy).toBe(false)
    expect(groups.find((g) => g.id === 'turnaround')?.busy).toBe(true)
    expect(groups.find((g) => g.id === 'states')?.busy).toBe(false)
  })

  it('marks asset and groups idle when no visuals are busy', () => {
    const view = chapterAssetView(
      {
        id: 18,
        assetKind: 'SCENE',
        fields: { displayName: '雨夜街巷' },
        visuals: [
          { id: 9, visualKind: 'SCENE_DESIGN', displayName: '场景设定图', previewUrl: '/media/scene.png', busy: false },
        ],
      },
      CHAPTER_ASSET_CATEGORY.SCENE,
    )

    expect(view.generating).toBe(false)
    expect(view.groups[0].busy).toBe(false)
  })
})
