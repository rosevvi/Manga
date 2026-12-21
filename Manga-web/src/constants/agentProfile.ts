import { CREATIVE_TOOL_LABEL } from './creative'
import type { JsonSchemaObject, JsonSchemaProperty } from '@/types/agentProfile'

/** 配置状态与固定角色族对应后端协议，专业 Agent 标识由数据库返回。 */
export const AGENT_VERSION_STATUS = Object.freeze({ DRAFT: 'DRAFT', PUBLISHED: 'PUBLISHED' } as const)
/** 界面权限判断只决定入口可见性，后端仍独立鉴权。 */
export const AGENT_ADMIN_ROLE = 'ADMIN'
/** 控制台管理入口标识。 */
export const AGENT_PROFILE_NAV = 'agent-profiles'
/** 管理审计页长度，与服务端固定分页保持一致。 */
export const AGENT_AUDIT_PAGE_SIZE = 50
/** 由表单草稿流程直接调用的内置单轮角色。 */
export const PROMPT_DESIGNER_ROLE = 'prompt_designer'
/** 由镜头导演演出流程直接调用的内置视觉演出导演角色。 */
export const STAGING_DIRECTOR_ROLE = 'staging_director'
/** 由剧本资产解析与手动优化流程直接调用的内置美术概念设计师角色。 */
export const ASSET_CONCEPT_DESIGNER_ROLE = 'asset_concept_designer'
/** 判断角色族是否属于单轮无工具文本起草角色（提示词设计师 / 视觉演出导演 / 美术概念设计师）。 */
export function isSingleTurnDraftRole(role?: string | null): boolean {
  return role === PROMPT_DESIGNER_ROLE
    || role === STAGING_DIRECTOR_ROLE
    || role === ASSET_CONCEPT_DESIGNER_ROLE
}
/** 固定业务角色族；新增专业定义不需要新增角色。 */
export const AGENT_ROLE_LABEL: Readonly<Record<string, string>> = Object.freeze({
  manga_director: '创作导演',
  script_parser: '分析专家',
  chapter_asset_extractor: '章节资产识别师',
  [PROMPT_DESIGNER_ROLE]: '提示词设计师',
  [STAGING_DIRECTOR_ROLE]: '视觉演出导演',
  [ASSET_CONCEPT_DESIGNER_ROLE]: '美术概念设计师',
  script_writer: '剧本编剧',
  storyboard_director: '分镜导演',
  continuity_reviewer: '连续性评审师',
})
/** 章节资产识别能力绑定导入任务。 */
export const IMPORT_ASSET_TOOLS = new Set(['read_chapter_asset_context', 'register_chapter_assets'])
/** 管理员可配置的模型选择策略。 */
export const AGENT_MODEL_SELECTION_LABEL: Readonly<Record<string, string>> = Object.freeze({
  USER_DEFAULT: '用户默认模型',
  USER_SELECTABLE: '用户可选模型',
  INHERIT_PARENT: '仅继承父模型（Worker）',
})
/** 可配置预算字段与显示名。 */
export const AGENT_BUDGET_LABEL: Readonly<Record<string, string>> = Object.freeze({
  maxSteps: 'Run 最大步骤数',
  maxDepth: '最大深度',
  maxParallel: '最大并行数',
  maxRepairRounds: '最大返修轮数',
  maxInvocations: '模型执行次数上限',
  maxReservedTurns: '累计推理轮数预留',
})
/** 内置 Agent 的中文兜底名称，后端返回 displayName 时优先使用后端值。 */
export const AGENT_PROFILE_FALLBACK_LABEL: Readonly<Record<string, string>> = Object.freeze({
  manga_director: '项目管理助手',
  script_parser: '剧本解析师',
  chapter_asset_extractor: '章节资产识别师',
  [PROMPT_DESIGNER_ROLE]: '提示词设计师',
  [STAGING_DIRECTOR_ROLE]: '视觉演出导演',
  [ASSET_CONCEPT_DESIGNER_ROLE]: '美术概念设计师',
  script_writer: '剧本编剧',
  storyboard_director: '分镜导演',
  continuity_reviewer: '连续性评审师',
})
/** 业务权限显示名称。 */
export const AGENT_PERMISSION_LABEL: Readonly<Record<string, string>> = Object.freeze({
  READ_ONLY: '只读',
  PROPOSE_CHANGES: '可提交审批提案',
  AUTOMATION: '自动任务',
})
/** 业务权限紧凑徽章文案。 */
export const AGENT_PERMISSION_SHORT_LABEL: Readonly<Record<string, string>> = Object.freeze({
  READ_ONLY: '只读',
  PROPOSE_CHANGES: '提案',
  AUTOMATION: '自动',
})
/** 平台已注册能力的中文显示名称，统一供能力白名单与能力目录使用。 */
export const AGENT_CAPABILITY_LABEL: Readonly<Record<string, string>> = Object.freeze({
  ...CREATIVE_TOOL_LABEL,
  submit_creative_step_result: '提交协作步骤结果',
})

export interface AgentCapabilityOption {
  name: string
  description: string
  requiredPermission: string
  schemaFingerprint: string
  readOnly?: boolean
  concurrencySafe?: boolean
  implementationVersion?: number
}

export interface SchemaParameterRow {
  name: string
  type: string
  required: boolean
  description: string
  constraints: string[]
}

