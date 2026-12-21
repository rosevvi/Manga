import { describe, expect, it } from 'vitest'
import { getErrorCode, getErrorMessage, getErrorStatus, isAbortError } from './errors'

describe('errors utility', () => {
  it('detects abort errors across AbortSignal, DOMException, Error, and plain objects', () => {
    const controller = new AbortController()
    expect(isAbortError(new Error('network error'), controller.signal)).toBe(false)

    controller.abort()
    expect(isAbortError(new Error('network error'), controller.signal)).toBe(true)

    const abortErr = new Error('aborted')
    abortErr.name = 'AbortError'
    expect(isAbortError(abortErr)).toBe(true)
    expect(isAbortError({ name: 'AbortError' })).toBe(true)
    expect(isAbortError('AbortError')).toBe(false)
    expect(isAbortError(null)).toBe(false)
  })

  it('extracts readable error messages, status codes, and business error codes safely', () => {
    expect(getErrorMessage(new Error('服务不可用'))).toBe('服务不可用')
    expect(getErrorMessage(new Error('   '), '默认错误')).toBe('默认错误')
    expect(getErrorMessage('请求超时')).toBe('请求超时')
    expect(getErrorMessage({ message: '权限不足' })).toBe('权限不足')
    expect(getErrorMessage({ code: 500 }, '未知错误')).toBe('未知错误')
    expect(getErrorMessage(undefined, '兜底消息')).toBe('兜底消息')

    expect(getErrorStatus({ status: 429 })).toBe(429)
    expect(getErrorStatus({ status: '500' })).toBeUndefined()
    expect(getErrorCode({ code: 'ACTIVE_RUN_CONFLICT' })).toBe('ACTIVE_RUN_CONFLICT')
    expect(getErrorCode({ code: 404 })).toBeUndefined()
  })
})
