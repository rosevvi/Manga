/** 与服务端消息投影协议对应的角色编码。 */
export const CREATIVE_MESSAGE_ROLE = Object.freeze({
  /** 用户原始指令。 */ USER: 'USER',
  /** 助手可见回答。 */ ASSISTANT: 'ASSISTANT',
  /** 工具执行状态。 */ TOOL: 'TOOL',
})

/** 助手展示需要识别的运行状态。 */
export const CREATIVE_MESSAGE_STATUS = Object.freeze({
  /** 正在生成内容。 */ ACTIVE: 'ACTIVE',
  /** 运行执行失败。 */ FAILED: 'FAILED',
  /** 用户已取消运行。 */ CANCELLED: 'CANCELLED',
})

/** 将内部稳定工具编码映射为用户可以理解的操作名称。 */
export const CREATIVE_TOOL_LABEL = Object.freeze({
  /** 项目基本信息。 */ get_project_overview: '读取项目信息',
  /** 剧本目录与元数据。 */ get_script_structure: '读取剧本结构',
  /** 指定章节正文。 */ get_chapter_content: '读取章节内容',
  /** 分镜镜头列表。 */ list_storyboard_shots: '读取分镜列表',
  /** 生成待批准的章节提案。 */ propose_script_change: '提出章节变更',
  /** 生成待批准的分镜提案。 */ propose_storyboard_change: '提出分镜草稿',
  /** 图片生成支持生成审批。 */ propose_image_generation: '提出图片生成',
  /** 通过现有审批和作业流程生成镜头视频。 */ propose_video_generation: '提出视频生成',
  /** 发起项目创作任务和查询已登记的执行事实。 */ start_project_task: '发起项目任务', get_project_task: '查询项目任务',
  list_project_tasks: '读取项目任务', cancel_project_task: '停止项目任务',
  propose_asset_edit: '提交资产编辑提案', propose_project_edit: '提交项目编辑提案',
  /** 读取资产、已配置的生成能力及作业状态。 */ list_project_assets: '读取项目资产',
  list_generation_options: '读取生成模型选项', list_generation_jobs: '查询生成作业',
  read_chapter_asset_context: '读取章节与资产目录', register_chapter_assets: '登记章节资产',
  /** 提交持久化多 Agent 子图。 */ delegate_creative_plan: '安排协作计划',
  /** 从已完成的 Worker 读取有界结果。 */ read_delegated_result: '读取协作结果',
  /** 读取当前启用的发布配置目录。 */ list_agent_profiles: '选择专业 Agent',
  /** 按字段生成可应用的文本草稿。 */ start_prompt_draft: '生成提示词草稿',
})

/** Creative Run 的业务操作，与后端 CreativeOperationType 对齐。 */
export const CREATIVE_OPERATION = Object.freeze({
  ASSISTANT_CHAT: 'ASSISTANT_CHAT', PARSE_SCRIPT: 'PARSE_SCRIPT',
  EXTRACT_CHAPTER_ASSETS: 'EXTRACT_CHAPTER_ASSETS',
  GENERATE_SCRIPT_CHAPTER: 'GENERATE_SCRIPT_CHAPTER', GENERATE_CHAPTER_STORYBOARD: 'GENERATE_CHAPTER_STORYBOARD',
  /** 单镜头图片提案及作业。 */ GENERATE_SHOT_IMAGE: 'GENERATE_SHOT_IMAGE',
  /** 单镜头视频提案及作业。 */ GENERATE_SHOT_VIDEO: 'GENERATE_SHOT_VIDEO',
  /** 项目资产图提案及作业。 */ GENERATE_ASSET_IMAGE: 'GENERATE_ASSET_IMAGE',
  /** 图片提示词和分镜字段草稿。 */ GENERATE_PROMPT_DRAFT: 'GENERATE_PROMPT_DRAFT',
})
/** 请求使用的最高能力权限；提案权限始终不能自动批准。 */
export const CREATIVE_PERMISSION = Object.freeze({ READ_ONLY: 'READ_ONLY', PROPOSE_CHANGES: 'PROPOSE_CHANGES', AUTOMATION: 'AUTOMATION' })
/** 手动入口的资源范围。 */
export const CREATIVE_RESOURCE = Object.freeze({
  PROJECT: 'PROJECT', SCRIPT: 'SCRIPT', CHAPTER: 'CHAPTER', STORYBOARD_SHOT: 'STORYBOARD_SHOT', ASSET_VISUAL: 'ASSET_VISUAL',
})
/** 请求触发来源。 */
export const CREATIVE_TRIGGER = Object.freeze({ CONVERSATION: 'CONVERSATION', MANUAL: 'MANUAL' })

/** 公开工具状态的界面提示。 */
export const CREATIVE_TOOL_STATUS_LABEL = Object.freeze({
  /** 工具正在运行。 */ RUNNING: '进行中',
  /** 工具已成功完成。 */ SUCCESS: '已完成',
  /** 工具执行失败。 */ ERROR: '失败',
  /** 工具被中断。 */ INTERRUPTED: '已停止',
  /** 工具调用被拒绝。 */ DENIED: '未授权',
})
