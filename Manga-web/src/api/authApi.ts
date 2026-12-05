import { AUTH_CONFIG, AUTH_ENDPOINTS, AUTH_REQUEST_ERROR, wechatQrLoginStatusEndpoint } from '@/constants/auth'
import { apiRequest } from './httpClient'
import type {
  AuthResponse,
  AuthSession,
  UserProfile,
  WechatQrLoginSession,
  WechatQrLoginStatusResponse,
} from '@/types/auth'

/** 会话恢复共享同一个进行中的身份查询。 */
const pendingCurrentUsers = new Map<string, Promise<UserProfile>>()

interface AuthCallOptions {
  signal?: AbortSignal
}

interface SaveSessionOptions {
  preserveSessionId?: string
}

function authRequest<T>(
  path: string,
  options: {
    method?: string
    data?: unknown
    accessToken?: string | null
    skipAuth?: boolean
    signal?: AbortSignal
  } = {},
): Promise<T> {
  return apiRequest<T>({
    url: path,
    method: options.method ?? 'GET',
    data: options.data,
    accessToken: options.accessToken,
    skipAuth: options.skipAuth,
    signal: options.signal,
    timeout: AUTH_CONFIG.requestTimeoutMs,
    fallbackError: AUTH_REQUEST_ERROR.UNAVAILABLE,
    timeoutError: AUTH_REQUEST_ERROR.TIMEOUT,
  })
}

/** 从 JWT 载荷中安全解析 exp 过期时间戳（毫秒）；非 JWT 或解析失败返回 null。 */
export function parseJwtExpiryMs(accessToken: string | null | undefined): number | null {
  if (!accessToken) return null
  const segments = accessToken.split('.')
  if (segments.length < 2) return null
  try {
    const normalized = segments[1].replaceAll('-', '+').replaceAll('_', '/')
    const padded = normalized + '='.repeat((4 - (normalized.length % 4)) % 4)
    const decoded = typeof atob === 'function'
      ? atob(padded)
      : Buffer.from(padded, 'base64').toString('utf8')
    const payload = JSON.parse(decoded) as { exp?: unknown }
    return typeof payload.exp === 'number' && Number.isFinite(payload.exp) ? payload.exp * 1000 : null
  } catch {
    return null
  }
}

