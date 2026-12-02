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
})
