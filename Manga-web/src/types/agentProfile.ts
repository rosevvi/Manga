import type { AgentCapabilityOption, AgentDefinitionDraft } from '@/constants/agentProfile'

export interface AssistantModelOption {
  configId: number
  name: string
  model: string
  assistantDefault: boolean
}

export interface AgentModelPreference {
  profileKey: string
  configId: number | null
}

export interface AgentModelSetting extends AgentModelPreference {
  displayName: string
  description: string
  availableConfigIds: number[]
}

/** JSON Schema 单字段规范对象，替代宽松的 `Record<string, any>`。 */
export interface JsonSchemaProperty {
  type?: string | string[]
  description?: string
  enum?: unknown[]
  minimum?: number
  maximum?: number
  minLength?: number
  maxLength?: number
  minItems?: number
  maxItems?: number
  default?: unknown
  items?: JsonSchemaProperty
  properties?: Record<string, JsonSchemaProperty>
  required?: string[]
  [key: string]: unknown
}

/** 顶层 JSON Schema 契约结构。 */
export interface JsonSchemaObject extends JsonSchemaProperty {
  properties?: Record<string, JsonSchemaProperty>
  required?: string[]
}

/** 管理员控制台中的 Agent 身份摘要（对应后端 AgentProfileApi.Summary）。 */
export interface AgentProfileSummary {
  profileId: string
  displayName?: string | null
  role?: string | null
  description?: string | null
  capabilities?: string[]
  builtIn: boolean
  enabled: boolean
  activeVersion?: number | null
  lastVersion: number
  revision: number
  updatedAt?: string | null
  updatedBy?: string | null
}

/** Agent 版本列表摘要项（对应后端 AgentProfileApi.VersionSummary）。 */
export interface AgentVersionSummary {
  version: number
  status: 'DRAFT' | 'PUBLISHED' | string
  fingerprint?: string | null
  publishedAt?: string | null
  updatedBy?: string | null
}

/** Agent 聚合详情响应（对应后端 AgentProfileApi.Detail）。 */
export interface AgentProfileDetail {
  profile: AgentProfileSummary
  versions: AgentVersionSummary[]
}

/** Agent 精确版本完整定义（对应后端 AgentProfileApi.Version）。 */
export interface AgentVersionDetail {
  profileId: string
  version: number
  status: 'DRAFT' | 'PUBLISHED' | string
  definition: AgentDefinitionDraft
  fingerprint: string
  publishedAt?: string | null
  publishedBy?: string | null
  updatedBy?: string | null
}

/** Agent 变更审计记录条目（对应后端 AgentProfileApi.Audit）。 */
export interface AgentAuditEntry {
  id: number
  version?: number | null
  action: string
  previousActiveVersion?: number | null
  activeVersion?: number | null
  revision: number
  comment?: string | null
  at: string
  actor: string
}

/** Agent 只读编译预览结果（对应后端 AgentProfileApi.Preview）。 */
export interface AgentVersionPreview {
  profileId: string
  version: number
  fingerprint: string
  capabilities: string[]
  model: string
  maxTurns: number
}

/** Agent 只读沙箱测试启动回执。 */
export interface AgentTestRun {
  runId: string
  conversationId?: string | null
  status?: string | null
}

/** 沙箱测试及助手会话消息投影条目。 */
export interface AgentConversationMessage {
  id: number
  projectionKey: string
  runId?: string | null
  role: string
  content?: string | null
  reasoning?: string | null
  status?: string | null
  createdAt?: string | null
  [key: string]: unknown
}

/** 会话元数据摘要。 */
export interface AgentConversationSummary {
  conversationId: string
  projectId?: number | null
  title?: string | null
  updatedAt?: string | null
  [key: string]: unknown
}

/** 沙箱测试及助手会话历史响应。 */
export interface AgentConversationHistory {
  conversation?: AgentConversationSummary | null
  messages: AgentConversationMessage[]
  nextBeforeId: number | null
  activeRun?: {
    runId: string
    status?: string | null
    throughSequence?: number | null
    [key: string]: unknown
  } | null
}

/** 能力契约清单元数据（对应后端 CapabilitySchemaResponse.Manifest）。 */
export interface AgentCapabilityManifest {
  name?: string
  readOnly?: boolean
  concurrencySafe?: boolean
  implementationVersion?: number
  schemaSha256?: string
}

/** 能力参数 Schema 详情响应（对应后端 CapabilitySchemaResponse）。 */
export interface AgentCapabilitySchemaDetail {
  name?: string
  manifest?: AgentCapabilityManifest
  inputSchema?: JsonSchemaObject | null
}

/** 管理台项目选择项。 */
export interface AdminProjectOption {
  id: number
  name: string
}

export type { AgentCapabilityOption, AgentDefinitionDraft }
