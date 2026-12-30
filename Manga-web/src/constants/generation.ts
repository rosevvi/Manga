/** 图片提案允许的提示词长度，与后端提案约束一致。 */
export const IMAGE_PROMPT_MAX_LENGTH = 12000

/** 提交结果未知时等待核对，停止生成动画和高频轮询。 */
const generationInProgress = new Set(['PENDING_SUBMISSION', 'SUBMITTING', 'SUBMITTED', 'RUNNING', 'MATERIALIZING'])

export function isGenerating(status: string) {
  return generationInProgress.has(status)
}

/** 每页数量，由后端固定限制。 */
export const GENERATION_PAGE_SIZE = 25

/** 卡片快照补偿间隔，单位毫秒。 */
export const GENERATION_POLL_MS = 3000
