import { authorizedRequest } from './authorizedApi'
import { projectEndpoint } from '@/constants/project'
import type { WorldVisualBible, WorldVisualBibleResponse } from '@/types/worldVisualBible'

const worldBiblePath = (projectId: string | number): string =>
  `${projectEndpoint(projectId)}/world-visual-bible`

const styleAnchorPath = (projectId: string | number): string =>
  `${projectEndpoint(projectId)}/style-anchor`

/** 读取项目级《世界美术圣经》、当前项目画风锚点图与场景空间拓扑。 */
export function getWorldVisualBible(
  token: string,
  projectId: string | number,
): Promise<WorldVisualBibleResponse> {
  return authorizedRequest(token, worldBiblePath(projectId))
}

/** 手动保存项目级《世界美术圣经》结构化规范。 */
export function updateWorldVisualBible(
  token: string,
  projectId: string | number,
  bible: WorldVisualBible,
): Promise<WorldVisualBibleResponse> {
  return authorizedRequest(token, worldBiblePath(projectId), {
    method: 'PUT',
    body: JSON.stringify({ bible }),
  })
}

/** 设置或清空项目级画风锚点图片项（visualId 传 null 表示清空锚点）。 */
export function setProjectStyleAnchor(
  token: string,
  projectId: string | number,
  visualId: number | null,
): Promise<WorldVisualBibleResponse> {
  return authorizedRequest(token, styleAnchorPath(projectId), {
    method: 'PUT',
    body: JSON.stringify({ visualId }),
  })
}
