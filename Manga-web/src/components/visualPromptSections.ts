import type { PromptLanguage } from '@/api/promptDraftApi'
import { isLikelyChinesePrompt } from './useBilingualPrompt'

export type VisualPromptSectionGroup = 'creative' | 'spec'

export interface VisualPromptSectionSpec {
  /** 稳定模块键，前后端及中英映射共用。 */
  key: string
  /** 英文方括号标签内容（不含 []），与后端 VisualPromptTemplate 保持一致。 */
  enTag: string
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
  /** 是否成功识别出模块化结构（含至少 1 个规范标签且无前导散文，或含至少 2 个标签）。 */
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
  enTag: 'Framing & View',
  zhTag: '视图与构图',
  group: 'spec',
  placeholder: '设定图模式、0°/90°/180° 正交视角、居中不裁切、8% 留白',
  rows: 2,
  aliases: ['Sheet Mode & Orthographic Framing', 'Reference Lock & Orthographic Framing', '三视图布局', '六宫格布局', '镜头构图', '构图与视角', '多角度布局'],
}

const ART_STYLE_SPEC: VisualPromptSectionSpec = {
  key: 'style',
  enTag: 'Art Style',
  zhTag: '画风与渲染',
  group: 'spec',
  placeholder: '线稿笔触、赛璐璐/厚涂渲染、剥离环境景深与重暗影',
  rows: 2,
  aliases: ['Art Style Adaptation', 'Art Style Lock', '画风', '美术风格'],
}

const BODY_SPEC: VisualPromptSectionSpec = {
  key: 'body',
  enTag: 'Body & Proportions',
  zhTag: '身份与身材',
  group: 'creative',
  placeholder: '性别、视觉年龄、体型身材、头身比、肩宽与体态轮廓',
  rows: 2,
  aliases: ['Identity & Proportions', '身份与体态', '身材', '身材与体态'],
}

const FACE_SPEC: VisualPromptSectionSpec = {
  key: 'face',
  enTag: 'Face & Expression',
  zhTag: '样貌与神态',
  group: 'creative',
  placeholder: '脸型、肤色、眉眼与瞳色、鼻唇、面纱/疤痕等特征、神情与视线',
  rows: 3,
  aliases: ['Face & Profile', 'Face & Identity', 'Head, Face & Hairstyle Details', '样貌', '五官与神态', '侧面轮廓与神态', '样貌与身份'],
}

const HAIR_SPEC: VisualPromptSectionSpec = {
  key: 'hair',
  enTag: 'Hair & Headwear',
  zhTag: '发型与发饰',
  group: 'creative',
  placeholder: '发色、发质、分缝刘海、长度层次、发髻编发、发簪/发冠/玉饰材质',
  rows: 2,
  aliases: ['Rear Hair & Headpiece', '发型', '发型与头饰', '后脑发型与发饰'],
}

const COSTUME_SPEC: VisualPromptSectionSpec = {
  key: 'costume',
  enTag: 'Costume & Accessories',
  zhTag: '服饰与配饰',
  group: 'creative',
  placeholder: '由内而外分层剪裁、领口袖型、刺绣纹样、做旧磨损、腰带挂件、下装鞋履',
  rows: 4,
  aliases: ['Layered Costume', 'Collar & Accessories', '服饰', '服装与配饰', '后背服饰与配饰', '领口与配饰'],
}

const PALETTE_SPEC: VisualPromptSectionSpec = {
  key: 'palette',
  enTag: 'Palette & Materials',
  zhTag: '配色与材质',
  group: 'creative',
  placeholder: '主色 60% / 次色 30% / 点缀色 10% 及丝绸、亚麻、金属、玉石质感',
  rows: 2,
  aliases: ['Color Palette', '配色', '色彩与材质'],
}

const POSE_SPEC: VisualPromptSectionSpec = {
  key: 'pose',
  enTag: 'Pose & Action',
  zhTag: '姿势与动作',
  group: 'creative',
  placeholder: '中性 A 字站姿、手臂微离躯干、手指自然张开、双脚与肩同宽',
  rows: 2,
  aliases: ['Neutral Pose', 'Uniform Pose', '姿态', '姿势', '三视图站姿', '实景动作与交互'],
}

