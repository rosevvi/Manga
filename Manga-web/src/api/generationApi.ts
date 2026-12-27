import { authorizedRequest } from './authorizedApi'
import type { ImageGenerationModelOption } from '@/types/project'

/** 作业 API 的客户端根路径。 */
const ENDPOINT = '/generation-jobs'

export interface ListGenerationJobsParams {
  projectId: string | number
  runId?: string | null
  beforeId?: string | number | null
}

/** 下载前刷新签名并复核所有权，返回地址只短期使用。 */
export function getGeneratedMediaDownload(accessToken: string, jobId: string | number) {
  return authorizedRequest(accessToken, `${ENDPOINT}/${encodeURIComponent(String(jobId))}/download`, {
    cache: 'no-store',
  })
}

/** 返回用户启用的图片模型。 */
export function listImageGenerationOptions(token: string): Promise<ImageGenerationModelOption[]> {
  return authorizedRequest<ImageGenerationModelOption[]>(token, `${ENDPOINT}/options`)
}

/** 从服务端恢复当前页，支持限定 Run，不依赖本地临时进度。 */
export function listGenerationJobs(
  accessToken: string,
  { projectId, runId, beforeId }: ListGenerationJobsParams,
) {
  const params = new URLSearchParams({ projectId: String(projectId) })
  if (runId) params.set('runId', runId)
  if (beforeId) params.set('beforeId', String(beforeId))
  return authorizedRequest(accessToken, `${ENDPOINT}?${params}`)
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
