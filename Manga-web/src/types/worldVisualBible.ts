/** 跨资产参考图作用角色编码，与后端 AssetReferenceRole 枚举严格对齐。 */
export type AssetReferenceRole = 'SUBJECT' | 'STYLE_ANCHOR' | 'WORLD_ENV'

/** 单张参考图的有序关联项。 */
export interface AssetVisualReferenceItem {
  referenceVisualId: number
  role: AssetReferenceRole
}

/** 项目内可选跨资产参考图候选，由 /assets/reference-visuals 返回。 */
export interface ProjectReferenceVisualOption {
  visualId: number
  artifactId?: number
  assetId: number
  assetKind: 'CHARACTER' | 'SCENE' | 'PROP'
  assetName: string
  visualKind: string
  visualName: string
  parentAssetId?: number | null
  primaryVisual: boolean
  projectStyleAnchor: boolean
  previewUrl: string
}

export interface AssetArtGuide {
  instruction?: string | null
  visualId?: number | null
}

/** 世界美术圣经中的公共规范与分类画法。 */
export interface WorldVisualBible {
  renderingMedium?: string | null
  colorScript?: string | null
  architectureMaterials?: string | null
  natureLandscape?: string | null
  avoidRules?: string | null
  guides?: Partial<Record<ProjectReferenceVisualOption['assetKind'], AssetArtGuide>>
}

/** 场景空间拓扑条目。 */
export interface SceneTopologyItem {
  assetId: number
  displayName: string
  parentAssetId?: number | null
  parentAssetName?: string | null
  spatialRelation?: string | null
  hasGeneratedVisual: boolean
  previewUrl?: string | null
}

/** 世界美术圣经、项目画风锚点图与场景拓扑的完整接口视图。 */
export interface WorldVisualBibleResponse {
  bible: WorldVisualBible
  styleAnchorVisualId?: number | null
  styleAnchorAssetId?: number | null
  styleAnchorAssetName?: string | null
  styleAnchorVisualName?: string | null
  styleAnchorPreviewUrl?: string | null
  sceneTopology: SceneTopologyItem[]
}

/** 圣经单字段最大字符限制，与后端 WorldVisualBibleConstants.SECTION_MAX_LENGTH 对齐。 */
export const WORLD_VISUAL_BIBLE_SECTION_MAX_LENGTH = 1000

/** 场景空间方位描述最大字符限制，与后端 WorldVisualBibleConstants.SPATIAL_RELATION_MAX_LENGTH 对齐。 */
export const SCENE_SPATIAL_RELATION_MAX_LENGTH = 300

/** 参考图角色元数据与中文提示文案。 */
export const ASSET_REFERENCE_ROLE_META: Readonly<Record<AssetReferenceRole, {
  label: string
  shortLabel: string
  hint: string
  badgeClassName: string
}>> = Object.freeze({
  SUBJECT: {
    label: '主体一致',
    shortLabel: '主体',
    hint: '参考主体的身份、外貌和造型，变换形态时只保留相容特征，不让原形与新形态同框。',
    badgeClassName: 'border-sky-400/30 bg-sky-500/15 text-sky-200',
  },
  STYLE_ANCHOR: {
    label: '画风锚点',
    shortLabel: '画风',
    hint: '只参考画面媒介、笔触、色盘和渲染质感，不复制图中主体、场景或构图。',
    badgeClassName: 'border-amber-400/35 bg-amber-500/15 text-amber-200',
  },
  WORLD_ENV: {
    label: '场景联动',
    shortLabel: '场景联动',
    hint: '只参考背景空间、地貌、建筑和环境光色，不带入图中人物、主体道具或动作。',
    badgeClassName: 'border-emerald-400/30 bg-emerald-500/15 text-emerald-200',
  },
})

/** 参考图角色循环切换顺序。 */
export const ASSET_REFERENCE_ROLE_ORDER: readonly AssetReferenceRole[] = ['SUBJECT', 'STYLE_ANCHOR', 'WORLD_ENV']