const WHITE_STUDIO_SPEC: VisualPromptSectionSpec = {
  key: 'lighting',
  enTag: 'Background & Lighting',
  zhTag: '背景与打光',
  group: 'spec',
  placeholder: '纯色无缝白底（#FFFFFF）、棚拍平光无影、零投影、零文字水印边框',
  rows: 2,
  aliases: ['Background & Lighting Lock', '背景与布光', '白底与布光'],
}

export const VIDEO_PROMPT_SCHEMA_KEY = 'VIDEO_PROMPT'

const VIDEO_STYLE_SPEC: VisualPromptSectionSpec = {
  key: 'style',
  enTag: 'Visual Style & Tone',
  zhTag: '画风与质感',
  group: 'creative',
  placeholder: '项目画风、厚涂/线稿质感、电影级调色基调与画面比例质感',
  rows: 2,
  aliases: ['Art Style', '画风与基调', '画风与渲染'],
}

const VIDEO_CAMERA_SPEC: VisualPromptSectionSpec = {
  key: 'camera',
  enTag: 'Camera & Cinematography',
  zhTag: '镜头与运镜',
  group: 'creative',
  placeholder: '景别（特写/近景/中景/远景）、机位角度、景深焦段与连贯运镜轨迹（慢推、横移、环绕、固定等）',
  rows: 2,
  aliases: ['Camera & Movement', 'Cinematography', '运镜与镜头', '摄影与运镜'],
}

const VIDEO_SCENE_SPEC: VisualPromptSectionSpec = {
  key: 'scene',
  enTag: 'Scene & Environment',
  zhTag: '场景与空间',
  group: 'creative',
  placeholder: '前中后景层次、建筑与地形纹理、天气雾气、道具陈设与环境动态（飘雪、微风、浮尘等），支持 @ 关联参考图',
  rows: 3,
  aliases: ['场景与环境', 'Environment & Props'],
}

const VIDEO_SUBJECT_SPEC: VisualPromptSectionSpec = {
  key: 'subject',
  enTag: 'Subject & Appearance',
  zhTag: '主体与外观',
  group: 'creative',
  placeholder: '出场角色、真身器物或核心视觉主体的五官发型、分层服饰材质与站位关系，输入 @ 可关联 @Picture1 / @FirstFrame 或章节资产',
  rows: 3,
  aliases: ['Subject & Character', '角色与外观', '主体与角色'],
}

const VIDEO_ACTION_SPEC: VisualPromptSectionSpec = {
  key: 'action',
  enTag: 'Action & Choreography',
  zhTag: '秒级动作编排',
  group: 'creative',
  placeholder: '按时间分段编排可见物理动作（如 0-2s / 2-5s / 5-8s）：重心转换、手部交互、衣袂发丝惯性与首尾帧过渡动作',
  rows: 4,
  aliases: ['Motion & Choreography', '动作编排', '动作与节奏'],
}

const VIDEO_EXPRESSION_SPEC: VisualPromptSectionSpec = {
  key: 'expression',
  enTag: 'Expression & Gaze',
  zhTag: '神态与微表情',
  group: 'creative',
  placeholder: '眉眼细微变化、瞳孔聚焦、视线转移、咬颌/口型微动与情绪递进（非人形器物可描述微光脉动或表面涟漪）',
  rows: 2,
  aliases: ['Facial Expression & Gaze', '微表情与视线', '表情与神态'],
}

const VIDEO_VFX_SPEC: VisualPromptSectionSpec = {
  key: 'vfx',
  enTag: 'Lighting & VFX',
  zhTag: '光影与特效',
  group: 'creative',
  placeholder: '主光/轮廓光方向、冷暖对比、光斑粒子、灵力符文、碎裂折射等特效细节，并强调无字幕、无水印、无文字',
  rows: 3,
  aliases: ['Lighting, Color & VFX', 'VFX & Lighting', '特效与光影', '光照与特效'],
}

const VIDEO_AUDIO_SPEC: VisualPromptSectionSpec = {
  key: 'audio',
  enTag: 'Audio & SFX',
  zhTag: '环境音与音效',
  group: 'creative',
  placeholder: '环境底噪与按时间触发的关键音效/拟音（如雨声、符文嗡鸣、玻璃碎裂），输入 @ 可关联 @Audio1 参考音频',
  rows: 2,
  aliases: ['Sound & SFX', '声音与音效', '音效与氛围'],
}

