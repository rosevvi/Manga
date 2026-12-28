export type VisualPromptSectionGroup = 'creative' | 'spec'

export interface VisualPromptSectionSpec {
  /** 稳定模块键。 */
  key: string
  /** 中文方头括号标签内容（不含 【】），用于展示与中文持久化。 */
  zhTag: string
  /** creative 默认展开编辑；spec 归入可折叠“画风与拍摄规格”区。 */
  group: VisualPromptSectionGroup
  /** 卡片输入引导提示。 */
  placeholder: string
  /** 建议初始行数。 */
  rows: number
  /** 容错别名（兼容模型微调或人工简写标签）。 */
  aliases?: string[]
}

export interface ExtraPromptSection {
  label: string
  value: string
}

export interface ParsedModularPrompt {
  /** 至少识别一个规范标签，且没有无法保留的前导散文。 */
  structured: boolean
  /** 文本是否为空白。 */
  empty: boolean
  /** 按规范模块 key 存储的各模块正文。 */
  values: Record<string, string>
  /** 未命中预定义 schema 的自定义标签行（保留以免丢失任何人工内容）。 */
  extras: ExtraPromptSection[]
}

const CHARACTER_BASE_SPEC_FRAMING: VisualPromptSectionSpec = {
  key: 'framing',
  zhTag: '视图与构图',
  group: 'spec',
  placeholder: '设定图模式、0°/90°/180° 正交视角、居中不裁切、8% 留白',
  rows: 2,
  aliases: ['Sheet Mode & Orthographic Framing', 'Reference Lock & Orthographic Framing', '视图与构图', '三视图布局', '六宫格布局', '镜头构图', '构图与视角', '多角度布局'],
}

const ART_STYLE_SPEC: VisualPromptSectionSpec = {
  key: 'style',
  zhTag: '分类表现',
  group: 'spec',
  placeholder: '在项目画风下，描述本图的细节取舍、材质与光影',
  rows: 2,
  aliases: ['画风与渲染'],
}

const BODY_SPEC: VisualPromptSectionSpec = {
  key: 'body',
  zhTag: '身份与身材',
  group: 'creative',
  placeholder: '性别、视觉年龄、体型身材、头身比、肩宽与体态轮廓',
  rows: 2,
  aliases: ['Identity & Proportions', '身份与体态', '身材', '身材与体态'],
}

const FACE_SPEC: VisualPromptSectionSpec = {
  key: 'face',
  zhTag: '样貌与神态',
  group: 'creative',
  placeholder: '脸型、肤色、眉眼与瞳色、鼻唇、面纱/疤痕等特征、神情与视线',
  rows: 3,
  aliases: ['Face & Profile', 'Face & Identity', 'Head, Face & Hairstyle Details', '样貌', '五官与神态', '侧面轮廓与神态', '样貌与身份'],
}

const HAIR_SPEC: VisualPromptSectionSpec = {
  key: 'hair',
  zhTag: '发型与发饰',
  group: 'creative',
  placeholder: '发色、发质、分缝刘海、长度层次、发髻编发、发簪/发冠/玉饰材质',
  rows: 2,
  aliases: ['Rear Hair & Headpiece', '发型', '发型与头饰', '后脑发型与发饰'],
}

const COSTUME_SPEC: VisualPromptSectionSpec = {
  key: 'costume',
  zhTag: '服饰与配饰',
  group: 'creative',
  placeholder: '由内而外分层剪裁、领口袖型、刺绣纹样、做旧磨损、腰带挂件、下装鞋履',
  rows: 4,
  aliases: ['Layered Costume', 'Collar & Accessories', '服饰', '服装与配饰', '后背服饰与配饰', '领口与配饰'],
}

const PALETTE_SPEC: VisualPromptSectionSpec = {
  key: 'palette',
  zhTag: '配色与材质',
  group: 'creative',
  placeholder: '主色 60% / 次色 30% / 点缀色 10% 及丝绸、亚麻、金属、玉石质感',
  rows: 2,
  aliases: ['Color Palette', '配色', '色彩与材质'],
}

const POSE_SPEC: VisualPromptSectionSpec = {
  key: 'pose',
  zhTag: '姿势与动作',
  group: 'creative',
  placeholder: '中性 A 字站姿、手臂微离躯干、手指自然张开、双脚与肩同宽',
  rows: 2,
  aliases: ['Neutral Pose', 'Uniform Pose', '姿态', '姿势', '三视图站姿', '实景动作与交互'],
}