/** 世界美术圣经 5 个编辑维度的统一元数据。 */
export const WORLD_VISUAL_BIBLE_SECTIONS: ReadonlyArray<{
  key: keyof Omit<WorldVisualBible, 'guides'>
  label: string
  placeholder: string
}> = [
  {
    key: 'renderingMedium',
    label: '共用媒介与画面基调',
    placeholder: '描述作品共用的媒介与光影关系，具体笔触、景深和材质可在分类画法中分别设置…',
  },
  {
    key: 'colorScript',
    label: '全局色彩脚本与光影基调',
    placeholder: '描述全剧 60/30/10 主辅点缀色系、饱和度区间与昼夜/天气基础氛围…',
  },
  {
    key: 'architectureMaterials',
    label: '建筑与人造物材质辞典',
    placeholder: '统一同一区域的房屋形制、墙体、屋顶、门窗围栏、道路地面与年代磨损规律…',
  },
  {
    key: 'natureLandscape',
    label: '自然地貌与植被规范',
    placeholder: '统一远山轮廓、水体表现、天空大气透视、标志性树种与植物画法…',
  },
  {
    key: 'avoidRules',
    label: '全局美术排斥项',
    placeholder: '列出严禁混入的冲突风格、异质材质或违和元素…',
  },
]

/** 判断世界美术圣经是否尚未填写任何内容。 */
export function isWorldVisualBibleEmpty(bible?: WorldVisualBible | null): boolean {
  if (!bible) return true
  if (Object.values(bible.guides ?? {}).some(guide => guide?.instruction?.trim() || guide?.visualId)) return false
  return WORLD_VISUAL_BIBLE_SECTIONS.every((section) => !bible[section.key]?.trim())
}

/** 计算已填写的世界美术圣经维度数量。 */
export function countFilledWorldBibleSections(bible?: WorldVisualBible | null): number {
  if (!bible) return 0
  return WORLD_VISUAL_BIBLE_SECTIONS.filter((section) => Boolean(bible[section.key]?.trim())).length
}

/** 按来源资产与项目锚点状态推导参考图的默认作用角色。 */
export function resolveDefaultReferenceRole(
  targetAssetId: number,
  targetAssetKind: string | undefined,
  option: Pick<ProjectReferenceVisualOption, 'assetId' | 'assetKind' | 'projectStyleAnchor'>,
): AssetReferenceRole {
  if (option.assetId === targetAssetId) return 'SUBJECT'
  if (option.projectStyleAnchor && option.assetKind !== 'SCENE') return 'STYLE_ANCHOR'
  if (option.assetKind === 'SCENE' && (targetAssetKind === 'SCENE' || targetAssetKind === 'CHARACTER')) {
    return option.projectStyleAnchor ? 'STYLE_ANCHOR' : 'WORLD_ENV'
  }
  return 'STYLE_ANCHOR'
}

/** 切换下一参考图作用角色。 */
export function nextReferenceRole(current: AssetReferenceRole): AssetReferenceRole {
  const index = ASSET_REFERENCE_ROLE_ORDER.indexOf(current)
  return ASSET_REFERENCE_ROLE_ORDER[(index + 1) % ASSET_REFERENCE_ROLE_ORDER.length]
}

export function imageSizeLabel(value: string) {
  const [width, height] = value.split('x').map(Number)
  let a = width
  let b = height
  while (b) [a, b] = [b, a % b]
  const ratio = `${width / a}:${height / a}`
  return `${width} × ${height}（${ratio}）`
}

/**
 * 为新建资产图片项自动挑选最贴合项目画幅与图片类型的默认像素尺寸：
 * - 场景设定图（SCENE_DESIGN）与实景定妆图（CONTEXT）优先贴合项目 aspectRatio；
 * - 正/侧/背/状态角色设定图优先竖幅；
 * - 三视图与表情集优先横幅。
 */