const VIDEO_DIALOGUE_SPEC: VisualPromptSectionSpec = {
  key: 'dialogue',
  enTag: 'Dialogue & Voice',
  zhTag: '对白与声线',
  group: 'creative',
  placeholder: '说话者（口型同步/画外音）、声线音色、情绪语速，并用双引号原样保留中文台词；无对白请写 No spoken dialogue.',
  rows: 2,
  aliases: ['Dialogue & Lip-Sync', '对白与口型', '台词与声线'],
}

/** 全部 9 类 AssetVisualKind 与 9 模块视频提示词对应的分模块定义（顺序即模型最佳权重顺序）。 */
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
      enTag: 'Face & Profile',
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
      enTag: 'Face & Identity',
      zhTag: '样貌与身份',
      placeholder: '锁定六格同一角色骨相、肤色、眼型瞳色、特征标记',
      rows: 2,
    },
    HAIR_SPEC,
    {
      ...COSTUME_SPEC,
      enTag: 'Collar & Accessories',
      zhTag: '领口与配饰',
      placeholder: '锁定六格一致的内外衣领层次、肩部披帛与耳饰配色',
      rows: 2,
    },
    {
      key: 'expressions',
      enTag: 'Expressions',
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
      enTag: 'State & Pose',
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
      enTag: 'Environment & Props',
      zhTag: '环境与陈设',
      group: 'creative',
      placeholder: '贴合剧情的建筑、地形、天气、植被与随身/周边道具质感',
      rows: 3,
      aliases: ['Environmental Storytelling', '场景环境', '环境'],
    },
    {
      key: 'lighting',
      enTag: 'Atmosphere & Lighting',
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
      placeholder: '宽幅建筑/景观定场概念图、严格空镜无人、相机高度与空间尺度',
    },
    ART_STYLE_SPEC,
    {
      key: 'space',
      enTag: 'Spatial Layout',
      zhTag: '空间纵深',
      group: 'creative',
      placeholder: '前景框景元素、中景主体建筑/核心空间、远景地平线与山川延展',
      rows: 3,
      aliases: ['Three-Layer Spatial Depth', '空间布局'],
    },
    {
      key: 'architecture',
      enTag: 'Architecture & Props',
      zhTag: '建筑与陈设',
      group: 'creative',
      placeholder: '建筑制式、屋檐墙体院落、室内陈设、植被与叙事性地标',
      rows: 3,
      aliases: ['建筑', '建筑结构'],
    },
    {
      key: 'materials',
      enTag: 'Materials & Weathering',
      zhTag: '材质与年代感',
      group: 'creative',
      placeholder: '青苔石阶、斑驳墙皮、氧化铜器、陈旧木纹、裂石与浮尘等真实质感',
      rows: 2,
      aliases: ['Surface Materials', '材质'],
    },
    {
      key: 'lighting',
      enTag: 'Weather & Lighting',
      zhTag: '天气与光影色调',
      group: 'creative',
      placeholder: '具体时段、天气、主光方向、投影、空气透视与主辅色彩基调',
      rows: 3,
      aliases: ['Time of Day & Lighting', '光影', '光照与氛围'],
    },
    {
      key: 'purity',
      enTag: 'Scene Purity',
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
      enTag: 'Form & Construction',
      zhTag: '造型与结构',
      group: 'creative',
      placeholder: '整体几何轮廓、物理尺寸感、边缘厚度、对称/残缺与接口构件',
      rows: 3,
      aliases: ['Object Form', '造型', '器物结构'],
    },
    {
      key: 'details',
      enTag: 'Motifs & Details',
      zhTag: '纹饰与细节',
      group: 'creative',
      placeholder: '表面浮雕铭文、符纹、细密裂纹、缺口与微距特写呈现的工艺拓扑',
      rows: 3,
      aliases: ['Details', '纹饰', '细节特征'],
    },
    {
      key: 'materials',
      enTag: 'Materials & Aging',
      zhTag: '材质与做旧',
      group: 'creative',
      placeholder: '青灰氧化铜、老漆、磨旧皮革、锻钢等真实材质触感与年代包浆',
      rows: 2,
      aliases: ['Materials', '材质', '做旧质感'],
    },
    WHITE_STUDIO_SPEC,
  ],
  [VIDEO_PROMPT_SCHEMA_KEY]: [
    VIDEO_STYLE_SPEC,
    VIDEO_CAMERA_SPEC,
    VIDEO_SCENE_SPEC,
    VIDEO_SUBJECT_SPEC,
    VIDEO_ACTION_SPEC,
    VIDEO_EXPRESSION_SPEC,
    VIDEO_VFX_SPEC,
    VIDEO_AUDIO_SPEC,
    VIDEO_DIALOGUE_SPEC,
  ],
})

