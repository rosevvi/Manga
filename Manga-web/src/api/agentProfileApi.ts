import { authorizedRequest } from './authorizedApi'
import type {
  AgentAuditEntry,
  AgentModelPreference,
  AgentModelSetting,
  AssistantModelOption,
  AgentCapabilityOption,
  AgentCapabilitySchemaDetail,
  AgentProfileDetail,
  AgentProfileSummary,
  AgentTestRun,
  AgentVersionDetail,
  AgentVersionPreview,
} from '@/types/agentProfile'

/** 专业 Agent 配置与公开发布目录路径。 */
const ADMIN_AGENT_ENDPOINT = '/admin/agent-profiles'
const ADMIN_CAPABILITY_ENDPOINT = '/admin/agent-capabilities'
const CATALOG_ENDPOINT = '/agent-profiles'

/** 对动态标识进行 URL 编码。 */
const profilePath = (key: string): string => `${ADMIN_AGENT_ENDPOINT}/${encodeURIComponent(key)}`
const versionPath = (key: string, version: string | number): string =>
  `${profilePath(key)}/versions/${version}`

/** 管理写入共用 JSON 请求协议。 */
const write = <T>(token: string, path: string, value: unknown, method = 'POST'): Promise<T> =>
  authorizedRequest<T>(token, path, { method, body: JSON.stringify(value) })

/** 当前用户可选的已启用对话模型。 */
export const listAssistantModels = (token: string) =>
  authorizedRequest<AssistantModelOption[]>(token, `${CATALOG_ENDPOINT}/model-options`)

const modelSettingsPath = CATALOG_ENDPOINT + '/model-settings'

export const listAgentModelSettings = (token: string) =>
  authorizedRequest<AgentModelSetting[]>(token, modelSettingsPath)

export const saveAgentModel = (token: string, preference: AgentModelPreference) =>
  write<AgentModelPreference>(token, modelSettingsPath, preference, 'PUT')

/** 管理员身份目录。 */
export const listAdminAgents = (token: string): Promise<AgentProfileSummary[]> =>
  authorizedRequest<AgentProfileSummary[]>(token, ADMIN_AGENT_ENDPOINT)
/** 当前指针、revision 与版本摘要。 */
export const getAdminAgent = (token: string, key: string): Promise<AgentProfileDetail> =>
  authorizedRequest<AgentProfileDetail>(token, profilePath(key))
/** 精确版本内容。 */
export const getAgentVersion = (
  token: string,
  key: string,
  version: string | number,
): Promise<AgentVersionDetail> =>
  authorizedRequest<AgentVersionDetail>(token, versionPath(key, version))
/** 已有业务能力白名单。 */
export const getAgentCapabilities = (token: string): Promise<AgentCapabilityOption[]> =>
  authorizedRequest<AgentCapabilityOption[]>(token, `${ADMIN_AGENT_ENDPOINT}/capabilities`)
/** 已接入对话模型协议。 */
export const getAgentModelProviders = (token: string): Promise<string[]> =>
  authorizedRequest<string[]>(token, `${ADMIN_AGENT_ENDPOINT}/model-providers`)
/** 不改变发布指针的新草稿。 */
export const createAgentDraft = (
  token: string,
  key: string,
  value: unknown,
): Promise<AgentProfileDetail> =>
  write<AgentProfileDetail>(token, `${profilePath(key)}/versions`, value)
/** 只编辑尚未发布的版本。 */
export const updateAgentDraft = (
  token: string,
  key: string,
  version: string | number,
  value: unknown,
): Promise<AgentVersionDetail> =>
  write<AgentVersionDetail>(token, versionPath(key, version), value, 'PUT')
/** 校验并发布指定版本。 */
export const publishAgentVersion = (
  token: string,
  key: string,
  version: string | number,
  value: unknown,
): Promise<AgentProfileDetail> =>
  write<AgentProfileDetail>(token, `${versionPath(key, version)}/publish`, value)
/** 切回已经发布过的版本。 */
export const rollbackAgentVersion = (
  token: string,
  key: string,
  version: string | number,
  value: unknown,
): Promise<AgentProfileDetail> =>
  write<AgentProfileDetail>(token, `${versionPath(key, version)}/rollback`, value)
/** 启停只影响后续选择。 */
export const setAgentEnabled = (
  token: string,
  key: string,
  value: unknown,
): Promise<AgentProfileDetail> =>
  write<AgentProfileDetail>(token, `${profilePath(key)}/enabled`, value)
/** 无模型调用的编译预览。 */
export const previewAgentVersion = (
  token: string,
  key: string,
  version: string | number,
  value: unknown,
): Promise<AgentVersionPreview> =>
  write<AgentVersionPreview>(token, `${versionPath(key, version)}/preview`, value)
/** 明确启动一个只读的模型测试 Run。 */
export const testAgentVersion = (
  token: string,
  key: string,
  version: string | number,
  value: unknown,
): Promise<AgentTestRun> =>
  write<AgentTestRun>(token, `${versionPath(key, version)}/test`, value)
/** 审计游标分页。 */
export const getAgentAudits = (
  token: string,
  key: string,
  beforeId?: string | number | null,
): Promise<AgentAuditEntry[]> =>
  authorizedRequest<AgentAuditEntry[]>(
    token,
    `${profilePath(key)}/audits${beforeId ? `?beforeId=${beforeId}` : ''}`,
  )
/** 读取已注册能力当前发布的参数 Schema 与契约指纹。 */
export const getAgentCapabilitySchema = (
  token: string,
  name: string,
): Promise<AgentCapabilitySchemaDetail> =>
  authorizedRequest<AgentCapabilitySchemaDetail>(
    token,
    `${ADMIN_CAPABILITY_ENDPOINT}/${encodeURIComponent(name)}/schema`,
    { cache: 'no-store' },
  )
/** 携带当前指纹 ETag 热发布兼容的工具参数 Schema。 */
export const publishAgentCapabilitySchema = (
  token: string,
  name: string,
  schema: unknown,
  schemaSha256: string,
): Promise<AgentCapabilitySchemaDetail> =>
  authorizedRequest<AgentCapabilitySchemaDetail>(
    token,
    `${ADMIN_CAPABILITY_ENDPOINT}/${encodeURIComponent(name)}/schema`,
    {
      method: 'PUT',
      headers: { 'If-Match': `"${schemaSha256}"` },
      body: JSON.stringify(schema),
    },
  )
