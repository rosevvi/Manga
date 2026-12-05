import axios, { AxiosError, type AxiosRequestConfig } from 'axios'
import { AUTH_CONFIG } from '@/constants/auth'
import { ApiError, type ApiEnvelope } from '@/types/api'

type TokenProvider = () => string | null | undefined
type UnauthorizedHandler = (token: string | null | undefined, error: ApiError) => void

let getToken: TokenProvider = () => null
let onUnauthorized: UnauthorizedHandler | null = null

/** 由 authStore 在应用初始化时注入令牌读取与失效清理逻辑。 */
export function configureHttpAuth(handlers: {
  getAccessToken: TokenProvider
  onUnauthorized?: UnauthorizedHandler
}) {
  getToken = handlers.getAccessToken
  onUnauthorized = handlers.onUnauthorized ?? null
}

/** 共享 Axios 实例：统一 REST 基准地址与响应信封解包（不写死全局 Content-Type，避免覆盖 FormData 的 multipart 边界）。 */
export const httpClient = axios.create({
  baseURL: AUTH_CONFIG.apiBaseUrl,
})

httpClient.interceptors.request.use((config) => {
  if (typeof FormData !== 'undefined' && config.data instanceof FormData) {
    // 使用 Axios 的 false 标记彻底禁止发送 Content-Type（防止被 transformRequest 转 JSON 或被 dispatchRequest 补成 x-www-form-urlencoded），
    // 让浏览器自动生成携带 boundary 的 multipart/form-data。
    config.headers.set('Content-Type', false)
  }
  return config
})

export interface ApiRequestOptions extends AxiosRequestConfig {
  /** 显式覆盖令牌（例如测试 fixture 传入）；未传时自动从 authStore 读取。 */
  accessToken?: string | null
  /** 是否跳过自动附加 Authorization 请求头。 */
  skipAuth?: boolean
  fallbackError?: string
  timeoutError?: string
}

/**
 * 发起 REST 请求并自动校验 `{ success, data, message, code }` 响应信封。
 * SSE 流式接口不走本函数，请使用 `@/api/sseClient`。
 */
export async function apiRequest<T>(options: ApiRequestOptions): Promise<T> {
  const {
    accessToken,
    skipAuth = false,
    fallbackError = 'Unable to connect to Manga server',
    timeoutError,
    headers,
    ...axiosConfig
  } = options

  const resolvedToken = skipAuth ? null : (accessToken !== undefined ? accessToken : getToken())
  const requestHeaders: Record<string, string | false> = {}

  if (headers && typeof headers === 'object') {
    for (const [key, value] of Object.entries(headers as Record<string, unknown>)) {
      if (value !== undefined && value !== null) {
        requestHeaders[key] = String(value)
      }
    }
  }

  if (resolvedToken && !requestHeaders.Authorization) {
    requestHeaders.Authorization = `${AUTH_CONFIG.bearerType} ${resolvedToken}`
  }

  const isFormData = typeof FormData !== 'undefined' && axiosConfig.data instanceof FormData
  if (isFormData) {
    // 禁止附加 Content-Type，交由浏览器自动生成包含 boundary 的 multipart/form-data 请求头。
    for (const key of Object.keys(requestHeaders)) {
      if (key.toLowerCase() === 'content-type') delete requestHeaders[key]
    }
    requestHeaders['Content-Type'] = false
  } else {
    const hasContentType = Object.keys(requestHeaders).some((key) => key.toLowerCase() === 'content-type')
    if (!hasContentType) {
      requestHeaders['Content-Type'] = 'application/json'
    }
  }

  try {
    const response = await httpClient.request<ApiEnvelope<T>>({
      ...axiosConfig,
      headers: requestHeaders,
    })
    const payload = response.data
    if (!payload || !payload.success) {
      const apiError = new ApiError(payload?.message ?? fallbackError, {
        status: response.status,
        code: payload?.code ?? undefined,
      })
      if (resolvedToken && (response.status === 401 || apiError.code === 'USER_NOT_FOUND')) {
        onUnauthorized?.(resolvedToken, apiError)
      }
      throw apiError
    }
    return payload.data
  } catch (error) {
    if (error instanceof ApiError) throw error

    if (axios.isCancel(error) || (error instanceof AxiosError && error.code === 'ERR_CANCELED')) {
      throw error
    }

    if (error instanceof AxiosError) {
      if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') {
        throw new ApiError(timeoutError ?? fallbackError, {
          status: error.response?.status,
          code: error.code,
          cause: error,
        })
      }
      const payload = error.response?.data as Partial<ApiEnvelope<unknown>> | undefined
      const status = error.response?.status
      const apiError = new ApiError(payload?.message ?? fallbackError, {
        status,
        code: payload?.code ?? undefined,
        cause: error,
      })
      if (resolvedToken && (status === 401 || apiError.code === 'USER_NOT_FOUND')) {
        onUnauthorized?.(resolvedToken, apiError)
      }
      throw apiError
    }

    throw new ApiError(error instanceof Error ? error.message : fallbackError, { cause: error })
  }
}