const SECTION_LINE_REGEX = /^\s*(?:\[([A-Za-z][A-Za-z0-9 &/\-]{1,40})\]|【([^】\r\n]{1,24})】)\s*[:：-]?\s*(.*)$/

function normalizeTag(tag: string): string {
  return tag.trim().toLowerCase().replace(/\s+/g, ' ')
}

/** 返回指定视觉类型对应的标准模块定义；未知类型回退至 FRONT。 */
export function getVisualPromptSchema(visualKind?: string | null): VisualPromptSectionSpec[] {
  if (!visualKind) return VISUAL_SCHEMAS.FRONT
  return VISUAL_SCHEMAS[visualKind] ?? VISUAL_SCHEMAS.FRONT
}

/** 将英文或中文分模块提示词解析为结构化键值，保留未识别的自定义标签行以防内容丢失。 */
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
    tagToKey.set(normalizeTag(spec.enTag), spec.key)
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
      const resolvedKey = tagToKey.get(normalizeTag(label))
      if (resolvedKey) {
        matchedCount += 1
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

  const structured = matchedCount >= 2 || (matchedCount === 1 && leadingOrphanLines === 0)
  return { structured, empty: false, values, extras }
}

/** 按指定视觉类型与语言将各模块序列化回标准多行文本，空模块自动省略。 */
export function serializeModularPrompt(
  values: Record<string, string>,
  visualKind: string | null | undefined,
  lang: PromptLanguage,
  extras: ExtraPromptSection[] = [],
): string {
  const schema = getVisualPromptSchema(visualKind)
  const lines: string[] = []
  for (const spec of schema) {
    const body = (values[spec.key] ?? '').replace(/\s*\r?\n\s*/g, ' ').trim()
    if (!body) continue
    lines.push(lang === 'ZH' ? `【${spec.zhTag}】${body}` : `[${spec.enTag}] ${body}`)
  }
  for (const extra of extras) {
    const body = extra.value.replace(/\s*\r?\n\s*/g, ' ').trim()
    if (!body) continue
    lines.push(lang === 'ZH' ? `【${extra.label}】${body}` : `[${extra.label}] ${body}`)
  }
  return lines.join('\n')
}

/** 计算中文草稿相对于基线中文发生变动的模块键列表（用于卡片脏标记和局部回译）。 */
export function findDirtySectionKeys(
  baselineZh: string | null | undefined,
  editedZh: string | null | undefined,
  visualKind?: string | null,
): string[] {
  const base = parseModularPrompt(baselineZh, visualKind)
  const next = parseModularPrompt(editedZh, visualKind)
  if (!next.structured && !next.empty) {
    return []
  }
  const schema = getVisualPromptSchema(visualKind)
  return schema
    .map((spec) => spec.key)
    .filter((key) => (base.values[key] ?? '').trim() !== (next.values[key] ?? '').trim())
}

/** 局部中译英合并计划：只把发生改动且非空的模块送去翻译，其余模块 100% 保持原英文不动。 */
export function planPartialChineseSync(
  baselineEn: string,
  baselineZh: string,
  editedZh: string,
  visualKind?: string | null,
): {
  canPartialSync: boolean
  enParsed: ParsedModularPrompt
  zhParsed: ParsedModularPrompt
  dirtyKeys: string[]
  toTranslate: Array<{ key: string; zhText: string }>
} {
  const enParsed = parseModularPrompt(baselineEn, visualKind)
  const baseZhParsed = parseModularPrompt(baselineZh, visualKind)
  const zhParsed = parseModularPrompt(editedZh, visualKind)

  // 若原英文未分模块、修改后的中文未分模块，或存在自定义未命名扩展行，回退至全文翻译保证绝对保真
  const canPartialSync = enParsed.structured
    && zhParsed.structured
    && enParsed.extras.length === 0
    && zhParsed.extras.length === 0
    && baseZhParsed.extras.length === 0

  if (!canPartialSync) {
    return { canPartialSync: false, enParsed, zhParsed, dirtyKeys: [], toTranslate: [] }
  }

  const schema = getVisualPromptSchema(visualKind)
  const dirtyKeys = schema
    .map((spec) => spec.key)
    .filter((key) => (baseZhParsed.values[key] ?? '').trim() !== (zhParsed.values[key] ?? '').trim())

  const toTranslate = dirtyKeys
    .map((key) => ({ key, zhText: (zhParsed.values[key] ?? '').trim() }))
    .filter((item) => Boolean(item.zhText))

  return { canPartialSync: true, enParsed, zhParsed, dirtyKeys, toTranslate }
}

