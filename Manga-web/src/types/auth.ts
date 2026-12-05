export type RegistrationSource = 'PASSWORD' | 'WECHAT_OFFICIAL_ACCOUNT' | string

export type ExternalLoginStatus = 'WAITING' | 'CONFIRMED' | 'CONSUMED' | 'EXPIRED'

export interface UserProfile {
  id: number | string
  username: string
  displayName: string
  roles?: string[]
  guest?: boolean
  status?: string
  registrationSource?: RegistrationSource
  createdAt?: string
  updatedAt?: string
}

export interface AuthSession {
  /** 单次登录会话的稳定标识；同一次登录内静默续期保持不变。 */
  sessionId?: string
  /** 当前最新的访问令牌（JWT）。 */
  accessToken: string
  /** 访问令牌过期时间戳（毫秒）。 */
  accessTokenExpiresAt?: number | null
  /** 用于无感续期的刷新令牌；临时游客为空。 */
  refreshToken?: string | null
  /** 刷新令牌过期时间戳（毫秒）；临时游客为空。 */
  refreshTokenExpiresAt?: number | null
  user: UserProfile
}

export interface AuthResponse {
  tokenType?: string
  accessToken: string
  expiresIn?: number
  refreshToken?: string | null
  refreshExpiresIn?: number | null
  user: UserProfile
}

export interface WechatQrLoginSession {
  loginToken: string
  qrCodeUrl: string
  pollInterval: number
  expiresAt?: string
}

export interface WechatQrLoginStatusResponse {
  status: ExternalLoginStatus
  authentication?: AuthResponse | null
}
