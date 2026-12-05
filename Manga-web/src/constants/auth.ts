/** 认证请求默认允许等待的时长，单位毫秒。 */
const DEFAULT_AUTH_REQUEST_TIMEOUT_MS = 20_000
const configuredAuthTimeout = Number(import.meta.env.VITE_AUTH_REQUEST_TIMEOUT_MS)
/** 在访问令牌过期前提前发起主动续期的缓冲时长，单位毫秒（5 分钟）。 */
const PROACTIVE_REFRESH_LEAD_MS = 5 * 60 * 1000
/** 连续主动续期定时器的最小等待间隔，防止短 TTL 下出现紧循环。 */
const MINIMUM_REFRESH_DELAY_MS = 5_000

/** 未提供自定义头像时，账号菜单和会话使用同一张头像。 */
export const DEFAULT_ACCOUNT_AVATAR = '/assets/shadow-awakening.png'

/** 认证接口与浏览器会话使用的集中配置。 */
export const AUTH_CONFIG = Object.freeze({
  apiBaseUrl: (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? 'http://localhost:8080/api/v1',
  sessionKey: 'manga.auth.session',
  bearerType: 'Bearer',
  usernameMaxLength: 64,
  displayNameMinLength: 2,
  displayNameMaxLength: 64,
  passwordMinLength: 8,
  passwordMaxLength: 128,
  minimumWechatPollIntervalMs: 1000,
  proactiveRefreshLeadMs: PROACTIVE_REFRESH_LEAD_MS,
  minimumRefreshDelayMs: MINIMUM_REFRESH_DELAY_MS,
  /** 请求和响应正文读取的整体时限，避免 fetch 永久挂起。 */
  requestTimeoutMs:
    Number.isFinite(configuredAuthTimeout) && configuredAuthTimeout > 0
      ? configuredAuthTimeout
      : DEFAULT_AUTH_REQUEST_TIMEOUT_MS,
})

/** 认证网络错误的统一公开描述。 */
export const AUTH_REQUEST_ERROR = Object.freeze({
  USER_NOT_FOUND: 'USER_NOT_FOUND',
  INVALID_REFRESH_TOKEN: 'INVALID_REFRESH_TOKEN',
  ACCOUNT_UNAVAILABLE: 'ACCOUNT_UNAVAILABLE',
  TIMEOUT: '登录请求超时，请检查网络后重试',
  UNAVAILABLE: '无法连接登录服务，请稍后重试',
} as const)

/** 外部登录会话状态。 */
export const EXTERNAL_LOGIN_STATUS = Object.freeze({
  WAITING: 'WAITING',
  CONFIRMED: 'CONFIRMED',
  CONSUMED: 'CONSUMED',
  EXPIRED: 'EXPIRED',
} as const)

/** 平台账号初始注册来源。 */
export const REGISTRATION_SOURCE = Object.freeze({
  PASSWORD: 'PASSWORD',
  WECHAT_OFFICIAL_ACCOUNT: 'WECHAT_OFFICIAL_ACCOUNT',
} as const)

/** 后端认证资源路径。 */
export const AUTH_ENDPOINTS = Object.freeze({
  login: '/auth/login',
  refresh: '/auth/refresh',
  logout: '/auth/logout',
  guestLogin: '/auth/guest',
  wechatQrLogin: '/auth/wechat/qr',
  currentUser: '/users/me',
  currentUserPassword: '/users/me/password',
} as const)

/** 构造指定微信扫码登录会话的状态接口。 */
export function wechatQrLoginStatusEndpoint(loginToken: string): string {
  return `${AUTH_ENDPOINTS.wechatQrLogin}/${encodeURIComponent(loginToken)}`
}
