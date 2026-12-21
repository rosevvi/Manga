import { capabilityDisplayName, type AgentDefinitionDraft } from '@/constants/agentProfile'

export interface AgentDefinitionDiffRow {
  key: string
  label: string
  before: string
  after: string
}

type ComparableAgentField = keyof Omit<AgentDefinitionDraft, 'schemaVersion'>

/** 对配置字段做语义比较，能力集合顺序变化不会显示为业务差异。 */
export function compareAgentDefinitions(
  left: Partial<AgentDefinitionDraft> | null | undefined,
  right: Partial<AgentDefinitionDraft> | null | undefined,
): AgentDefinitionDiffRow[] {
  if (!left || !right) return []
  const labels: Array<[ComparableAgentField, string]> = [
    ['role', '角色'],
    ['displayName', '名称'],
    ['description', '职责'],
    ['systemPrompt', '系统提示词'],
    ['capabilities', '能力白名单'],
    ['permissionPolicy', '权限上限'],
    ['maxTurns', '推理轮数'],
    ['model', '模型策略'],
    ['budget', '预算上限'],
  ]
  const render = (key: ComparableAgentField, value: unknown): string => {
    if (typeof value === 'string') return value
    if (key === 'capabilities') {
      const list = Array.isArray(value) ? value : []
      return [...list]
        .map(String)
        .sort()
        .map((code) => `${capabilityDisplayName(code)} (${code})`)
        .join('\n') || '无'
    }
    if (key === 'model') {
      const model = value && typeof value === 'object'
        ? (value as Partial<AgentDefinitionDraft['model']>)
        : undefined
      return JSON.stringify(
        {
          ...model,
          providers: [...(model?.providers ?? [])].sort(),
          models: [...(model?.models ?? [])].sort(),
        },
        null,
        2,
      )
    }
    return JSON.stringify(value, null, 2)
  }
  return labels.flatMap(([key, label]) => {
    const before = render(key, left[key])
    const after = render(key, right[key])
    return before === after ? [] : [{ key, label, before, after }]
  })
}
