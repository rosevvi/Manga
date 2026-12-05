import { afterEach, describe, expect, it, vi } from 'vitest'
import { apiRequest, configureHttpAuth, httpClient } from './httpClient'
import { ApiError } from '@/types/api'

describe('httpClient apiRequest', () => {
  afterEach(() => {
    vi.restoreAllMocks()
    configureHttpAuth({ getAccessToken: () => null })
  })

  it('unwraps backend envelope and attaches bearer token from auth provider', async () => {
    configureHttpAuth({ getAccessToken: () => 'store-token' })
    const requestSpy = vi.spyOn(httpClient, 'request').mockResolvedValueOnce({
      status: 200,
      data: { success: true, data: { id: 42 } },
    } as never)

    const result = await apiRequest<{ id: number }>({ url: '/projects', method: 'GET' })
    expect(result).toEqual({ id: 42 })
    expect(requestSpy).toHaveBeenCalledWith(expect.objectContaining({
      url: '/projects',
      headers: expect.objectContaining({ Authorization: 'Bearer store-token' }),
    }))
  })

  it('throws ApiError and invokes unauthorized handler on 401 envelope error', async () => {
    const onUnauthorized = vi.fn()
    configureHttpAuth({ getAccessToken: () => 'expired-token', onUnauthorized })
    vi.spyOn(httpClient, 'request').mockResolvedValueOnce({
      status: 401,
      data: { success: false, message: 'Token expired', code: 'UNAUTHORIZED' },
    } as never)

    await expect(apiRequest({ url: '/users/me' })).rejects.toMatchObject({
      name: 'ApiError',
      message: 'Token expired',
      status: 401,
      code: 'UNAUTHORIZED',
    })
    expect(onUnauthorized).toHaveBeenCalledWith('expired-token', expect.any(ApiError))
  })

  it('omits Content-Type for FormData uploads so the browser sets multipart boundary', async () => {
    const captured: { headerJson?: Record<string, unknown>; data?: unknown } = {}
    const formData = new FormData()
    formData.append('subDir', 'project-covers')

    const result = await apiRequest<{ url: string }>({
      url: '/uploads/images',
      method: 'POST',
      data: formData,
      accessToken: 'upload-token',
      adapter: async (config) => {
        captured.headerJson = config.headers.toJSON() as Record<string, unknown>
        captured.data = config.data
        return {
          data: { success: true, data: { url: '/uploads/project-covers/demo.png' } },
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      },
    })

    expect(result).toEqual({ url: '/uploads/project-covers/demo.png' })
    expect(captured.headerJson?.['Content-Type']).toBeUndefined()
    expect(captured.headerJson?.Authorization).toBe('Bearer upload-token')
    expect(captured.data).toBeInstanceOf(FormData)
  })

  it('sets application/json Content-Type for serialized JSON payloads', async () => {
    let capturedContentType: unknown

    await apiRequest({
      url: '/projects',
      method: 'POST',
      data: JSON.stringify({ name: 'Demo' }),
      accessToken: 'token',
      adapter: async (config) => {
        capturedContentType = config.headers.get('Content-Type')
        return {
          data: { success: true, data: { id: 1 } },
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      },
    })

    expect(capturedContentType).toBe('application/json')
  })

  it('refreshes access token once and retries request transparently on 401', async () => {
    const refreshAccessToken = vi.fn().mockResolvedValue('fresh-token')
    const onUnauthorized = vi.fn()
    configureHttpAuth({
      getAccessToken: () => 'expired-token',
      refreshAccessToken,
      onUnauthorized,
    })

    const requestSpy = vi.spyOn(httpClient, 'request')
      .mockResolvedValueOnce({
        status: 401,
        data: { success: false, message: 'Token expired', code: 'UNAUTHORIZED' },
      } as never)
      .mockResolvedValueOnce({
        status: 200,
        data: { success: true, data: { ok: true } },
      } as never)

    const result = await apiRequest<{ ok: boolean }>({ url: '/projects', method: 'GET' })
    expect(result).toEqual({ ok: true })
    expect(refreshAccessToken).toHaveBeenCalledTimes(1)
    expect(refreshAccessToken).toHaveBeenCalledWith('expired-token')
    expect(requestSpy).toHaveBeenNthCalledWith(2, expect.objectContaining({
      headers: expect.objectContaining({ Authorization: 'Bearer fresh-token' }),
    }))
    expect(onUnauthorized).not.toHaveBeenCalled()
  })

  it('preserves session without calling onUnauthorized when refresh fails due to transient network error', async () => {
    const refreshAccessToken = vi.fn().mockRejectedValue(new Error('Network down'))
    const onUnauthorized = vi.fn()
    configureHttpAuth({
      getAccessToken: () => 'expired-token',
      refreshAccessToken,
      onUnauthorized,
    })

    vi.spyOn(httpClient, 'request').mockResolvedValueOnce({
      status: 401,
      data: { success: false, message: 'Token expired', code: 'UNAUTHORIZED' },
    } as never)

    await expect(apiRequest({ url: '/projects', method: 'GET' })).rejects.toMatchObject({
      status: 401,
      code: 'UNAUTHORIZED',
    })
    expect(refreshAccessToken).toHaveBeenCalledWith('expired-token')
    expect(onUnauthorized).not.toHaveBeenCalled()
  })

  it('invokes onUnauthorized when refresh returns null (terminal expiration)', async () => {
    const refreshAccessToken = vi.fn().mockResolvedValue(null)
    const onUnauthorized = vi.fn()
    configureHttpAuth({
      getAccessToken: () => 'expired-token',
      refreshAccessToken,
      onUnauthorized,
    })

    vi.spyOn(httpClient, 'request').mockResolvedValueOnce({
      status: 401,
      data: { success: false, message: 'Token expired', code: 'UNAUTHORIZED' },
    } as never)

    await expect(apiRequest({ url: '/projects', method: 'GET' })).rejects.toMatchObject({
      status: 401,
    })
    expect(onUnauthorized).toHaveBeenCalledWith('expired-token', expect.any(ApiError))
  })
})
