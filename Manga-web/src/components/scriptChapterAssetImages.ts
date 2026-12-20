import { IMAGE_PROMPT_MAX_LENGTH } from '@/constants/generation'
import { CHAPTER_ASSET_CATEGORY } from '@/constants/project'
import type { AssetVisualReferenceItem } from '@/types/worldVisualBible'

export const CHAPTER_IMAGE_LIMITS = Object.freeze({ prompt: IMAGE_PROMPT_MAX_LENGTH, negativePrompt: 1000, references: 16 })

export interface ChapterImageTypeOption {
  value: string
  label: string
}

export interface ChapterVisualItem {
  id: number
  visualKind: string
  displayName?: string
  label: string
  prompt?: string
  promptZh?: string | null
  negativePrompt?: string
  negativePromptZh?: string | null
  provider?: string | null
  modelConfigId?: number | null
  modelName?: string | null
  imageWidth?: number | null
  imageHeight?: number | null
  referenceVisualIds?: number[]
  references?: AssetVisualReferenceItem[]
  previewUrl?: string | null
  preview: { src: string } | null
  busy?: boolean
  generatedAt?: string | null
}

export interface ChapterImageGroup {
  id: string
  title: string
  types: ChapterImageTypeOption[]
  images: ChapterVisualItem[]
  busy: boolean
  sections?: ChapterImageGroup[]
}

export interface ChapterAssetView {
  id: number
  assetKind?: string
  category: string
  fields: Record<string, any>
  visuals: any[]
  primaryVisualId?: number | null
  parentAssetId?: number | null
  spatialRelation?: string | null
  groups: ChapterImageGroup[]
  name: string
  role?: string
  preview: { src: string } | null
  generating: boolean
  details: Array<[string, string]>
}

const designTypes: ChapterImageTypeOption[] = [
  { value: 'FRONT', label: '角色设定图 · 正面' },
  { value: 'SIDE', label: '角色设定图 · 侧面' },
  { value: 'BACK', label: '角色设定图 · 背面' },
]

const groupDef = (id: string, title: string, value: string, label = title) => ({
  id,
  title,
  types: [{ value, label }],
})

const visualGroups: Record<string, Array<{ id: string; title: string; types: ChapterImageTypeOption[]; sections?: any[] }>> = {
  [CHAPTER_ASSET_CATEGORY.CHARACTER]: [
    { id: 'design', title: '角色设定图', types: designTypes, sections: [groupDef('turnaround', '角色三视图', 'TURNAROUND')] },
    groupDef('expressions', '角色表情集', 'EXPRESSIONS'),
    groupDef('states', '角色状态图', 'STATE'),
    groupDef('environment', '角色场景图', 'CONTEXT'),
  ],
  [CHAPTER_ASSET_CATEGORY.SCENE]: [groupDef('scene-design', '场景设定图', 'SCENE_DESIGN')],
  [CHAPTER_ASSET_CATEGORY.PROP]: [groupDef('prop-design', '道具设定图', 'PROP_DESIGN')],
}

export const ASSET_DETAILS: Record<string, Array<[string, string, number]>> = {
  [CHAPTER_ASSET_CATEGORY.CHARACTER]: [
    ['identityDescription', '身份', 300],
    ['ageGroup', '年龄段', 40],
    ['appearanceDescription', '外观特征', 800],
    ['costumeDescription', '服饰风格', 800],
    ['roleLabel', '角色定位', 40],
  ],
  [CHAPTER_ASSET_CATEGORY.SCENE]: [
    ['locationDescription', '地点', 300],
    ['environmentDescription', '环境', 800],
    ['lightingDescription', '光照', 300],
  ],
  [CHAPTER_ASSET_CATEGORY.PROP]: [['materialDescription', '材质', 300]],
}

/** 将真实图片映射到工作台分组，空分组也有生成入口。 */
export function chapterAssetView(asset: any, category: string): ChapterAssetView {
  const makeGroups = (defs: any[]): ChapterImageGroup[] => defs.map((item) => {
    const images: ChapterVisualItem[] = (asset.visuals || [])
      .filter((visual: any) => item.types.some((type: ChapterImageTypeOption) => type.value === visual.visualKind))
      .map((visual: any) => ({
        ...visual,
        label: visual.displayName,
        preview: visual.previewUrl ? { src: visual.previewUrl } : null,
      }))
    return {
      ...item,
      images,
      busy: images.some((image) => Boolean(image.busy)),
      sections: item.sections ? makeGroups(item.sections) : undefined,
    }
  })

  const groups = makeGroups(visualGroups[category] || [])
  const cover = (asset.visuals || []).find((v: any) => v.id === asset.primaryVisualId && v.previewUrl)
    || (asset.visuals || []).find((v: any) => v.previewUrl)
  const generating = Boolean((asset.visuals || []).some((visual: any) => Boolean(visual.busy)))

  const details: Array<[string, string]> = [
    ['概述', asset.fields?.overview],
    ...(ASSET_DETAILS[category] || [])
      .filter(([key]) => key !== 'roleLabel')
      .map(([key, label]): [string, string | undefined] => [label, asset.fields?.[key]]),
    ...(category === CHAPTER_ASSET_CATEGORY.SCENE && asset.fields?.spatialRelation
      ? [['空间方位', asset.fields.spatialRelation] as [string, string]]
      : []),
  ].filter((entry): entry is [string, string] => Boolean(entry[1]))

  return {
    ...asset,
    category,
    parentAssetId: asset.fields?.parentAssetId ?? null,
    spatialRelation: asset.fields?.spatialRelation ?? null,
    groups,
    name: asset.fields?.displayName ?? '',
    role: asset.fields?.roleLabel,
    preview: cover ? { src: cover.previewUrl } : null,
    generating,
    details,
  }
}

export function flattenChapterImageGroups(groups: ChapterImageGroup[]): ChapterImageGroup[] {
  return groups.flatMap((item) => [item, ...flattenChapterImageGroups(item.sections || [])])
}
