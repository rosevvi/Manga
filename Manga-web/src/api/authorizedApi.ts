import { apiRequest } from './httpClient'

export interface LegacyFetchOptions {
  method?: string
  body?: BodyInit | string | null
  headers?: Record<string, string>
  signal?: AbortSignal
  cache?: RequestCache
}

/** 同一账号的同一路径共用进行中的 GET，完成后立即释放（过渡期兼容尚未迁移到 TanStack Query 的模块）。 */
const pendingReads = new Map<string, Map<string, Promise<unknown>>>()

/** 调用需要登录的后端接口并解析统一响应（底层已切换为 Axios）。 */
export function authorizedRequest<T = any>(
  accessToken: string,
  path: string,
  options?: LegacyFetchOptions,
): Promise<T> {
  if (options) {
    return dispatchAxiosRequest<T>(accessToken, path, options)
  }

  const reads = pendingReads.get(accessToken) ?? new Map<string, Promise<unknown>>()
  const pending = reads.get(path)
  if (pending) return pending as Promise<T>

  const read = dispatchAxiosRequest<T>(accessToken, path, {}).finally(() => {
    reads.delete(path)
    if (!reads.size) pendingReads.delete(accessToken)
  })
  reads.set(path, read)
  pendingReads.set(accessToken, reads)
  return read
}

function dispatchAxiosRequest<T>(
  accessToken: string,
  path: string,
  options: LegacyFetchOptions,
): Promise<T> {
  const headers: Record<string, string> = { ...(options.headers ?? {}) }
  if (options.cache === 'no-store') {
    headers['Cache-Control'] = 'no-store'
  }
  return apiRequest<T>({
    url: path,
    method: options.method ?? 'GET',
    data: options.body,
    headers,
    signal: options.signal,
    accessToken,
  })
}

/** 上传表单文件到需要登录的后端接口并解析统一响应（底层已切换为 Axios）。 */
export function authorizedFormRequest<T = any>(
  accessToken: string,
  path: string,
  formData: FormData,
  options: LegacyFetchOptions = {},
): Promise<T> {
  return apiRequest<T>({
    url: path,
    method: options.method ?? 'POST',
    data: formData,
    headers: options.headers,
    signal: options.signal,
    accessToken,
  })
}
