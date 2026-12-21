/**
 * 判断未知异常是否属于请求取消（AbortController / AbortError），避免在业务层使用 `catch (e: any)`。
 *
 * @param error 捕获到的未知异常对象
 * @param signal 可选的关联 AbortSignal
 * @returns 当信号已取消或异常名称为 AbortError 时返回 true
 */
export function isAbortError(error: unknown, signal?: AbortSignal | null): boolean {
  if (signal?.aborted) return true
  if (error instanceof DOMException && error.name === 'AbortError') return true
  if (error instanceof Error && error.name === 'AbortError') return true
  if (typeof error === 'object' && error !== null && 'name' in error) {
    return (error as { name?: unknown }).name === 'AbortError'
  }
  return false
}

/**
 * 从未知异常对象中安全提取可读错误消息，统一替代散落的 `failure instanceof Error ? ... : String(failure)`。
 *
 * @param error 捕获到的未知异常对象
 * @param fallback 当异常中无法提取非空消息时返回的兜底文案
 * @returns 可展示给用户的错误消息文本
 */
export function getErrorMessage(error: unknown, fallback = '操作失败，请稍后重试'): string {
  if (error instanceof Error) {
    const trimmed = error.message.trim()
    return trimmed || fallback
  }
  if (typeof error === 'string') {
    const trimmed = error.trim()
    return trimmed || fallback
  }
  if (typeof error === 'object' && error !== null && 'message' in error) {
    const candidate = (error as { message?: unknown }).message
    if (typeof candidate === 'string' && candidate.trim()) {
      return candidate.trim()
    }
  }
  return fallback
}

/**
 * 从未知异常对象中安全提取 HTTP 状态码（若有）。
 *
 * @param error 捕获到的未知异常对象
 * @returns 数字类型的 HTTP 状态码，不存在时返回 undefined
 */
export function getErrorStatus(error: unknown): number | undefined {
  if (typeof error === 'object' && error !== null && 'status' in error) {
    const status = (error as { status?: unknown }).status
    return typeof status === 'number' ? status : undefined
  }
  return undefined
}

/**
 * 从未知异常对象中安全提取业务错误码（若有）。
 *
 * @param error 捕获到的未知异常对象
 * @returns 字符串类型的业务错误码，不存在时返回 undefined
 */
export function getErrorCode(error: unknown): string | undefined {
  if (typeof error === 'object' && error !== null && 'code' in error) {
    const code = (error as { code?: unknown }).code
    return typeof code === 'string' ? code : undefined
  }
  return undefined
}