/** 优先返回服务端保存的中文 displayName，否则回退内置中文名或角色族名称。 */
export function agentDisplayName(
  profile?: { profileId?: string | null; displayName?: string | null; role?: string | null } | null,
): string {
  const custom = profile?.displayName?.trim()
  if (custom) return custom
  const id = profile?.profileId?.trim() || ''
  if (id && AGENT_PROFILE_FALLBACK_LABEL[id]) return AGENT_PROFILE_FALLBACK_LABEL[id]
  const role = profile?.role?.trim() || ''
  if (role && AGENT_ROLE_LABEL[role]) return AGENT_ROLE_LABEL[role]
  return id || '未命名 Agent'
}

/** 将稳定工具编码映射为简洁可读的中文能力名称。 */
export function capabilityDisplayName(code?: string | null): string {
  const normalized = code?.trim() || ''
  if (!normalized) return '未命名能力'
  return AGENT_CAPABILITY_LABEL[normalized] || normalized
}

/** 解析 JSON Schema 顶层属性，生成供能力详情页展示的参数契约行。 */
export function extractSchemaParameters(inputSchema: JsonSchemaObject | null | undefined): SchemaParameterRow[] {
  const properties = inputSchema?.properties
  if (!properties || typeof properties !== 'object' || Array.isArray(properties)) return []
  const requiredSet = new Set<string>(
    Array.isArray(inputSchema?.required) ? inputSchema.required.map(String) : [],
  )
  return Object.entries(properties).map(([name, raw]) => {
    const spec: JsonSchemaProperty = raw && typeof raw === 'object' ? raw : {}
    const type = formatSchemaType(spec)
    const constraints: string[] = []
    if (Array.isArray(spec.enum) && spec.enum.length > 0) {
      constraints.push(`可选值：${spec.enum.map(String).join(' / ')}`)
    }
    if (spec.minimum != null || spec.maximum != null) {
      const bounds = [
        spec.minimum != null ? `≥ ${spec.minimum}` : null,
        spec.maximum != null ? `≤ ${spec.maximum}` : null,
      ].filter(Boolean).join('，')
      if (bounds) constraints.push(`范围：${bounds}`)
    }
    if (spec.minLength != null || spec.maxLength != null) {
      const bounds = [
        spec.minLength != null ? `最短 ${spec.minLength}` : null,
        spec.maxLength != null ? `最长 ${spec.maxLength}` : null,
      ].filter(Boolean).join('，')
      if (bounds) constraints.push(`长度：${bounds}`)
    }
    if (spec.minItems != null || spec.maxItems != null) {
      const bounds = [
        spec.minItems != null ? `至少 ${spec.minItems} 项` : null,
        spec.maxItems != null ? `最多 ${spec.maxItems} 项` : null,
      ].filter(Boolean).join('，')
      if (bounds) constraints.push(`数量：${bounds}`)
    }
    if (spec.default !== undefined) {
      constraints.push(`默认：${typeof spec.default === 'object' ? JSON.stringify(spec.default) : String(spec.default)}`)
    }
    return {
      name,
      type,
      required: requiredSet.has(name),
      description: typeof spec.description === 'string' ? spec.description : '',
      constraints,
    }
  })
}

function formatSchemaType(spec: JsonSchemaProperty): string {
  if (Array.isArray(spec.type)) return spec.type.join(' | ')
  if (spec.type === 'array') {
    const itemType = spec.items && typeof spec.items === 'object' ? formatSchemaType(spec.items) : 'any'
    return `${itemType}[]`
  }
  if (spec.type === 'object') {
    const count = spec.properties && typeof spec.properties === 'object' ? Object.keys(spec.properties).length : 0
    return count > 0 ? `object (${count} 字段)` : 'object'
  }
  if (typeof spec.type === 'string') return spec.type
  if (Array.isArray(spec.enum)) return 'enum'
  return 'any'
}

/** 审计操作的业务说明。 */
export const AGENT_ACTION_LABEL: Readonly<Record<string, string>> = Object.freeze({
  INITIALIZED: '初始化',
  CREATED: '创建',
  DRAFT_CREATED: '新建草稿',
  DRAFT_UPDATED: '修改草稿',
  PUBLISHED: '发布',
  ROLLED_BACK: '回滚',
  ENABLED: '启用',
  DISABLED: '禁用',
})

export interface AgentDefinitionDraft {
  schemaVersion: number
  role: string
  displayName: string
  description: string
  systemPrompt: string
  capabilities: string[]
  permissionPolicy: string
  maxTurns: number
  model: {
    selection: string
    providers: string[]
    models: string[]
  }
  budget: {
    maxSteps: number
    maxDepth: number
    maxParallel: number
    maxRepairRounds: number
    maxInvocations: number
    maxReservedTurns: number
  }
}

/** 默认新专业配置不具有业务写入权限。 */
export function newAgentDefinition(): AgentDefinitionDraft {
  return {
    schemaVersion: 1,
    role: 'script_parser',
    displayName: '',
    description: '',
    systemPrompt: '',
    capabilities: ['get_project_overview', 'get_script_structure', 'get_chapter_content'],
    permissionPolicy: 'READ_ONLY',
    maxTurns: 8,
    model: { selection: 'USER_SELECTABLE', providers: [], models: [] },
    budget: {
      maxSteps: 32,
      maxDepth: 3,
      maxParallel: 3,
      maxRepairRounds: 2,
      maxInvocations: 24,
      maxReservedTurns: 256,
    },
  }
}
