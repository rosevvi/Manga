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

/** 使用数据库账号和密码登录。 */
export function login(username: string, password: string): Promise<AuthResponse> {
  return authRequest<AuthResponse>(AUTH_ENDPOINTS.login, {
    method: 'POST',
    skipAuth: true,
    data: { username, password },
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
  try {
    const rawSession = window.sessionStorage.getItem(AUTH_CONFIG.sessionKey)
    if (!rawSession) return null
    return JSON.parse(rawSession) as AuthSession
  } catch {
    try { window.sessionStorage.removeItem(AUTH_CONFIG.sessionKey) } catch { /* ignore */ }
    return null
  }
}

/** 保存后端签发的令牌和身份信息。 */
export function saveAuthSession(authResponse: AuthResponse): AuthSession {
  const session: AuthSession = {
    accessToken: authResponse.accessToken,
    user: authResponse.user,
  }
  window.sessionStorage.setItem(AUTH_CONFIG.sessionKey, JSON.stringify(session))
  return session
}

/** 替换会话中的最新用户资料并保留访问令牌。 */
export function updateAuthSessionUser(user: UserProfile): AuthSession | null {
  const currentSession = readAuthSession()
  if (!currentSession) return null

  const nextSession: AuthSession = { ...currentSession, user }
  window.sessionStorage.setItem(AUTH_CONFIG.sessionKey, JSON.stringify(nextSession))
  return nextSession
}

/** 清理当前标签页中的认证信息。 */
export function clearAuthSession(): void {
  window.sessionStorage.removeItem(AUTH_CONFIG.sessionKey)
}
