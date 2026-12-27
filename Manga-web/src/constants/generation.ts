/** 图片提案允许的提示词长度，与后端提案约束一致。 */
export const IMAGE_PROMPT_MAX_LENGTH = 12000

/** 作业终态集合。 */
export const GENERATION_TERMINAL = new Set(['SUCCEEDED', 'FAILED', 'CANCELLED'])

/** 每页数量，由后端固定限制。 */
export const GENERATION_PAGE_SIZE = 25

/** 卡片快照补偿间隔，单位毫秒。 */
export const GENERATION_POLL_MS = 3000
