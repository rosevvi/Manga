import { authorizedRequest } from './authorizedApi'
import { projectEndpoint, projectScriptChapterEndpoint } from '../constants/project'
import type {
  AssetVisualSavePayload,
  AssetVisualSaveResult,
  ProjectAssetListItem,
} from '@/types/project'
import type { AssetReferenceRole, ProjectReferenceVisualOption } from '@/types/worldVisualBible'
import type { AssetVariant } from '@/components/scriptChapterAssetImages'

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

export interface ChapterAssetAttempt {
  runId: string
  status: string
  errorMessage?: string
  progress?: {
    storyVersion: number
    recognitionModel?: string
    designModel?: string
    startedAt?: string
    identifiedAt?: string
    designStartedAt?: string
    finishedAt?: string
    assetCount: number
    designTotal: number
    designDone: number
    targetLabel?: string
  }
}

/** 未发起过识别时，服务端会省略 data，查询缓存用 null 表示暂无任务。 */
export async function getChapterExtraction(
  token: string,
  projectId: string | number,
  chapterId: string | number,
) {
  const attempt = await authorizedRequest<ChapterAssetAttempt | undefined>(
    token, `${chapterAssetsPath(projectId, chapterId)}/extraction`,
  )
  return attempt ?? null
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

export function generateAssetImagePrompt(
  token: string,
  projectId: string | number,
  assetId: number,
  draft: { visualKind: string; displayName: string; instruction: string; referenceRoles: AssetReferenceRole[] },
) {
  return authorizedRequest<{ prompt: string; variantId: number | null }>(
    token, assetsPath(projectId) + '/' + assetId + '/image-prompt', json('POST', draft),
  )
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

export function updateAssetVariant(token: string, projectId: string | number, assetId: number, variant: AssetVariant) {
  const { id, revision, description, anchors, relation, actions } = variant
  return authorizedRequest<AssetVariant>(token, `${assetsPath(projectId)}/${assetId}/variants/${id}`, json('PUT', {
    expectedRevision: revision, description, anchors, relation, actions,
  }))
}
