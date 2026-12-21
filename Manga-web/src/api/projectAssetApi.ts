import { authorizedRequest } from './authorizedApi'
import { projectEndpoint, projectScriptChapterEndpoint } from '../constants/project'
import type {
  AssetVisualSavePayload,
  AssetVisualSaveResult,
  ProjectAssetListItem,
} from '@/types/project'
import type { ProjectReferenceVisualOption } from '@/types/worldVisualBible'

const assetsPath = (projectId: string | number): string => `${projectEndpoint(projectId)}/assets`
const chapterAssetsPath = (projectId: string | number, chapterId: string | number): string =>
  `${projectScriptChapterEndpoint(projectId, chapterId)}/assets`
const json = (method: string, body: unknown) => ({ method, body: JSON.stringify(body) })

/** 访问项目目录，与按章节读取图片的接口分开。 */
export function listProjectAssets(
  token: string,
  projectId: string | number,
): Promise<ProjectAssetListItem[]> {
  return authorizedRequest<ProjectAssetListItem[]>(token, assetsPath(projectId))
}

/** 查询项目内全部已生成产物的资产图片项，供跨资产参考图选择器按锚点与母场景分组展示。 */
export function listProjectReferenceVisuals(
  token: string,
  projectId: string | number,
): Promise<ProjectReferenceVisualOption[]> {
  return authorizedRequest(token, `${assetsPath(projectId)}/reference-visuals`)
}

export function listChapterAssets(
  token: string,
  projectId: string | number,
  chapterId: string | number,
) {
  return authorizedRequest(token, chapterAssetsPath(projectId, chapterId))
}

/** 获取导入章节时自动创建的识别任务。 */
export function getChapterExtraction(
  token: string,
  projectId: string | number,
  chapterId: string | number,
) {
  return authorizedRequest(token, `${chapterAssetsPath(projectId, chapterId)}/extraction`)
}

export function createProjectAsset(
  token: string,
  projectId: string | number,
  asset: Record<string, unknown>,
) {
  return authorizedRequest(token, assetsPath(projectId), json('POST', asset))
}

export function updateProjectAsset(
  token: string,
  projectId: string | number,
  assetId: string | number,
  fields: Record<string, unknown>,
) {
  return authorizedRequest(token, `${assetsPath(projectId)}/${assetId}`, json('PUT', fields))
}

export function setChapterAsset(
  token: string,
  projectId: string | number,
  chapterId: string | number,
  assetId: string | number,
  attached: boolean,
) {
  return authorizedRequest(token, `${chapterAssetsPath(projectId, chapterId)}/${assetId}`, {
    method: attached ? 'PUT' : 'DELETE',
  })
}

export function saveAssetVisual(
  token: string,
  projectId: string | number,
  assetId: string | number,
  visualId: string | number | null | undefined,
  visual: AssetVisualSavePayload | Record<string, unknown>,
): Promise<AssetVisualSaveResult> {
  const path = `${assetsPath(projectId)}/${assetId}/visuals`
  return authorizedRequest<AssetVisualSaveResult>(
    token,
    visualId ? `${path}/${visualId}` : path,
    json(visualId ? 'PUT' : 'POST', visual),
  )
}

export function setAssetPrimaryVisual(
  token: string,
  projectId: string | number,
  assetId: string | number,
  visualId: string | number,
) {
  return authorizedRequest(token, `${assetsPath(projectId)}/${assetId}/primary-visual/${visualId}`, {
    method: 'PUT',
  })
}

export function deleteAssetVisual(
  token: string,
  projectId: string | number,
  assetId: string | number,
  visualId: string | number,
) {
  return authorizedRequest<void>(token, `${assetsPath(projectId)}/${assetId}/visuals/${visualId}`, {
    method: 'DELETE',
  })
}

export function getShotAssetImage(
  token: string,
  projectId: string | number,
  shotId: string | number,
) {
  return authorizedRequest(
    token,
    `${projectEndpoint(projectId)}/storyboard-shots/${shotId}/asset-image`,
  )
}

export function adoptShotAssetImage(
  token: string,
  projectId: string | number,
  shotId: string | number,
  image: Record<string, unknown>,
) {
  return authorizedRequest(
    token,
    `${projectEndpoint(projectId)}/storyboard-shots/${shotId}/asset-image`,
    json('PUT', image),
  )
}
