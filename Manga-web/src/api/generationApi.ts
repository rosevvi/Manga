import { authorizedRequest } from './authorizedApi'
import type { ImageGenerationModelOption } from '@/types/project'

/** 作业 API 的客户端根路径。 */
const ENDPOINT = '/generation-jobs'

export interface ListGenerationJobsParams {
  projectId: string | number
  runId?: string | null
  conversationId?: string | null
  beforeId?: string | number | null
  shotId?: string | number | null
  mediaType?: string | null
}

/** 下载前刷新签名并复核所有权，返回地址只短期使用。 */
export function getGeneratedMediaDownload(accessToken: string, jobId: string | number) {
  return authorizedRequest(accessToken, `${ENDPOINT}/${encodeURIComponent(String(jobId))}/download`, {
    cache: 'no-store',
  })
}

/** 每次采用前读取最新图片与项目版本，不沿用生成时的旧 revision。 */
export function previewArtifactAdoption(accessToken: string, jobId: string | number) {
  return authorizedRequest(
    accessToken,
    `${ENDPOINT}/${encodeURIComponent(String(jobId))}/adoption-preview`,
    { cache: 'no-store' },
  )
}

/** 确认只提交预览 revision，图片地址由服务器决定。 */
export function adoptGeneratedArtifact(
  accessToken: string,
  jobId: string | number,
  expectedProjectRevision: number | string | null | undefined,
) {
  return authorizedRequest(accessToken, `${ENDPOINT}/${encodeURIComponent(String(jobId))}/adopt`, {
    method: 'POST',
    body: JSON.stringify({ expectedProjectRevision }),
  })
}

/** 图片选项不读取或返回配置密钥。 */
export function listVideoGenerationOptions(accessToken: string) {
  return authorizedRequest(accessToken, `${ENDPOINT}/video-options`)
}

/** 返回用户启用的图片模型。 */
export function listImageGenerationOptions(token: string): Promise<ImageGenerationModelOption[]> {
  return authorizedRequest<ImageGenerationModelOption[]>(token, `${ENDPOINT}/options`)
}

/** 从服务端恢复当前页，支持限定 Run，不依赖本地临时进度。 */
export function listGenerationJobs(
  accessToken: string,
  { projectId, runId, conversationId, beforeId, shotId, mediaType }: ListGenerationJobsParams,
) {
  const params = new URLSearchParams({ projectId: String(projectId) })
  if (runId) params.set('runId', runId)
  if (conversationId) params.set('conversationId', conversationId)
  if (beforeId) params.set('beforeId', String(beforeId))
  if (shotId) params.set('shotId', String(shotId))
  if (mediaType) params.set('mediaType', mediaType)
  return authorizedRequest(accessToken, `${ENDPOINT}?${params}`)
}

/** 取消结果采用权，已提交的作业可能继续执行。 */
export function cancelGenerationJob(accessToken: string, jobId: string | number) {
  return authorizedRequest(accessToken, `${ENDPOINT}/${encodeURIComponent(String(jobId))}/cancel`, {
    method: 'POST',
  })
}

/** 用户明确核对后关闭未知作业，只释放平台等待，不重提。 */
export function acknowledgeUnknownJob(accessToken: string, jobId: string | number, note: string) {
  return authorizedRequest(
    accessToken,
    `${ENDPOINT}/${encodeURIComponent(String(jobId))}/acknowledge-unknown`,
    {
      method: 'POST',
      body: JSON.stringify({ checkedSupplier: true, note }),
    },
  )
}
