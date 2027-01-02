import { authorizedRequest } from './authorizedApi'
import { projectEndpoint } from '@/constants/project'
import type { AgentConversationHistory } from '@/types/agentProfile'

/** 连续对话和消息投影的稳定后端路径。 */
export const CREATIVE_CONVERSATION_ENDPOINT = '/creative-conversations'

/** 分页查询认证用户的会话，可按项目过滤。 */
export function listCreativeConversations(
  accessToken: string,
  projectId?: string | number | null,
  beforeId?: string | number | null,
) {
  const query = new URLSearchParams()
  if (projectId) query.set('projectId', String(projectId))
  if (beforeId) query.set('beforeId', String(beforeId))
  return authorizedRequest(accessToken, `${CREATIVE_CONVERSATION_ENDPOINT}?${query}`)
}

/** 查询消息投影、工具状态和与之匹配的活动 Run cursor。 */
export function getCreativeConversationHistory(
  accessToken: string,
  conversationId: string,
  beforeId?: string | number | null,
): Promise<AgentConversationHistory> {
  const query = new URLSearchParams()
  if (beforeId) query.set('beforeId', String(beforeId))
  return authorizedRequest<AgentConversationHistory>(
    accessToken,
    `${CREATIVE_CONVERSATION_ENDPOINT}/${encodeURIComponent(conversationId)}/messages?${query}`,
  )
}

export interface ProjectTurnStage {
  id: number
  stageKey?: string
  chapterId?: number
  chapterTitle?: string
  agent: string
  status: string
  model?: string
  summary?: string
  startedAt?: string
  finishedAt?: string
  errorMessage?: string
  runId?: string
}

export interface ProjectTurn {
  id: number
  kind: 'IMPORT' | 'CHAPTER' | 'RENDER' | 'EDIT' | 'STYLE_REVIEW' | 'IMAGE_PROMPT' | 'ASSISTANT_CHAT' | 'EXTRACT_CHAPTER_ASSETS' | 'GENERATE_ASSET_IMAGE'
    | 'STORYBOARD' | 'DIRECTION'
  content: string
  createdAt: string
  runId?: string
  status: string
  errorMessage?: string
  answer?: string
  stages: ProjectTurnStage[]
}

export interface ProjectTimeline {
  conversationId?: string
  items: ProjectTurn[]
  nextBeforeId?: number
  activeRun?: { runId: string; status: string }
}

/** 项目入口统一读取用户提交、助手回答和各岗位执行记录。 */
export function getProjectTimeline(token: string, projectId: number, beforeId?: number, signal?: AbortSignal) {
  const path = projectEndpoint(projectId) + '/assistant/timeline'
  return authorizedRequest<ProjectTimeline>(token, beforeId ? path + '?beforeId=' + beforeId : path, { signal })
}

export interface BoardOutput {
  label: string
  content: string
}

export function getBoardOutputs(token: string, projectId: number, turnId: number, signal?: AbortSignal) {
  return authorizedRequest<BoardOutput[]>(token, projectEndpoint(projectId) + '/assistant/timeline/' + turnId + '/outputs', { signal })
}

export interface ProjectThought {
  id: number
  stageId: number
  label?: string
  text: string
}

/** 仅在展开运行详情后查询本轮模型实际返回的分析文本。 */
export function getProjectThoughts(token: string, projectId: number, turnId: number, signal?: AbortSignal) {
  return authorizedRequest<ProjectThought[]>(token, projectEndpoint(projectId) + '/assistant/timeline/' + turnId + '/thoughts', { signal })
}
