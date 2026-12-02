import { useEffect } from 'react'
import { createBrowserRouter, Navigate, Outlet, useNavigate } from 'react-router'
import { getCurrentUser, readAuthSession } from '@/api/authApi'
import { AUTH_REQUEST_ERROR } from '@/constants/auth'
import { APP_ROUTE } from '@/constants/routes'
import { isApiError } from '@/types/api'
import { useAuthStore } from '@/stores/authStore'
import LandingPage from '@/features/landing/LandingPage'
import ConsoleLayout from '@/features/console/ConsoleLayout'

/** 应用根外壳：启动时校验一次已存储的会话令牌，失效则自动清理。 */
function RootLayout() {
  const accessToken = useAuthStore((state) => state.session?.accessToken)
  const updateUser = useAuthStore((state) => state.updateUser)
  const clearSession = useAuthStore((state) => state.clearSession)

  useEffect(() => {
    if (!accessToken) return undefined
    let stopped = false
    getCurrentUser(accessToken)
      .then((user) => {
        if (!stopped && useAuthStore.getState().session?.accessToken === accessToken) {
          updateUser(user)
        }
      })
      .catch((error: unknown) => {
        const invalidSession = isApiError(error)
          && (error.status === 401 || error.code === AUTH_REQUEST_ERROR.USER_NOT_FOUND)
        if (stopped || !invalidSession || readAuthSession()?.accessToken !== accessToken) return
        clearSession()
      })
    return () => { stopped = true }
  }, [accessToken, clearSession, updateUser])

  return <Outlet />
}

/** 控制台路由适配器：连接 Zustand 登录态与 React Router 导航。 */
function ConsoleRoutePage() {
  const navigate = useNavigate()
  const authSession = useAuthStore((state) => state.session)
  const clearSession = useAuthStore((state) => state.clearSession)
  const updateUser = useAuthStore((state) => state.updateUser)

  return (
    <ConsoleLayout
      authSession={authSession}
      onExit={() => navigate(APP_ROUTE.HOME)}
      onLogout={() => {
        clearSession()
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
