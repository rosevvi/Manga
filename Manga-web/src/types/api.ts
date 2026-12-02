/** 后端统一响应信封格式。 */
export interface ApiEnvelope<T> {
  success: boolean
  data: T
  message?: string | null
  code?: string | null
}

/** 标准化接口异常，携带 HTTP 状态码与后端业务错误码。 */
export class ApiError extends Error {
  readonly status?: number
  readonly code?: string

  constructor(message: string, options?: { status?: number; code?: string; cause?: unknown }) {
    super(message, options?.cause ? { cause: options.cause } : undefined)
    this.name = 'ApiError'
    this.status = options?.status
    this.code = options?.code
  }
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError
}
