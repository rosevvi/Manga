import { create } from 'zustand'
import {
  clearAuthSession,
  readAuthSession,
  saveAuthSession,
  updateAuthSessionUser,
} from '@/api/authApi'
import { configureHttpAuth } from '@/api/httpClient'
import { queryClient } from '@/lib/queryClient'
import type { AuthResponse, AuthSession, UserProfile } from '@/types/auth'

interface AuthState {
  session: AuthSession | null
  setSession: (authResponse: AuthResponse) => AuthSession
  updateUser: (user: UserProfile) => AuthSession | null
  clearSession: () => void
  syncFromStorage: () => void
}

export const useAuthStore = create<AuthState>((set) => ({
  session: typeof window !== 'undefined' ? readAuthSession() : null,

  setSession: (authResponse) => {
    const next = saveAuthSession(authResponse)
    set({ session: next })
    return next
  },

  updateUser: (user) => {
    const next = updateAuthSessionUser(user)
    if (next) {
      set({ session: next })
    }
    return next
  },

  clearSession: () => {
    clearAuthSession()
    set({ session: null })
    queryClient.clear()
  },

  syncFromStorage: () => {
    set({ session: typeof window !== 'undefined' ? readAuthSession() : null })
  },
}))

// 将 Axios 鉴权拦截器绑定到 Zustand 会话状态。
configureHttpAuth({
  getAccessToken: () => useAuthStore.getState().session?.accessToken ?? null,
  onUnauthorized: (token) => {
    const currentToken = useAuthStore.getState().session?.accessToken
    if (token && currentToken === token) {
      useAuthStore.getState().clearSession()
    }
  },
})
