export type ParsedAssetConceptKind = 'CHARACTER' | 'SCENE' | 'PROP' | 'ASSET'

export interface AssetConceptSubBlock {
  tag?: string
  body: string
}

export interface AssetConceptSection {
  key: string
  label: string
  raw: string
  subBlocks: AssetConceptSubBlock[]
}

export interface ParsedAssetConceptResult {
  displayName: string
  kind: ParsedAssetConceptKind
  kindLabel: string
  roleLabel?: string
  ageGroup?: string
  sections: AssetConceptSection[]
  prettyJson: string
  copyMarkdown: string
}

export interface ModularTextBlock {
  tag: string
  body: string
}

export interface ParsedWorldBibleTopologyItem {
  sceneName: string
  parentSceneName?: string
  spatialRelation?: string
}

export interface ParsedWorldVisualBibleResult {
  sections: AssetConceptSection[]
  sceneTopology: ParsedWorldBibleTopologyItem[]
  prettyJson: string
  copyMarkdown: string
}

const WORLD_BIBLE_SECTION_SPECS: ReadonlyArray<{ key: string; label: string }> = [
  { key: 'renderingMedium', label: '渲染介质与技法铁律' },
  { key: 'colorScript', label: '全局色彩脚本与光影基调' },
  { key: 'architectureMaterials', label: '建筑与人造物材质辞典' },
  { key: 'natureLandscape', label: '自然地貌与植被规范' },
  { key: 'avoidRules', label: '全局美术排斥项' },
]

const ASSET_FIELD_KEYS = [
  'displayName',
  'overview',
  'roleLabel',
  'identityDescription',
  'ageGroup',
  'appearanceDescription',
  'costumeDescription',
  'locationDescription',
  'environmentDescription',
  'lightingDescription',
  'materialDescription',
] as const

const ASSET_SECTION_SPECS: ReadonlyArray<{ key: string; label: string }> = [
  { key: 'overview', label: '资产概述' },
  { key: 'identityDescription', label: '身份背景' },
  { key: 'appearanceDescription', label: '外观特征' },
  { key: 'costumeDescription', label: '服饰风格' },
  { key: 'locationDescription', label: '地理位置' },
  { key: 'environmentDescription', label: '环境与空间' },
  { key: 'lightingDescription', label: '光影与氛围' },
  { key: 'materialDescription', label: '结构与材质' },
]

const KIND_LABELS: Record<ParsedAssetConceptKind, string> = {
  CHARACTER: '角色概念',
  SCENE: '场景概念',
  PROP: '道具概念',
  ASSET: '资产概念',
}

/** 将包含多个【子形态/分段标签】的文本拆分为独立子块，便于卡片分栏高亮展示。 */
export function splitInlineSubBlocks(raw: string): AssetConceptSubBlock[] {
  const trimmed = raw.trim()
  if (!trimmed) return []
  const matches = [...trimmed.matchAll(/【([^【】]{1,24})】/g)]
  if (matches.length === 0) {
    return [{ body: trimmed }]
  }
  const blocks: AssetConceptSubBlock[] = []
  const firstIndex = matches[0].index ?? 0
  if (firstIndex > 0) {
    const leading = trimmed.slice(0, firstIndex).trim()
    if (leading) blocks.push({ body: leading })
  }
  for (let i = 0; i < matches.length; i++) {
    const match = matches[i]
    const tag = match[1].trim()
    const bodyStart = (match.index ?? 0) + match[0].length
    const bodyEnd = i + 1 < matches.length ? (matches[i + 1].index ?? trimmed.length) : trimmed.length
    const body = trimmed.slice(bodyStart, bodyEnd).replace(/^[\s：:]+/, '').trim()
    if (body) {
      blocks.push({ tag, body })
    }
  }
  return blocks.length > 0 ? blocks : [{ body: trimmed }]
}

