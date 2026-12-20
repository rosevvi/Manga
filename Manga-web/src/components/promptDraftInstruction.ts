import {
  PROMPT_DRAFT_FIELD,
  PROMPT_USER_INSTRUCTION_MAX_LENGTH,
  type PromptDraftField,
} from '@/api/promptDraftApi'

export type PromptInstructionMode = 'inline' | 'collapsible' | 'off'

const INLINE_INSTRUCTION_FIELDS = new Set<PromptDraftField>([
  PROMPT_DRAFT_FIELD.IMAGE_PROMPT,
  PROMPT_DRAFT_FIELD.IMAGE_NEGATIVE_PROMPT,
  PROMPT_DRAFT_FIELD.SHOT_IMAGE_PROMPT,
  PROMPT_DRAFT_FIELD.SHOT_STAGING,
  PROMPT_DRAFT_FIELD.VIDEO_PROMPT,
])

/** 决定提示词引导关键词输入框的默认展现方式：生图/视频类默认常驻窄单行，其余文本字段折叠按需展开。 */
export function resolvePromptInstructionMode(
  field: PromptDraftField | undefined,
  explicitMode?: PromptInstructionMode,
): PromptInstructionMode {
  if (explicitMode) return explicitMode
  if (field && INLINE_INSTRUCTION_FIELDS.has(field)) return 'inline'
  return 'collapsible'
}

/** 按目标字段与资产视觉类型返回贴合创作场景的关键词引导占位文案。 */
export function resolvePromptInstructionPlaceholder(
  field: PromptDraftField | undefined,
  visualKind?: string | null,
  customPlaceholder?: string,
): string {
  if (customPlaceholder) return customPlaceholder
  switch (field) {
    case PROMPT_DRAFT_FIELD.IMAGE_PROMPT:
      if (visualKind === 'SCENE_DESIGN') {
        return '可选：输入关键词引导 AI（如：暴雨倾盆、黄昏逆光、残破牌坊…），回车生成'
      }
      if (visualKind === 'PROP_DESIGN') {
        return '可选：输入关键词引导 AI（如：裂纹古铜镜、暗金铭文、做旧包浆…），回车生成'
      }
      return '可选：输入关键词引导 AI（如：真身是一面古铜镜非人形、战损红瞳、换装…），回车生成'
    case PROMPT_DRAFT_FIELD.IMAGE_NEGATIVE_PROMPT:
      return '可选：补充需额外排除的元素关键词，回车生成'
    case PROMPT_DRAFT_FIELD.ASSET_PROFILE:
      if (visualKind === 'SCENE') {
        return '可选：给美术概念设计师补充方向（如：阴雨雾气、青苔石桥、冷暖光对比…），回车优化'
      }
      if (visualKind === 'PROP') {
        return '可选：给美术概念设计师补充方向（如：掌心大小、古铜氧化包浆、裂纹暗金铭文…），回车优化'
      }
      return '可选：给美术概念设计师补充方向（如：本体是古铜镜、神魂为清瘦青衫青年、左眼角银纹…），回车优化'
    case PROMPT_DRAFT_FIELD.SHOT_IMAGE_PROMPT:
      return '可选：输入关键词引导 AI（如：角色现出镜子真身、仰拍剪影、冷月逆光…），回车生成'
    case PROMPT_DRAFT_FIELD.SHOT_STAGING:
      return '可选：给视觉演出导演补充创意方向（如：穿镜进入识海空间由神魂开口、增加雨夜风动细节…），回车生成'
    case PROMPT_DRAFT_FIELD.VIDEO_PROMPT:
      return '可选：输入关键词或 @ 关联素材引导 AI（如：慢推近景、@Picture1 镜面泛起涟漪、衣袂随风扬起…），回车生成'
    default:
      return '可选：输入补充关键词或要求引导 AI，回车生成'
  }
}

/** 构造提交给后端的提示词草稿请求，安全合并并裁剪非空的用户引导关键词。 */
export function buildPromptDraftPayload(
  request: Record<string, unknown>,
  userInstruction: string,
): Record<string, unknown> {
  const normalized = userInstruction.trim().slice(0, PROMPT_USER_INSTRUCTION_MAX_LENGTH)
  if (normalized) {
    return { ...request, userInstruction: normalized }
  }
  const existing = typeof request.userInstruction === 'string'
    ? request.userInstruction.trim().slice(0, PROMPT_USER_INSTRUCTION_MAX_LENGTH)
    : ''
  if (existing) {
    return { ...request, userInstruction: existing }
  }
  if ('userInstruction' in request) {
    const { userInstruction: _ignored, ...rest } = request
    return rest
  }
  return request
}
