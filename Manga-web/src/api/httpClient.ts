import axios, { AxiosError, type AxiosRequestConfig } from 'axios'
import { AUTH_CONFIG, AUTH_REQUEST_ERROR } from '@/constants/auth'
import { ApiError, type ApiEnvelope } from '@/types/api'

type TokenProvider = () => string | null | undefined
type TokenResolver = (requestedToken?: string | null) => string | null | undefined
type TokenRefresher = (failedToken: string) => Promise<string | null>
type UnauthorizedHandler = (token: string | null | undefined, error: ApiError) => void

let getToken: TokenProvider = () => null
let resolveToken: TokenResolver | null = null
let refreshToken: TokenRefresher | null = null
let onUnauthorized: UnauthorizedHandler | null = null

/** 由 authStore 在应用初始化时注入令牌读取、自动续期与失效清理逻辑。 */
export function configureHttpAuth(handlers: {
  getAccessToken: TokenProvider
  resolveAccessToken?: TokenResolver
  refreshAccessToken?: TokenRefresher
  onUnauthorized?: UnauthorizedHandler
}) {
  getToken = handlers.getAccessToken
  resolveToken = handlers.resolveAccessToken ?? null
  refreshToken = handlers.refreshAccessToken ?? null
  onUnauthorized = handlers.onUnauthorized ?? null
}

/** 解析最终用于鉴权的最新有效访问令牌（兼容静默轮换后的旧会话令牌引用）。 */
export function resolveHttpAccessToken(requestedToken?: string | null): string | null | undefined {
  if (resolveToken) {
    return resolveToken(requestedToken)
  }
  return requestedToken !== undefined ? requestedToken : getToken()
}

/** 供 SSE 客户端复用的单飞访问令牌续期钩子。 */
export async function refreshHttpAccessToken(failedToken: string): Promise<string | null> {
  if (!refreshToken) return null
  return refreshToken(failedToken)
}

/** 供 SSE 客户端复用的未认证失效通知钩子。 */
export function notifyHttpUnauthorized(token: string | null | undefined, error: ApiError): void {
  onUnauthorized?.(token, error)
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
 * 遇到 401 且配置了令牌续期器时，透明执行单次无感续期并自动重放原请求。
 * SSE 流式接口不走本函数，请使用 `@/api/sseClient`。
 */
export async function apiRequest<T>(options: ApiRequestOptions): Promise<T> {
  const initialToken = options.skipAuth ? null : resolveHttpAccessToken(options.accessToken)
  return executeApiRequest<T>(options, initialToken, false)
}

async function executeApiRequest<T>(
  options: ApiRequestOptions,
  resolvedToken: string | null | undefined,
  retriedAfterRefresh: boolean,
): Promise<T> {
  const {
    accessToken: _ignoredAccessToken,
    skipAuth = false,
    fallbackError = 'Unable to connect to Manga server',
    timeoutError,
    headers,
    ...axiosConfig
  } = options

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

  const handleAuthError = async (apiError: ApiError): Promise<T> => {
    if (!skipAuth && resolvedToken) {
      if (apiError.status === 401 && !retriedAfterRefresh && refreshToken) {
        let nextToken: string | null = null
        try {
          nextToken = await refreshToken(resolvedToken)
        } catch {
          // 续期链路遭遇临时网络或 5xx 异常时不清空会话，直接把本次错误抛回调用方。
          throw apiError
        }
        if (nextToken) {
          return executeApiRequest<T>(options, nextToken, true)
        }
      }
      if (apiError.status === 401 || apiError.code === AUTH_REQUEST_ERROR.USER_NOT_FOUND) {
        onUnauthorized?.(resolvedToken, apiError)
      }
    }
    throw apiError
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
      return await handleAuthError(apiError)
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
      return await handleAuthError(apiError)
    }

    throw new ApiError(error instanceof Error ? error.message : fallbackError, { cause: error })
  }
}
