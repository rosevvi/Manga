/** AI 服务配置字段限制。 */
export const AI_CONFIG_LIMITS = Object.freeze({
  name: 80,
  baseUrl: 1024,
  model: 160,
  apiKey: 2048,
  proxyHost: 255,
  proxyUsername: 255,
  proxyPassword: 512,
  remark: 500,
} as const)

/** AI 服务出站代理类型。 */
export const AI_PROXY_OPTIONS = Object.freeze([
  { value: 'NONE', labelKey: 'aiConfig.proxy.none' },
  { value: 'HTTP', labelKey: 'aiConfig.proxy.http' },
  { value: 'SOCKS5', labelKey: 'aiConfig.proxy.socks5' },
] as const)

/** AI 服务配置接口路径。 */
export const AI_PROVIDER_ENDPOINTS = Object.freeze({
  configs: '/ai-provider-configs',
  providers: '/ai-provider-configs/providers',
  models: '/ai-provider-configs/models',
  testConnection: '/ai-provider-configs/test-connection',
} as const)

/** 新建配置时可编辑的建议值，保存与调用使用实际输入。 */
export const VECTRON_MODEL_EXAMPLE = 'MiniMax/MiniMax-H3'

/** 与服务端协议一致：不支持拉取上游模型目录的服务商，仅支持手动输入模型名。 */
export const MODEL_LIST_UNSUPPORTED_PROVIDERS = new Set(['VECTRON_MINIMAX'])

export interface AiProviderOptionMeta {
  value: string
  label: string
  baseUrl: string
  apiKeyRequired: boolean
  capabilities: readonly string[]
  description: string
}

/** 可选择的 AI 服务商及其默认连接元数据（模型由接口动态获取或手动输入）。 */
export const AI_PROVIDER_OPTIONS: readonly AiProviderOptionMeta[] = Object.freeze([
  {
    value: 'OPENAI',
    label: 'OpenAI',
    baseUrl: 'https://api.openai.com',
    apiKeyRequired: true,
    capabilities: ['TEXT', 'IMAGE'],
    description: 'OpenAI 官方模型和生成接口',
  },
  {
    value: 'MINIMAX',
    label: 'MiniMax',
    baseUrl: 'https://api.minimax.cn',
    apiKeyRequired: true,
    capabilities: ['TEXT', 'IMAGE', 'VIDEO'],
    description: 'MiniMax 对话、H3-Image 图片与 H3 视频',
  },
  {
    value: 'VECTRON_MINIMAX',
    label: 'vectronMiniMax',
    baseUrl: 'https://api.vectron.meta-stone.com/v2',
    apiKeyRequired: true,
    capabilities: ['VIDEO'],
    description: 'Vectron H3 文生视频、首尾帧与多模态参考',
  },
  {
    value: 'AGNES',
    label: 'Agnes AI',
    baseUrl: 'https://apihub.agnes-ai.com',
    apiKeyRequired: true,
    capabilities: ['VIDEO', 'IMAGE'],
    description: 'Agnes Image Flash 和 Agnes Video 2.5 系列',
  },
  {
    value: 'APIMART',
    label: 'APIMart',
    baseUrl: 'https://api.apimart.ai',
    apiKeyRequired: true,
    capabilities: ['TEXT', 'IMAGE', 'VIDEO'],
    description: 'APIMart 聚合网关，支持对话、异步生图与多模态视频生成',
  },
  {
    value: 'OPENAI_COMPATIBLE',
    label: 'OpenAI Compatible',
    baseUrl: '',
    apiKeyRequired: true,
    capabilities: ['TEXT', 'IMAGE'],
    description: '兼容 OpenAI 协议的第三方网关',
  },
  {
    value: 'DEEPSEEK',
    label: 'DeepSeek',
    baseUrl: 'https://api.deepseek.com',
    apiKeyRequired: true,
    capabilities: ['TEXT'],
    description: 'DeepSeek 官方文本模型',
  },
  {
    value: 'DASHSCOPE',
    label: 'DashScope',
    baseUrl: 'https://dashscope.aliyuncs.com',
    apiKeyRequired: true,
    capabilities: ['TEXT'],
    description: '阿里云百炼 / DashScope',
  },
  {
    value: 'VOLCENGINE',
    label: 'Volcengine',
    baseUrl: 'https://ark.cn-beijing.volces.com',
    apiKeyRequired: true,
    capabilities: ['TEXT'],
    description: '火山引擎方舟模型服务',
  },
  {
    value: 'NEWAPI',
    label: 'New API',
    baseUrl: '',
    apiKeyRequired: true,
    capabilities: ['TEXT', 'IMAGE'],
    description: 'OpenAI 兼容聚合网关',
  },
  {
    value: 'CUSTOM',
    label: 'Custom',
    baseUrl: '',
    apiKeyRequired: false,
    capabilities: ['TEXT'],
    description: '自定义 AI 服务接入',
  },
])

export const AI_CAPABILITY_LABELS: Readonly<Record<string, string>> = Object.freeze({
  TEXT: 'Text',
  IMAGE: 'Image',
  VIDEO: 'Video',
})

export function aiProviderConfigEndpoint(configId: string | number): string {
  return `${AI_PROVIDER_ENDPOINTS.configs}/${encodeURIComponent(String(configId))}`
}

export function aiProviderDefaultEndpoint(configId: string | number): string {
  return `${aiProviderConfigEndpoint(configId)}/default`
}

export function aiProviderTestEndpoint(configId: string | number): string {
  return `${aiProviderConfigEndpoint(configId)}/test-connection`
}
