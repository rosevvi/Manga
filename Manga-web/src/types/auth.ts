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
  accessToken: string
  user: UserProfile
}

export interface AuthResponse {
  accessToken: string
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