const WHITE_STUDIO_SPEC: VisualPromptSectionSpec = {
  key: 'lighting',
  zhTag: '背景与打光',
  group: 'spec',
  placeholder: '纯色无缝白底（#FFFFFF）、棚拍平光无影、零投影、零文字水印边框',
  rows: 2,
  aliases: ['Background & Lighting Lock', '背景与布光', '白底与布光'],
}

const VISUAL_SCHEMAS: Readonly<Record<string, VisualPromptSectionSpec[]>> = Object.freeze({
  FRONT: [
    CHARACTER_BASE_SPEC_FRAMING,
    ART_STYLE_SPEC,
    BODY_SPEC,
    FACE_SPEC,
    HAIR_SPEC,
    COSTUME_SPEC,
    PALETTE_SPEC,
    POSE_SPEC,
    WHITE_STUDIO_SPEC,
  ],
  SIDE: [
    CHARACTER_BASE_SPEC_FRAMING,
    ART_STYLE_SPEC,
    BODY_SPEC,
    {
      ...FACE_SPEC,
      zhTag: '侧面轮廓与神态',
      placeholder: '侧脸额头坡度、鼻梁高度、唇颌线条、耳饰与侧影面纱、目视前方',
    },
    HAIR_SPEC,
    COSTUME_SPEC,
    PALETTE_SPEC,
    POSE_SPEC,
    WHITE_STUDIO_SPEC,
  ],
  BACK: [
    CHARACTER_BASE_SPEC_FRAMING,
    ART_STYLE_SPEC,
    BODY_SPEC,
    {
      ...HAIR_SPEC,
      zhTag: '后脑发型与发饰',
      placeholder: '后脑分缝、披发长度层次、发髻/编发/发簪背面结构与固定方式',
    },
    {
      ...COSTUME_SPEC,
      zhTag: '后背服饰与配饰',
      placeholder: '后领与肩缝、背部纹样与披风褶皱、腰带后结与挂饰、衣摆及鞋跟',
    },
    PALETTE_SPEC,
    POSE_SPEC,
    WHITE_STUDIO_SPEC,
  ],
  TURNAROUND: [
    {
      ...CHARACTER_BASE_SPEC_FRAMING,
      zhTag: '三视图布局',
      placeholder: '横版三视图：左正面、中侧面、右背面，严格等高对齐、无重叠、无框线',
    },
    ART_STYLE_SPEC,
    BODY_SPEC,
    FACE_SPEC,
    HAIR_SPEC,
    COSTUME_SPEC,
    PALETTE_SPEC,
    {
      ...POSE_SPEC,
      zhTag: '三视图站姿',
      placeholder: '三视角统一放松中性 A 字站姿，衣袖与腰身轮廓清晰无遮挡',
    },
    WHITE_STUDIO_SPEC,
  ],
  EXPRESSIONS: [
    {
      ...CHARACTER_BASE_SPEC_FRAMING,
      zhTag: '六宫格布局',
      placeholder: '2行×3列六宫格胸像布局，头像比例一致，间距整洁无粗边框',
    },
    ART_STYLE_SPEC,
    {
      ...FACE_SPEC,
      zhTag: '样貌与身份',
      placeholder: '锁定六格同一角色骨相、肤色、眼型瞳色、特征标记',
      rows: 2,
    },
    HAIR_SPEC,
    {
      ...COSTUME_SPEC,
      zhTag: '领口与配饰',
      placeholder: '锁定六格一致的内外衣领层次、肩部披帛与耳饰配色',
      rows: 2,
    },
    {
      key: 'expressions',
      zhTag: '六宫格微表情',
      group: 'creative',
      placeholder: '6 种差异鲜明且贴合人设的眉眼与嘴型微表情（平静、震怒、惊愕、悲悯、冷笑、决绝等）',
      rows: 4,
      aliases: ['表情', '表情列表', '微表情'],
    },
    WHITE_STUDIO_SPEC,
  ],
  STATE: [
    CHARACTER_BASE_SPEC_FRAMING,
    ART_STYLE_SPEC,
    BODY_SPEC,
    FACE_SPEC,
    HAIR_SPEC,
    COSTUME_SPEC,
    PALETTE_SPEC,
    {
      key: 'state',
      zhTag: '状态变化与姿态',
      group: 'creative',
      placeholder: '战损破损、污渍绷带、换装或克制的灵力光效，以及清晰展示变化的受控姿态',
      rows: 3,
      aliases: ['Pose & Action', '状态变化', '状态与姿态'],
    },
    WHITE_STUDIO_SPEC,
  ],
  CONTEXT: [
    {
      ...CHARACTER_BASE_SPEC_FRAMING,
      zhTag: '镜头构图',
      placeholder: '电影感中全景/远景构图、机位视角、三分法与前中后景层次',
    },
    ART_STYLE_SPEC,
    BODY_SPEC,
    FACE_SPEC,
    HAIR_SPEC,
    COSTUME_SPEC,
    {
      ...POSE_SPEC,
      zhTag: '实景动作与交互',
      placeholder: '自然叙事姿态、重心变化、视线方向与道具/环境交互（禁止僵硬 A 字站姿）',
      rows: 3,
    },
    {
      key: 'environment',
      zhTag: '环境与陈设',
      group: 'creative',
      placeholder: '贴合剧情的建筑、地形、天气、植被与随身/周边道具质感',
      rows: 3,
      aliases: ['Environmental Storytelling', '场景环境', '环境'],
    },
    {
      key: 'lighting',
      zhTag: '氛围与影视布光',
      group: 'spec',
      placeholder: '时段、主光源与轮廓光、环境反光、空气雾感、色调统一与纯净无字幕',
      rows: 3,
      aliases: ['Background & Lighting', '光影氛围', '影视布光'],
    },
  ],
  SCENE_DESIGN: [
    {
      ...CHARACTER_BASE_SPEC_FRAMING,
      zhTag: '构图与视角',
      placeholder: '场景视觉中心、空镜无人、机位高度与空间尺度',
    },
    ART_STYLE_SPEC,
    {
      key: 'space',
      zhTag: '空间纵深',
      group: 'creative',
      placeholder: '前景与主景的遮挡关系、远景层次与空间延展',
      rows: 3,
      aliases: ['Three-Layer Spatial Depth', '空间布局'],
    },
    {
      key: 'architecture',
      zhTag: '环境与陈设',
      group: 'creative',
      placeholder: '地形、植被、水体等关键景物，有建筑时再写形制与陈设',
      rows: 3,
      aliases: ['建筑', '建筑结构'],
    },
    {
      key: 'materials',
      zhTag: '材质与年代感',
      group: 'creative',
      placeholder: '主景的表面质感，如树皮纹理、湖面反光或旧木磨损',
      rows: 2,
      aliases: ['Surface Materials', '材质'],
    },
    {
      key: 'lighting',
      zhTag: '天气与光影色调',
      group: 'creative',
      placeholder: '具体时段、天气、主光方向、投影、空气透视与主辅色彩基调',
      rows: 3,
      aliases: ['Time of Day & Lighting', '光影', '光照与氛围'],
    },
    {
      key: 'purity',
      zhTag: '空镜纯净约束',
      group: 'spec',
      placeholder: '严格空镜无人、零行人剪影、零乱码牌匾文字、零画框水印',
      rows: 2,
      aliases: ['Purity Lock', '纯净约束'],
    },
  ],
  PROP_DESIGN: [
    {
      ...CHARACTER_BASE_SPEC_FRAMING,
      zhTag: '多角度布局',
      placeholder: '多角度白底棚拍设定表：左侧主正面、右侧厚度侧视与背面 + 1 处微距细节特写',
    },
    ART_STYLE_SPEC,
    {
      key: 'form',
      zhTag: '造型与结构',
      group: 'creative',
      placeholder: '整体几何轮廓、物理尺寸感、边缘厚度、对称/残缺与接口构件',
      rows: 3,
      aliases: ['Object Form', '造型', '器物结构'],
    },
    {
      key: 'details',
      zhTag: '纹饰与细节',
      group: 'creative',
      placeholder: '表面浮雕铭文、符纹、细密裂纹、缺口与微距特写呈现的工艺拓扑',
      rows: 3,
      aliases: ['Details', '纹饰', '细节特征'],
    },
    {
      key: 'materials',
      zhTag: '材质与做旧',
      group: 'creative',
      placeholder: '青灰氧化铜、老漆、磨旧皮革、锻钢等真实材质触感与年代包浆',
      rows: 2,
      aliases: ['Materials', '材质', '做旧质感'],
    },
    WHITE_STUDIO_SPEC,
  ],
})