/** 生成当前登录会话的稳定本地标识。 */
function createSessionId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `session-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

/** 使用数据库账号和密码登录。 */
export function login(username: string, password: string): Promise<AuthResponse> {
  return authRequest<AuthResponse>(AUTH_ENDPOINTS.login, {
    method: 'POST',
    skipAuth: true,
    data: { username, password },
  })
}

/** 使用刷新令牌无感续期访问令牌与刷新令牌。 */
export function refreshAuthToken(refreshToken: string): Promise<AuthResponse> {
  return authRequest<AuthResponse>(AUTH_ENDPOINTS.refresh, {
    method: 'POST',
    skipAuth: true,
    data: { refreshToken },
  })
}

/** 退出登录并通知服务端吊销当前刷新令牌。 */
export function logoutSession(refreshToken?: string | null): Promise<void> {
  return authRequest<void>(AUTH_ENDPOINTS.logout, {
    method: 'POST',
    skipAuth: true,
    data: refreshToken ? { refreshToken } : {},
  })
}

/** 创建无需账号的短期游客身份。 */
export function loginAsGuest(): Promise<AuthResponse> {
  return authRequest<AuthResponse>(AUTH_ENDPOINTS.guestLogin, {
    method: 'POST',
    skipAuth: true,
  })
}

/** 创建微信公众号扫码登录二维码。 */
export function createWechatQrLogin(options: AuthCallOptions = {}): Promise<WechatQrLoginSession> {
  return authRequest<WechatQrLoginSession>(AUTH_ENDPOINTS.wechatQrLogin, {
    method: 'POST',
    skipAuth: true,
    signal: options.signal,
  })
}

/** 查询微信公众号扫码登录会话状态。 */
export function getWechatQrLoginStatus(
  loginToken: string,
  options: AuthCallOptions = {},
): Promise<WechatQrLoginStatusResponse> {
  return authRequest<WechatQrLoginStatusResponse>(wechatQrLoginStatusEndpoint(loginToken), {
    method: 'GET',
    skipAuth: true,
    signal: options.signal,
  })
}

/** 使用访问令牌重新获取当前身份。 */
export function getCurrentUser(accessToken: string): Promise<UserProfile> {
  const pending = pendingCurrentUsers.get(accessToken)
  if (pending) return pending
  const read = authRequest<UserProfile>(AUTH_ENDPOINTS.currentUser, {
    method: 'GET',
    accessToken,
  }).finally(() => pendingCurrentUsers.delete(accessToken))
  pendingCurrentUsers.set(accessToken, read)
  return read
}

/** 更新当前数据库用户的基础资料。 */
export function updateCurrentUser(accessToken: string, displayName: string): Promise<UserProfile> {
  return authRequest<UserProfile>(AUTH_ENDPOINTS.currentUser, {
    method: 'PUT',
    accessToken,
    data: { displayName },
  })
}

/** 校验当前密码后修改登录密码。 */
export function changeCurrentPassword(
  accessToken: string,
  currentPassword: string,
  newPassword: string,
): Promise<void> {
  return authRequest<void>(AUTH_ENDPOINTS.currentUserPassword, {
    method: 'PUT',
    accessToken,
    data: { currentPassword, newPassword },
  })
}

/** 从当前标签页会话中读取登录状态。 */
export function readAuthSession(): AuthSession | null {
  if (typeof window === 'undefined' || !window.sessionStorage) return null
  try {
    const rawSession = window.sessionStorage.getItem(AUTH_CONFIG.sessionKey)
    if (!rawSession) return null
    const parsed = JSON.parse(rawSession) as AuthSession
    if (!parsed?.accessToken || !parsed?.user) return null
    return {
      ...parsed,
      sessionId: parsed.sessionId ?? createSessionId(),
      accessTokenExpiresAt: parsed.accessTokenExpiresAt ?? parseJwtExpiryMs(parsed.accessToken),
    }
  } catch {
    try { window.sessionStorage.removeItem(AUTH_CONFIG.sessionKey) } catch { /* ignore */ }
    return null
  }
}

/** 保存后端签发的访问令牌、刷新令牌及身份信息。 */
export function saveAuthSession(authResponse: AuthResponse, options: SaveSessionOptions = {}): AuthSession {
  const now = Date.now()
  const accessTokenExpiresAt = typeof authResponse.expiresIn === 'number' && authResponse.expiresIn > 0
    ? now + authResponse.expiresIn * 1000
    : parseJwtExpiryMs(authResponse.accessToken)
  const refreshToken = authResponse.refreshToken ?? null
  const refreshTokenExpiresAt = refreshToken
    && typeof authResponse.refreshExpiresIn === 'number'
    && authResponse.refreshExpiresIn > 0
    ? now + authResponse.refreshExpiresIn * 1000
    : null
  const session: AuthSession = {
    sessionId: options.preserveSessionId ?? createSessionId(),
    accessToken: authResponse.accessToken,
    accessTokenExpiresAt,
    refreshToken,
    refreshTokenExpiresAt,
    user: authResponse.user,
  }
  if (typeof window !== 'undefined' && window.sessionStorage) {
    window.sessionStorage.setItem(AUTH_CONFIG.sessionKey, JSON.stringify(session))
  }
  return session
}

/** 替换会话中的最新用户资料并保留当前令牌信息。 */
export function updateAuthSessionUser(user: UserProfile): AuthSession | null {
  const currentSession = readAuthSession()
  if (!currentSession) return null

  const nextSession: AuthSession = { ...currentSession, user }
  if (typeof window !== 'undefined' && window.sessionStorage) {
    window.sessionStorage.setItem(AUTH_CONFIG.sessionKey, JSON.stringify(nextSession))
  }
  return nextSession
}

/** 清理当前标签页中的认证信息。 */
export function clearAuthSession(): void {
  if (typeof window !== 'undefined' && window.sessionStorage) {
    window.sessionStorage.removeItem(AUTH_CONFIG.sessionKey)
  }
}
