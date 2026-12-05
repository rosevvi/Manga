import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { parseJwtExpiryMs } from '@/api/authApi'
import { httpClient, resolveHttpAccessToken } from '@/api/httpClient'
import { bindHttpAuthToStore, useAuthStore } from './authStore'

function createJwtWithExp(expSeconds: number): string {
  const header = Buffer.from(JSON.stringify({ alg: 'HS256', typ: 'JWT' })).toString('base64url')
  const payload = Buffer.from(JSON.stringify({ sub: 'creator', exp: expSeconds })).toString('base64url')
  return `${header}.${payload}.signature`
}

describe('authStore token renewal lifecycle', () => {
  beforeEach(() => {
    bindHttpAuthToStore()
    useAuthStore.getState().clearSession('manual')
  })

  afterEach(() => {
    vi.restoreAllMocks()
    useAuthStore.getState().clearSession('manual')
  })

  it('decodes JWT exp claim into milliseconds', () => {
    const expSeconds = 1_800_000_000
    expect(parseJwtExpiryMs(createJwtWithExp(expSeconds))).toBe(expSeconds * 1000)
    expect(parseJwtExpiryMs('not-a-jwt')).toBeNull()
  })

  it('deduplicates concurrent refreshes, keeps stable sessionToken, and resolves stale token references to latest JWT', async () => {
    const initialToken = createJwtWithExp(1_800_000_000)
    const rotatedToken = createJwtWithExp(1_800_007_200)

    useAuthStore.getState().setSession({
      accessToken: initialToken,
      expiresIn: 7200,
      refreshToken: 'mrt_refresh_1',
      refreshExpiresIn: 604800,
      user: { id: 1, username: 'creator', displayName: 'Creator', roles: ['USER'] },
    })
    const stableBefore = useAuthStore.getState().sessionToken
    const sessionIdBefore = useAuthStore.getState().session?.sessionId

    const requestSpy = vi.spyOn(httpClient, 'request').mockResolvedValueOnce({
      status: 200,
      data: {
        success: true,
        data: {
          accessToken: rotatedToken,
          expiresIn: 7200,
          refreshToken: 'mrt_refresh_2',
          refreshExpiresIn: 604800,
          user: { id: 1, username: 'creator', displayName: 'Creator Updated', roles: ['USER', 'ADMIN'] },
        },
      },
    } as never)

    const [firstResult, secondResult] = await Promise.all([
      useAuthStore.getState().refreshSession(initialToken),
      useAuthStore.getState().refreshSession(initialToken),
    ])

    expect(requestSpy).toHaveBeenCalledTimes(1)
    expect(firstResult?.accessToken).toBe(rotatedToken)
    expect(secondResult?.accessToken).toBe(rotatedToken)
    expect(useAuthStore.getState().session?.refreshToken).toBe('mrt_refresh_2')
    expect(useAuthStore.getState().session?.sessionId).toBe(sessionIdBefore)
    // 同次登录静默续期不得改变稳定 sessionToken，避免编辑器组件重置草稿。
    expect(useAuthStore.getState().sessionToken).toBe(stableBefore)
    // 持有旧稳定令牌引用的调用方会被透明映射到最新轮换后的 JWT。
    expect(resolveHttpAccessToken(stableBefore)).toBe(rotatedToken)
    // 非当前会话的外部测试令牌保持原样不被替换。
    expect(resolveHttpAccessToken('unrelated-test-token')).toBe('unrelated-test-token')
  })

  it('marks sessionExpired when refresh endpoint rejects with 401 INVALID_REFRESH_TOKEN', async () => {
    useAuthStore.getState().setSession({
      accessToken: 'jwt-old',
      expiresIn: 7200,
      refreshToken: 'mrt_expired',
      refreshExpiresIn: 604800,
      user: { id: 1, username: 'creator', displayName: 'Creator', roles: ['USER'] },
    })

    vi.spyOn(httpClient, 'request').mockResolvedValueOnce({
      status: 401,
      data: { success: false, message: '登录状态已过期，请重新登录', code: 'INVALID_REFRESH_TOKEN' },
    } as never)

    const result = await useAuthStore.getState().refreshSession('jwt-old')
    expect(result).toBeNull()
    expect(useAuthStore.getState().session).toBeNull()
    expect(useAuthStore.getState().sessionToken).toBeNull()
    expect(useAuthStore.getState().sessionExpired).toBe(true)
  })

  it('preserves session on transient 503 refresh error', async () => {
    useAuthStore.getState().setSession({
      accessToken: 'jwt-old',
      expiresIn: 7200,
      refreshToken: 'mrt_valid',
      refreshExpiresIn: 604800,
      user: { id: 1, username: 'creator', displayName: 'Creator', roles: ['USER'] },
    })

    vi.spyOn(httpClient, 'request').mockResolvedValueOnce({
      status: 503,
      data: { success: false, message: 'Service temporarily unavailable', code: 'SERVICE_UNAVAILABLE' },
    } as never)

    await expect(useAuthStore.getState().refreshSession('jwt-old')).rejects.toMatchObject({ status: 503 })
    expect(useAuthStore.getState().session?.accessToken).toBe('jwt-old')
    expect(useAuthStore.getState().sessionExpired).toBe(false)
  })

  it('revokes refresh token on logout and does not mark sessionExpired', async () => {
    useAuthStore.getState().setSession({
      accessToken: 'jwt-active',
      expiresIn: 7200,
      refreshToken: 'mrt_logout_me',
      refreshExpiresIn: 604800,
      user: { id: 1, username: 'creator', displayName: 'Creator', roles: ['USER'] },
    })

    const requestSpy = vi.spyOn(httpClient, 'request').mockResolvedValueOnce({
      status: 200,
      data: { success: true, data: null },
    } as never)

    useAuthStore.getState().logout()
    await Promise.resolve()

    expect(requestSpy).toHaveBeenCalledWith(expect.objectContaining({
      url: '/auth/logout',
      method: 'POST',
      data: { refreshToken: 'mrt_logout_me' },
    }))
    expect(useAuthStore.getState().session).toBeNull()
    expect(useAuthStore.getState().sessionExpired).toBe(false)
  })
})
