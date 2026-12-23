/** 与服务端消息投影协议对应的角色编码。 */
export const CREATIVE_MESSAGE_ROLE = Object.freeze({
  USER: 'USER',
  ASSISTANT: 'ASSISTANT',
  TOOL: 'TOOL',
} as const)

/** 助手展示需要识别的运行状态。 */
export const CREATIVE_MESSAGE_STATUS = Object.freeze({
  ACTIVE: 'ACTIVE',
  FAILED: 'FAILED',
  CANCELLED: 'CANCELLED',
} as const)

/** 将内部稳定工具编码映射为用户可以理解的操作名称。 */
export const CREATIVE_TOOL_LABEL: Readonly<Record<string, string>> = Object.freeze({
  get_project_overview: '读取项目信息',
  get_script_structure: '读取剧本结构',
  get_chapter_content: '读取章节内容',
  list_storyboard_shots: '读取分镜列表',
  propose_script_change: '提出章节变更',
  propose_storyboard_change: '提出分镜草稿',
  propose_image_generation: '提出图片生成',
  propose_video_generation: '提出视频生成',
  start_project_task: '发起项目任务',
  get_project_task: '查询项目任务',
  list_project_tasks: '读取项目任务',
  cancel_project_task: '停止项目任务',
  propose_asset_edit: '提交资产编辑提案',
  propose_project_edit: '提交项目编辑提案',
  list_project_assets: '读取项目资产',
  list_generation_options: '读取生成模型选项',
  list_generation_jobs: '查询生成作业',
  read_chapter_asset_context: '读取章节与资产目录',
  register_chapter_assets: '登记章节资产',
  delegate_creative_plan: '安排协作计划',
  read_delegated_result: '读取协作结果',
  list_agent_profiles: '选择专业 Agent',
  start_prompt_draft: '生成提示词草稿',
})

/** Creative Run 的业务操作，与后端 CreativeOperationType 对齐。 */
export const CREATIVE_OPERATION = Object.freeze({
  ASSISTANT_CHAT: 'ASSISTANT_CHAT',
  PARSE_SCRIPT: 'PARSE_SCRIPT',
  EXTRACT_CHAPTER_ASSETS: 'EXTRACT_CHAPTER_ASSETS',
  GENERATE_SCRIPT_CHAPTER: 'GENERATE_SCRIPT_CHAPTER',
  GENERATE_CHAPTER_STORYBOARD: 'GENERATE_CHAPTER_STORYBOARD',
  AUTO_DIRECT_CHAPTER: 'AUTO_DIRECT_CHAPTER',
  GENERATE_SHOT_IMAGE: 'GENERATE_SHOT_IMAGE',
  GENERATE_SHOT_VIDEO: 'GENERATE_SHOT_VIDEO',
  GENERATE_ASSET_IMAGE: 'GENERATE_ASSET_IMAGE',
  GENERATE_PROMPT_DRAFT: 'GENERATE_PROMPT_DRAFT',
  GENERATE_SHOT_STAGING: 'GENERATE_SHOT_STAGING',
  ENHANCE_ASSET_CONCEPT: 'ENHANCE_ASSET_CONCEPT',
  GENERATE_WORLD_BIBLE: 'GENERATE_WORLD_BIBLE',
} as const)

/** 请求使用的最高能力权限；提案权限始终不能自动批准。 */
export const CREATIVE_PERMISSION = Object.freeze({
  READ_ONLY: 'READ_ONLY',
  PROPOSE_CHANGES: 'PROPOSE_CHANGES',
  AUTOMATION: 'AUTOMATION',
} as const)

/** 手动入口的资源范围。 */
export const CREATIVE_RESOURCE = Object.freeze({
  PROJECT: 'PROJECT',
  SCRIPT: 'SCRIPT',
  CHAPTER: 'CHAPTER',
  STORYBOARD_SHOT: 'STORYBOARD_SHOT',
  ASSET_VISUAL: 'ASSET_VISUAL',
} as const)

/** 请求触发来源。 */
export const CREATIVE_TRIGGER = Object.freeze({
  CONVERSATION: 'CONVERSATION',
  MANUAL: 'MANUAL',
} as const)

/** 公开工具状态的界面提示。 */
export const CREATIVE_TOOL_STATUS_LABEL: Readonly<Record<string, string>> = Object.freeze({
  RUNNING: '进行中',
  SUCCESS: '已完成',
  ERROR: '失败',
  INTERRUPTED: '已停止',
  DENIED: '未授权',
})
