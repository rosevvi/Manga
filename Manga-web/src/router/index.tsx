import { useEffect } from 'react'
import { createBrowserRouter, Navigate, Outlet, useNavigate } from 'react-router'
import { useTranslation } from 'react-i18next'
import { getCurrentUser } from '@/api/authApi'
import { AUTH_CONFIG, AUTH_REQUEST_ERROR } from '@/constants/auth'
import { APP_ROUTE } from '@/constants/routes'
import { isApiError } from '@/types/api'
import { useAuthStore } from '@/stores/authStore'
import LandingPage from '@/features/landing/LandingPage'
import ConsoleLayout from '@/features/console/ConsoleLayout'
import LoginModal from '@/features/auth/LoginModal'

/** 应用根外壳：启动时校验身份，并在访问令牌临近过期或页面唤醒时自动后台无感续期。 */
function RootLayout() {
  const sessionToken = useAuthStore((state) => state.sessionToken)
  const accessTokenExpiresAt = useAuthStore((state) => state.session?.accessTokenExpiresAt ?? null)
  const hasRefreshToken = useAuthStore((state) => Boolean(state.session?.refreshToken))
  const updateUser = useAuthStore((state) => state.updateUser)
  const clearSession = useAuthStore((state) => state.clearSession)
  const refreshSession = useAuthStore((state) => state.refreshSession)

  useEffect(() => {
    if (!sessionToken) return undefined
    let stopped = false
    getCurrentUser(sessionToken)
      .then((user) => {
        if (!stopped && useAuthStore.getState().sessionToken === sessionToken) {
          updateUser(user)
        }
      })
      .catch((error: unknown) => {
        const invalidSession = isApiError(error)
          && (error.status === 401 || error.code === AUTH_REQUEST_ERROR.USER_NOT_FOUND)
        if (stopped || !invalidSession || useAuthStore.getState().sessionToken !== sessionToken) return
        clearSession('expired')
      })
    return () => { stopped = true }
  }, [sessionToken, clearSession, updateUser])

  useEffect(() => {
    if (!sessionToken || !hasRefreshToken || !accessTokenExpiresAt) return undefined
    let stopped = false
    let timerId: number | undefined

    const triggerRefresh = () => {
      if (stopped) return
      void refreshSession().catch(() => {
        // 后台静默续期遇到网络抖动时不打断用户，等待下次唤醒或请求 401 时继续重试。
      })
    }

    const remainingMs = accessTokenExpiresAt - Date.now()
    const delayMs = remainingMs <= 0
      ? 0
      : Math.max(AUTH_CONFIG.minimumRefreshDelayMs, remainingMs - AUTH_CONFIG.proactiveRefreshLeadMs)
    timerId = window.setTimeout(triggerRefresh, delayMs)

    const handleVisibilityChange = () => {
      if (document.hidden) return
      if (Date.now() >= accessTokenExpiresAt - AUTH_CONFIG.proactiveRefreshLeadMs) {
        triggerRefresh()
      }
    }
    document.addEventListener('visibilitychange', handleVisibilityChange)

    return () => {
      stopped = true
      if (timerId !== undefined) window.clearTimeout(timerId)
      document.removeEventListener('visibilitychange', handleVisibilityChange)
    }
  }, [sessionToken, hasRefreshToken, accessTokenExpiresAt, refreshSession])

  return <Outlet />
}

/** 控制台路由守卫：未登录时重定向回首页，令牌彻底失效时提示重新登录，杜绝展示假占位账号。 */
function ConsoleRoutePage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const authSession = useAuthStore((state) => state.session)
  const sessionToken = useAuthStore((state) => state.sessionToken)
  const sessionExpired = useAuthStore((state) => state.sessionExpired)
  const setSession = useAuthStore((state) => state.setSession)
  const logout = useAuthStore((state) => state.logout)
  const updateUser = useAuthStore((state) => state.updateUser)
  const dismissSessionExpired = useAuthStore((state) => state.dismissSessionExpired)

  if (!authSession) {
    if (!sessionExpired) {
      return <Navigate to={APP_ROUTE.HOME} replace />
    }
    return (
      <div className="min-h-screen bg-[#09090b] text-zinc-100">
        <LoginModal
          notice={t('login.sessionExpired')}
          onClose={() => {
            dismissSessionExpired()
            navigate(APP_ROUTE.HOME, { replace: true })
          }}
          onAuthenticated={(authResponse) => {
            setSession(authResponse)
          }}
        />
      </div>
    )
  }

  return (
    <ConsoleLayout
      authSession={authSession}
      stableAccessToken={sessionToken ?? authSession.accessToken}
      onExit={() => navigate(APP_ROUTE.HOME)}
      onLogout={() => {
        logout()
        navigate(APP_ROUTE.HOME)
      }}
      onUserUpdated={updateUser}
    />
  )
}

export const router = createBrowserRouter([
  {
    path: '/',
    element: <RootLayout />,
    children: [
      { index: true, element: <LandingPage /> },
      { path: 'console', element: <ConsoleRoutePage /> },
      { path: 'console/*', element: <ConsoleRoutePage /> },
      { path: '*', element: <Navigate to={APP_ROUTE.HOME} replace /> },
    ],
  },
])