/** 清理单个模块译文可能意外附带的方括号/中文标签前缀，避免局部拼回时产生双标签。 */
export function stripLeadingSectionTag(text: string): string {
  const normalized = text.replace(/\s*\r?\n\s*/g, ' ').trim()
  const match = SECTION_LINE_REGEX.exec(normalized)
  if (!match) return normalized
  return (match[3] ?? '').trim()
}

/** 将局部翻译好的模块英文回填进原有英文模块映射并重排输出。 */
export function applyTranslatedSections(
  baselineEnValues: Record<string, string>,
  dirtyKeys: string[],
  translatedByKey: Record<string, string>,
  visualKind?: string | null,
): string {
  const merged: Record<string, string> = { ...baselineEnValues }
  for (const key of dirtyKeys) {
    merged[key] = stripLeadingSectionTag(translatedByKey[key] ?? '')
  }
  return serializeModularPrompt(merged, visualKind, 'EN')
}

const VIDEO_PICTURE_MENTION_RE = /(?<![A-Za-z0-9_.])@(?:picture\s*([1-9]\d*)|图\s*([1-9]\d*))(?![A-Za-z0-9_])/gi
const VIDEO_AUDIO_MENTION_RE = /(?<![A-Za-z0-9_.])@(?:audio\s*([1-9]\d*)|音频\s*([1-9]\d*))(?![A-Za-z0-9_])/gi
const VIDEO_FIRST_FRAME_MENTION_RE = /(?<![A-Za-z0-9_.])@(?:first[-_\s]?frame(?![A-Za-z0-9_])|首帧)/gi
const VIDEO_LAST_FRAME_MENTION_RE = /(?<![A-Za-z0-9_.])@(?:last[-_\s]?frame(?![A-Za-z0-9_])|尾帧)/gi

/**
 * 将分模块视频提示词编译为最终送给下游视频模型（Agnes）的完整连贯提示词预览（与后端 VisualPromptFormatter.toVideoProviderPrompt 严格一致）：
 * - 剥离规范的 [Section] / 【模块】 行首标签；
 * - 英文视图下将 @PictureN / @图N 转为 <Picture N>，@AudioN / @音频N 转为 <Audio N>，
 *   @FirstFrame / @首帧 转为 the starting frame，@LastFrame / @尾帧 转为 the ending frame。
 */
export function formatVideoProviderPrompt(
  rawPrompt: string | null | undefined,
  lang: PromptLanguage = 'EN',
): string {
  const raw = (rawPrompt ?? '').trim()
  if (!raw) return ''

  const parsed = parseModularPrompt(raw, VIDEO_PROMPT_SCHEMA_KEY)
  let flattened = raw
  if (parsed.structured) {
    const schema = getVisualPromptSchema(VIDEO_PROMPT_SCHEMA_KEY)
    const segments: string[] = []
    for (const spec of schema) {
      const body = (parsed.values[spec.key] ?? '').replace(/\s*\r?\n\s*/g, ' ').trim()
      if (body) segments.push(body)
    }
    for (const extra of parsed.extras) {
      const body = extra.value.replace(/\s*\r?\n\s*/g, ' ').trim()
      if (body) segments.push(body)
    }
    flattened = segments.join(' ').trim()
  }

  const isChinese = lang === 'ZH' || isLikelyChinesePrompt(flattened)

  return flattened
    .replace(VIDEO_PICTURE_MENTION_RE, (_, enIdx, zhIdx) => `<Picture ${enIdx || zhIdx}>`)
    .replace(VIDEO_AUDIO_MENTION_RE, (_, enIdx, zhIdx) => `<Audio ${enIdx || zhIdx}>`)
    .replace(VIDEO_FIRST_FRAME_MENTION_RE, isChinese ? '首帧画面' : 'the starting frame')
    .replace(VIDEO_LAST_FRAME_MENTION_RE, isChinese ? '尾帧画面' : 'the ending frame')
    .trim()
}