export function resolveRecommendedImageSize(
  sizes: string[],
  visualKind: string,
  projectAspectRatio?: string | null,
): string {
  if (!sizes.length) return ''
  const parsed = sizes
    .map((raw) => {
      const [width, height] = raw.split('x').map(Number)
      return Number.isFinite(width) && Number.isFinite(height) ? { raw, width, height } : null
    })
    .filter((entry): entry is { raw: string; width: number; height: number } => Boolean(entry))
  if (!parsed.length) return sizes[0]

  const landscape = parsed.find((item) => item.width > item.height)
  const portrait = parsed.find((item) => item.height > item.width)
  const square = parsed.find((item) => item.width === item.height)

  if (visualKind === 'SCENE_DESIGN' || visualKind === 'CONTEXT') {
    const ratio = (projectAspectRatio || '16:9').trim()
    if (ratio === '9:16' || ratio === '3:4' || ratio === '2:3') {
      return portrait?.raw || sizes[0]
    }
    if (ratio === '1:1') {
      return square?.raw || sizes[0]
    }
    return landscape?.raw || sizes[0]
  }
  if (visualKind === 'TURNAROUND' || visualKind === 'EXPRESSIONS') {
    return landscape?.raw || sizes[0]
  }
  if (visualKind === 'FRONT' || visualKind === 'SIDE' || visualKind === 'BACK' || visualKind === 'STATE') {
    return portrait?.raw || sizes[0]
  }
  return square?.raw || sizes[0]
}

/**
 * 为新建场景或实景定妆图自动构造推荐参考图（归属母场景图 + 项目画风锚点图），避免每次手工翻找。
 * 纯白底设定图（FRONT / TURNAROUND / PROP_DESIGN 等）不强制自动挂入场景母图，以免污染纯白背景。
 */
export function buildAutoRecommendedReferences(params: {
  targetAssetId: number
  targetAssetKind?: string
  targetParentAssetId?: number | null
  visualKind: string
  options: ProjectReferenceVisualOption[]
  styleAnchorVisualId?: number | null
  guideVisualId?: number | null
  subjectVisualId?: number
  sceneVisualId?: number
}): AssetVisualReferenceItem[] {
  const { targetAssetId, targetAssetKind, targetParentAssetId, visualKind, options, styleAnchorVisualId } = params
  const result: AssetVisualReferenceItem[] = []
  const seen = new Set<number>()

  const pushIfValid = (visualId: number, role: AssetReferenceRole) => {
    if (seen.has(visualId)) return
    seen.add(visualId)
    result.push({ referenceVisualId: visualId, role })
  }

  const fusion = targetAssetKind === 'CHARACTER' && visualKind === 'CONTEXT'
  const scene = targetAssetKind === 'SCENE' && visualKind === 'SCENE_DESIGN'
  // 融合试制优先保留角色身份和选定的场景，参考图限额不足时先舍弃画风图。
  if (fusion) {
    const actor = options.filter(opt => opt.assetId === targetAssetId)
    const subject = actor.find(opt => opt.visualId === params.subjectVisualId)
      ?? actor.find(opt => opt.primaryVisual) ?? actor.find(opt => opt.visualKind === 'FRONT') ?? actor[0]
    if (subject) pushIfValid(subject.visualId, 'SUBJECT')
    const location = options.find(opt => opt.assetKind === 'SCENE' && opt.visualId === params.sceneVisualId)
    if (location) pushIfValid(location.visualId, 'WORLD_ENV')
  }
  const guide = options.find(opt => opt.visualId === params.guideVisualId)
  if (guide) pushIfValid(guide.visualId, 'STYLE_ANCHOR')
  if (scene && targetParentAssetId) {
    const parent = options.filter(opt => opt.assetId === targetParentAssetId)
    const preferred = parent.find(opt => opt.primaryVisual) ?? parent[0]
    if (preferred) pushIfValid(preferred.visualId, 'WORLD_ENV')
  }
  if ((scene || fusion) && !guide && styleAnchorVisualId) {
    const anchor = options.find(opt => opt.visualId === styleAnchorVisualId && opt.assetId !== targetAssetId)
    if (anchor) pushIfValid(anchor.visualId, 'STYLE_ANCHOR')
  }
  return result
}