const SECTION_LINE_REGEX = /^\s*(?:\[([A-Za-z][A-Za-z0-9 &/\-]{1,40})\]|【([^】\r\n]{1,24})】)\s*[:：-]?\s*(.*)$/

function normalizeTag(tag: string): string {
  return tag.trim().toLowerCase().replace(/\s+/g, ' ')
}

const ASSET_DESCRIPTION: VisualPromptSectionSpec = {
  key: 'asset', zhTag: '资产设定', group: 'creative', rows: 4, placeholder: '主体的形象、外观与材质',
}

/** 返回指定视觉类型对应的标准模块定义；未知类型回退至 FRONT。 */
export function getVisualPromptSchema(visualKind?: string | null): VisualPromptSectionSpec[] {
  return [ASSET_DESCRIPTION, ...(VISUAL_SCHEMAS[visualKind ?? 'FRONT'] ?? VISUAL_SCHEMAS.FRONT)]
}

/** 将分模块提示词解析为结构化键值，保留未识别的自定义标签行以防内容丢失。 */
export function parseModularPrompt(text: string | null | undefined, visualKind?: string | null): ParsedModularPrompt {
  const schema = getVisualPromptSchema(visualKind)
  const values: Record<string, string> = {}
  for (const spec of schema) {
    values[spec.key] = ''
  }

  const raw = (text ?? '').trim()
  if (!raw) {
    return { structured: false, empty: true, values, extras: [] }
  }

  const tagToKey = new Map<string, string>()
  for (const spec of schema) {
    tagToKey.set(normalizeTag(spec.zhTag), spec.key)
    spec.aliases?.forEach((alias) => tagToKey.set(normalizeTag(alias), spec.key))
  }

  const extras: ExtraPromptSection[] = []
  let matchedCount = 0
  let leadingOrphanLines = 0
  let currentKey: string | null = null
  let currentExtraIndex: number | null = null

  for (const rawLine of raw.split(/\r?\n/)) {
    const line = rawLine.trim()
    if (!line) continue
    const match = SECTION_LINE_REGEX.exec(line)
    if (match) {
      const label = (match[1] ?? match[2] ?? '').trim()
      const body = (match[3] ?? '').trim()
      const resolvedKey = label === '统一画风'
        ? 'projectStyle' : tagToKey.get(normalizeTag(label))
      if (resolvedKey) {
        if (resolvedKey !== 'projectStyle') matchedCount += 1
        currentKey = resolvedKey
        currentExtraIndex = null
        values[resolvedKey] = values[resolvedKey] ? `${values[resolvedKey]} ${body}`.trim() : body
      } else {
        currentKey = null
        currentExtraIndex = extras.length
        extras.push({ label, value: body })
      }
    } else if (currentKey) {
      values[currentKey] = values[currentKey] ? `${values[currentKey]} ${line}` : line
    } else if (currentExtraIndex !== null) {
      const prev = extras[currentExtraIndex]
      prev.value = prev.value ? `${prev.value} ${line}` : line
    } else {
      leadingOrphanLines += 1
    }
  }

  const structured = matchedCount > 0 && leadingOrphanLines === 0
  return { structured, empty: false, values, extras }
}

/** 按指定视觉类型将各模块序列化回标准多行文本，空模块自动省略。 */
export function serializeModularPrompt(
  values: Record<string, string>,
  visualKind: string | null | undefined,
  extras: ExtraPromptSection[] = [],
): string {
  const schema = getVisualPromptSchema(visualKind)
  const lines: string[] = values.projectStyle ? ['【统一画风】' + values.projectStyle] : []
  for (const spec of schema) {
    const body = (values[spec.key] ?? '').replace(/\s*\r?\n\s*/g, ' ').trim()
    if (!body) continue
    lines.push(`【${spec.zhTag}】${body}`)
  }
  for (const extra of extras) {
    const body = extra.value.replace(/\s*\r?\n\s*/g, ' ').trim()
    if (!body) continue
    lines.push(`【${extra.label}】${body}`)
  }
  return lines.join('\n')
}
