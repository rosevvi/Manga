import { create } from 'zustand'
import {
  clearAuthSession,
  logoutSession,
  readAuthSession,
  refreshAuthToken,
  saveAuthSession,
  updateAuthSessionUser,
} from '@/api/authApi'
import { configureHttpAuth } from '@/api/httpClient'
import { AUTH_REQUEST_ERROR } from '@/constants/auth'
import { queryClient } from '@/lib/queryClient'
import { isApiError } from '@/types/api'
import type { AuthResponse, AuthSession, UserProfile } from '@/types/auth'

export type ClearSessionReason = 'manual' | 'expired'

interface AuthState {
  /** 当前实时登录会话（含最新 accessToken 与 refreshToken）。 */
  session: AuthSession | null
  /** 同一次登录生命周期内保持稳定的会话令牌引用，避免静默续期导致编辑器 useEffect 重置草稿。 */
  sessionToken: string | null
  /** 标记登录态是否因令牌过期/吊销而被动失效，用于在控制台弹出重新登录提示。 */
  sessionExpired: boolean
  setSession: (authResponse: AuthResponse) => AuthSession
  applyRefreshedSession: (authResponse: AuthResponse) => AuthSession | null
  updateUser: (user: UserProfile) => AuthSession | null
  refreshSession: (failedAccessToken?: string | null) => Promise<AuthSession | null>
  logout: () => void
  clearSession: (reason?: ClearSessionReason) => void
  dismissSessionExpired: () => void
  syncFromStorage: () => void
}

/** 记录当前登录会话内曾轮换过的旧访问令牌，使并发/缓存引用的请求能透明映射到最新令牌。 */
const rotatedSessionTokens = new Set<string>()
/** 单飞令牌续期锁，避免多个并发 401 或定时器同时重复调用 /auth/refresh。 */
let inflightRefresh: Promise<AuthSession | null> | null = null

/** 判断给定令牌是否属于当前活跃登录会话（最新令牌、稳定会话句柄或本会话已轮换的旧令牌）。 */
function isCurrentSessionToken(token: string | null | undefined): boolean {
  if (!token) return false
  const { session, sessionToken } = useAuthStore.getState()
  if (!session) return false
  return token === session.accessToken
    || token === sessionToken
    || rotatedSessionTokens.has(token)
}

/** 判断刷新接口返回的错误是否意味着刷新令牌本身已不可恢复（过期、已吊销或账号禁用）。 */
function isTerminalRefreshAuthError(error: unknown): boolean {
  if (!isApiError(error)) return false
  return error.status === 401
    || error.status === 403
    || error.code === AUTH_REQUEST_ERROR.INVALID_REFRESH_TOKEN
    || error.code === AUTH_REQUEST_ERROR.ACCOUNT_UNAVAILABLE
    || error.code === AUTH_REQUEST_ERROR.USER_NOT_FOUND
}

const initialSession = typeof window !== 'undefined' ? readAuthSession() : null

export const useAuthStore = create<AuthState>((set, get) => ({
  session: initialSession,
  sessionToken: initialSession?.accessToken ?? null,
  sessionExpired: false,

  setSession: (authResponse) => {
    rotatedSessionTokens.clear()
    inflightRefresh = null
    const next = saveAuthSession(authResponse)
    set({
      session: next,
      sessionToken: next.accessToken,
      sessionExpired: false,
    })
    return next
  },

  applyRefreshedSession: (authResponse) => {
    const current = get().session
    if (!current) return null
    rotatedSessionTokens.add(current.accessToken)
    const next = saveAuthSession(authResponse, { preserveSessionId: current.sessionId })
    set({
      session: next,
      sessionExpired: false,
    })
    return next
  },

  updateUser: (user) => {
    const next = updateAuthSessionUser(user)
    if (next) {
      set({ session: next })
    }
    return next
  },

  refreshSession: async (failedAccessToken) => {
    const current = get().session
    if (!current) return null

    // 若调用方持有的是本会话已轮换前的旧令牌，说明其他请求已续期成功，直接复用最新会话。
    if (
      failedAccessToken
      && failedAccessToken !== current.accessToken
      && isCurrentSessionToken(failedAccessToken)
    ) {
      return current
    }

    if (inflightRefresh) {
      return inflightRefresh
    }

    const currentRefreshToken = current.refreshToken
    const currentSessionId = current.sessionId
    if (!currentRefreshToken) {
      return null
    }

    const run = (async (): Promise<AuthSession | null> => {
      try {
        const refreshed = await refreshAuthToken(currentRefreshToken)
        const latest = get().session
        // 续期期间用户已退出或切换为其他账号，忽略过期响应。
        if (!latest || latest.sessionId !== currentSessionId || latest.refreshToken !== currentRefreshToken) {
          return null
        }
        return get().applyRefreshedSession(refreshed)
      } catch (error) {
        if (isTerminalRefreshAuthError(error)) {
          const latest = get().session
          if (latest && latest.sessionId === currentSessionId) {
            get().clearSession('expired')
          }
          return null
        }
        // 网络抖动或服务短暂不可用时抛出异常，保留当前会话，待恢复后继续自动续期。
        throw error
      } finally {
        inflightRefresh = null
      }
    })()

    inflightRefresh = run
    return run
  },

  logout: () => {
    const refreshToken = get().session?.refreshToken
    if (refreshToken) {
      void logoutSession(refreshToken).catch(() => { /* ignore logout revocation failure */ })
    }
    get().clearSession('manual')
  },

  clearSession: (reason = 'manual') => {
    rotatedSessionTokens.clear()
    inflightRefresh = null
    clearAuthSession()
    set({
      session: null,
      sessionToken: null,
      sessionExpired: reason === 'expired',
    })
    queryClient.clear()
  },

  dismissSessionExpired: () => {
    set({ sessionExpired: false })
  },

  syncFromStorage: () => {
    rotatedSessionTokens.clear()
    inflightRefresh = null
    const stored = typeof window !== 'undefined' ? readAuthSession() : null
    set({
      session: stored,
      sessionToken: stored?.accessToken ?? null,
      sessionExpired: false,
    })
  },
}))

/** 绑定 Axios 与 SSE 客户端的实时令牌解析、单飞续期与失效回调。 */
export function bindHttpAuthToStore(): void {
  configureHttpAuth({
    getAccessToken: () => useAuthStore.getState().session?.accessToken ?? null,
    resolveAccessToken: (requestedToken) => {
      const liveToken = useAuthStore.getState().session?.accessToken ?? null
      if (requestedToken === undefined) {
        return liveToken
      }
      if (requestedToken && isCurrentSessionToken(requestedToken)) {
        return liveToken
      }
      return requestedToken
    },
    refreshAccessToken: async (failedToken) => {
      if (!isCurrentSessionToken(failedToken)) {
        return null
      }
      const next = await useAuthStore.getState().refreshSession(failedToken)
      return next?.accessToken ?? null
    },
    onUnauthorized: (token) => {
      if (token && isCurrentSessionToken(token)) {
        useAuthStore.getState().clearSession('expired')
      }
    },
  })
}

bindHttpAuthToStore()