/** 解析美术概念设计师产出的扁平 JSON，过滤空字段并构造可读结构视图。 */
export function parseAssetConceptResult(rawValue?: string | null): ParsedAssetConceptResult | null {
  const trimmed = rawValue?.trim()
  if (!trimmed || !trimmed.startsWith('{') || !trimmed.endsWith('}')) return null
  let parsed: unknown
  try {
    parsed = JSON.parse(trimmed)
  } catch {
    return null
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null
  const record = parsed as Record<string, unknown>
  const hasKnownKey = ASSET_FIELD_KEYS.some((key) => typeof record[key] === 'string' && String(record[key]).trim().length > 0)
  if (!hasKnownKey) return null

  const str = (key: string): string => (typeof record[key] === 'string' ? record[key].trim() : '')
  const displayName = str('displayName') || '未命名资产'
  const roleLabel = str('roleLabel') || undefined
  const ageGroup = str('ageGroup') || undefined

  let kind: ParsedAssetConceptKind = 'ASSET'
  if (str('appearanceDescription') || str('costumeDescription') || str('identityDescription') || roleLabel || ageGroup) {
    kind = 'CHARACTER'
  } else if (str('locationDescription') || str('environmentDescription') || str('lightingDescription')) {
    kind = 'SCENE'
  } else if (str('materialDescription')) {
    kind = 'PROP'
  }

  const sections: AssetConceptSection[] = []
  for (const spec of ASSET_SECTION_SPECS) {
    const value = str(spec.key)
    if (!value) continue
    sections.push({
      key: spec.key,
      label: spec.label,
      raw: value,
      subBlocks: splitInlineSubBlocks(value),
    })
  }
  if (sections.length === 0) return null

  const metaLine = [KIND_LABELS[kind], roleLabel, ageGroup].filter(Boolean).join(' · ')
  const copyLines = [
    `# ${displayName}${metaLine ? `（${metaLine}）` : ''}`,
    ...sections.map((section) => `## ${section.label}\n${section.raw}`),
  ]

  return {
    displayName,
    kind,
    kindLabel: KIND_LABELS[kind],
    roleLabel,
    ageGroup,
    sections,
    prettyJson: JSON.stringify(record, null, 2),
    copyMarkdown: copyLines.join('\n\n'),
  }
}

/** 解析《世界美术圣经》结构化 JSON，渲染 5 维规范与场景空间拓扑摘要。 */
export function parseWorldVisualBibleResult(rawValue?: string | null): ParsedWorldVisualBibleResult | null {
  const trimmed = rawValue?.trim()
  if (!trimmed || !trimmed.startsWith('{') || !trimmed.endsWith('}')) return null
  let parsed: unknown
  try {
    parsed = JSON.parse(trimmed)
  } catch {
    return null
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null
  const record = parsed as Record<string, unknown>
  const hasBibleKey = WORLD_BIBLE_SECTION_SPECS.some(
    (spec) => typeof record[spec.key] === 'string' && String(record[spec.key]).trim().length > 0,
  )
  if (!hasBibleKey) return null

  const sections: AssetConceptSection[] = []
  for (const spec of WORLD_BIBLE_SECTION_SPECS) {
    const value = typeof record[spec.key] === 'string' ? String(record[spec.key]).trim() : ''
    if (!value) continue
    sections.push({
      key: spec.key,
      label: spec.label,
      raw: value,
      subBlocks: splitInlineSubBlocks(value),
    })
  }
  if (sections.length === 0) return null

  const sceneTopology: ParsedWorldBibleTopologyItem[] = []
  if (Array.isArray(record.sceneTopology)) {
    for (const rawItem of record.sceneTopology) {
      if (!rawItem || typeof rawItem !== 'object' || Array.isArray(rawItem)) continue
      const item = rawItem as Record<string, unknown>
      const sceneName = typeof item.sceneName === 'string' ? item.sceneName.trim() : ''
      if (!sceneName) continue
      const parentSceneName = typeof item.parentSceneName === 'string' ? item.parentSceneName.trim() : ''
      const spatialRelation = typeof item.spatialRelation === 'string' ? item.spatialRelation.trim() : ''
      sceneTopology.push({
        sceneName,
        parentSceneName: parentSceneName || undefined,
        spatialRelation: spatialRelation || undefined,
      })
    }
  }

  const copyLines = [
    '# 世界美术圣经',
    ...sections.map((section) => `## ${section.label}\n${section.raw}`),
    ...(sceneTopology.length > 0
      ? [
          '## 场景空间拓扑',
          ...sceneTopology.map((item) => {
            const parent = item.parentSceneName ? `（归属：${item.parentSceneName}）` : '（顶层/母场景）'
            return `- ${item.sceneName}${parent}${item.spatialRelation ? `：${item.spatialRelation}` : ''}`
          }),
        ]
      : []),
  ]

  return {
    sections,
    sceneTopology,
    prettyJson: JSON.stringify(record, null, 2),
    copyMarkdown: copyLines.join('\n\n'),
  }
}

/** 解析【中文模块】或 [English Section] 分行结构化文本（适用于导演演出方案与分模块提示词）。 */
export function parseModularTextBlocks(rawValue?: string | null): ModularTextBlock[] | null {
  const trimmed = rawValue?.trim()
  if (!trimmed) return null
  const lines = trimmed.split(/\r?\n/).map((line) => line.trim()).filter(Boolean)
  if (lines.length < 2) return null

  const blocks: ModularTextBlock[] = []
  for (const line of lines) {
    const zhMatch = line.match(/^【([^【】]{1,24})】\s*(.*)$/)
    if (zhMatch) {
      blocks.push({ tag: zhMatch[1].trim(), body: zhMatch[2].replace(/^[\s：:]+/, '').trim() })
      continue
    }
    const enMatch = line.match(/^\[([^\[\]]{2,40})\]\s*(.*)$/)
    if (enMatch) {
      blocks.push({ tag: enMatch[1].trim(), body: enMatch[2].replace(/^[\s:]+/, '').trim() })
      continue
    }
    if (blocks.length > 0) {
      blocks[blocks.length - 1].body = `${blocks[blocks.length - 1].body}\n${line}`.trim()
    } else {
      return null
    }
  }
  return blocks.length >= 2 ? blocks : null
}

/** 计算可读任务耗时文案（如 42s、1m 15s）。 */
export function formatRunDuration(startedAt?: string | null, finishedAt?: string | null): string | null {
  if (!startedAt || !finishedAt) return null
  const start = Date.parse(startedAt)
  const end = Date.parse(finishedAt)
  if (!Number.isFinite(start) || !Number.isFinite(end) || end < start) return null
  const totalSeconds = Math.max(1, Math.round((end - start) / 1000))
  if (totalSeconds < 60) return `${totalSeconds}s`
  const minutes = Math.floor(totalSeconds / 60)
  const seconds = totalSeconds % 60
  return seconds > 0 ? `${minutes}m ${seconds}s` : `${minutes}m`
}
