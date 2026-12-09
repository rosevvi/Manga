/** 图片供应商与首批开放模型，和后端契约保持一致。 */
export const IMAGE_PROVIDER = Object.freeze({ OPENAI: 'OPENAI', FAKE: 'FAKE' } as const)

/** 用户指定的真实图片模型和免费验证模型。 */
export const IMAGE_MODEL = Object.freeze({ OPENAI: 'gpt-image-2', FAKE: 'fake-image' } as const)

/** 平台允许的单张图片尺寸。 */
export const IMAGE_SIZES = Object.freeze(['1024x1024', '1536x1024', '1024x1536'] as const)

/** 图片提案允许的提示词长度，与后端提案约束一致。 */
export const IMAGE_PROMPT_MAX_LENGTH = 6000

/** Default settings shared by storyboard video generation and its prompt drafts. */
export const DEFAULT_VIDEO_SETTINGS = Object.freeze({ seconds: 5, aspectRatio: '16:9' } as const)

/** Seconds accepted by the video generation request. */
export const VIDEO_SECONDS_RANGE = Object.freeze({ min: 4, max: 12 } as const)

/** 视频生成控制模式，与后端 VideoGenerationMode 保持一致。 */
export const VIDEO_GENERATION_MODE = Object.freeze({
  TEXT: 'TEXT',
  KEYFRAME: 'KEYFRAME',
  REFERENCE: 'REFERENCE',
} as const)

export type VideoGenerationMode = (typeof VIDEO_GENERATION_MODE)[keyof typeof VIDEO_GENERATION_MODE]

/** 视频生成模式选项标签。 */
export const VIDEO_MODE_OPTIONS = Object.freeze([
  { value: VIDEO_GENERATION_MODE.TEXT, label: '文生视频' },
  { value: VIDEO_GENERATION_MODE.KEYFRAME, label: '首尾帧' },
  { value: VIDEO_GENERATION_MODE.REFERENCE, label: '参考素材' },
] as const)

/** 视频参考素材上限约束（与 Agnes Video 2.5 / Flash 对齐）。 */
export const VIDEO_MEDIA_LIMITS = Object.freeze({
  flashMaxImages: 5,
  standardMaxImages: 8,
  maxAudios: 3,
} as const)

/** 作业状态标签，不将未知结果误标为失败后自动重试。 */
export const GENERATION_STATUS_LABEL: Readonly<Record<string, string>> = Object.freeze({
  PENDING_SUBMISSION: '排队等待提交',
  SUBMITTING: '正在生成',
  SUBMITTED: '供应商已受理',
  RUNNING: '供应商执行中',
  MATERIALIZING: '转存平台产物',
  SUCCEEDED: '产物已保存',
  FAILED: '生成失败',
  CANCELLED: '已取消结果采用',
  UNKNOWN: '历史异常任务',
})

/** 作业终态集合。 */
export const GENERATION_TERMINAL = new Set(['SUCCEEDED', 'FAILED', 'CANCELLED'])

/** 每页数量，由后端固定限制。 */
export const GENERATION_PAGE_SIZE = 25

/** 卡片快照补偿间隔，单位毫秒。 */
export const GENERATION_POLL_MS = 3000

/** 图片支持的用户接入配置类型。 */
export const IMAGE_CONFIG_TYPES = new Set(['OPENAI', 'OPENAI_COMPATIBLE', 'NEWAPI'])
