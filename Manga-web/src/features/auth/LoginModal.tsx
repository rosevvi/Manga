import { useEffect, useState, type ChangeEvent, type FormEvent } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  ArrowLeft,
  ArrowRight,
  LoaderCircle,
  LogIn,
  QrCode,
  RefreshCw,
  UserRound,
} from 'lucide-react'
import {
  createWechatQrLogin,
  getWechatQrLoginStatus,
  login,
  loginAsGuest,
} from '@/api/authApi'
import { AUTH_CONFIG, EXTERNAL_LOGIN_STATUS } from '@/constants/auth'
import { queryKeys } from '@/lib/queryClient'
import type { AuthResponse, ExternalLoginStatus, WechatQrLoginSession } from '@/types/auth'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogTitle,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'

type LoginView = 'password' | 'wechat'

interface Credentials {
  username: string
  password: string
}

interface LoginModalProps {
  notice?: string
  onClose: () => void
  onAuthenticated: (authResponse: AuthResponse) => void
}

const EMPTY_CREDENTIALS: Credentials = { username: '', password: '' }

/** 提供账号密码、微信公众号和游客登录方式的弹窗（TS + Tailwind + shadcn/ui + TanStack Query）。 */
export default function LoginModal({ notice, onClose, onAuthenticated }: LoginModalProps) {
  const { t } = useTranslation()
  const [view, setView] = useState<LoginView>('password')
  const [credentials, setCredentials] = useState<Credentials>(EMPTY_CREDENTIALS)
  const [error, setError] = useState('')
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<keyof Credentials, string>>>({})
  const [wechatSession, setWechatSession] = useState<WechatQrLoginSession | null>(null)
  const [wechatStatus, setWechatStatus] = useState<ExternalLoginStatus | null>(null)

  const accountMutation = useMutation({
    mutationFn: ({ username, password }: Credentials) => login(username.trim(), password),
    onSuccess: (auth) => onAuthenticated(auth),
    onError: (err: Error) => setError(err.message),
  })

  const guestMutation = useMutation({
    mutationFn: () => loginAsGuest(),
    onSuccess: (auth) => onAuthenticated(auth),
    onError: (err: Error) => setError(err.message),
  })

  const wechatQrMutation = useMutation({
    mutationFn: () => createWechatQrLogin(),
    onSuccess: (session) => {
      setWechatSession(session)
      setWechatStatus(EXTERNAL_LOGIN_STATUS.WAITING)
    },
    onError: (err: Error) => setError(err.message),
  })

  const shouldPollWechat = Boolean(
    view === 'wechat'
      && wechatSession?.loginToken
      && wechatStatus === EXTERNAL_LOGIN_STATUS.WAITING,
  )

  const pollIntervalMs = wechatSession
    ? Math.max(wechatSession.pollInterval * 1000, AUTH_CONFIG.minimumWechatPollIntervalMs)
    : AUTH_CONFIG.minimumWechatPollIntervalMs

  const wechatStatusQuery = useQuery({
    queryKey: queryKeys.auth.wechatQrStatus(wechatSession?.loginToken ?? null),
    queryFn: ({ signal }) => getWechatQrLoginStatus(wechatSession!.loginToken, { signal }),
    enabled: shouldPollWechat,
    refetchInterval: shouldPollWechat ? pollIntervalMs : false,
    retry: false,
    staleTime: 0,
  })

  useEffect(() => {
    const result = wechatStatusQuery.data
    if (!result) return
    if (result.authentication) {
      onAuthenticated(result.authentication)
      return
    }
    setWechatStatus(result.status)
  }, [onAuthenticated, wechatStatusQuery.data])

  useEffect(() => {
    if (wechatStatusQuery.error) {
      setError(wechatStatusQuery.error.message)
    }
  }, [wechatStatusQuery.error])

  const updateCredential = (event: ChangeEvent<HTMLInputElement>) => {
    const field = event.target.name as keyof Credentials
    const { value } = event.target
    setCredentials((current) => ({ ...current, [field]: value }))
    setFieldErrors((current) => {
      if (!current[field]) return current
      const next = { ...current }
      delete next[field]
      return next
    })
  }

  const submitLogin = (event: FormEvent) => {
    event.preventDefault()
    const nextFieldErrors: Partial<Record<keyof Credentials, string>> = {}
    if (!credentials.username.trim()) nextFieldErrors.username = t('common.fieldRequired')
    if (!credentials.password) nextFieldErrors.password = t('common.fieldRequired')
    if (Object.keys(nextFieldErrors).length > 0) {
      setFieldErrors(nextFieldErrors)
      return
    }
    setError('')
    accountMutation.mutate(credentials)
  }

  const startWechatLogin = () => {
    setView('wechat')
    setError('')
    setWechatSession(null)
    setWechatStatus(null)
    wechatQrMutation.mutate()
  }

  const returnToPasswordLogin = () => {
    setView('password')
    setWechatSession(null)
    setWechatStatus(null)
    setError('')
  }

  const loading = accountMutation.isPending || guestMutation.isPending || wechatQrMutation.isPending

  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open) onClose()
      }}
    >
      <DialogContent
        closeLabel={t('login.close')}
        className="max-w-[430px] border-white/[0.11] bg-[radial-gradient(circle_at_50%_0%,rgba(255,255,255,0.06),transparent_48%),linear-gradient(180deg,#151518,#0c0c0e)] p-7"
      >
        <div className="flex flex-col items-center text-center">
          <div className="mb-3.5 inline-flex h-13 w-13 items-center justify-center rounded-2xl border border-white/[0.14] bg-white/[0.06] text-white shadow-[0_8px_24px_rgba(0,0,0,0.45)]">
            <LogIn className="h-5 w-5" />
          </div>
          <p className="text-[11px] font-medium tracking-[0.2em] text-zinc-400 uppercase">
            {t('login.eyebrow')}
          </p>
          <DialogTitle className="mt-1.5 text-[22px] font-semibold tracking-tight text-foreground">
            {t(view === 'wechat' ? 'login.wechatTitle' : 'login.title')}
          </DialogTitle>
          <DialogDescription className="mt-1.5 max-w-[320px] text-[13px] text-muted-foreground">
            {t(view === 'wechat' ? 'login.wechatIntro' : 'login.intro')}
          </DialogDescription>
        </div>

        {notice && (
          <p
            role="status"
            className="rounded-lg border border-amber-500/35 bg-amber-500/10 px-3 py-2 text-center text-xs text-amber-200"
          >
            {notice}
          </p>
        )}

        {view === 'password' ? (
          <div className="mt-1 space-y-4">
            <form className="space-y-3.5" onSubmit={submitLogin} noValidate>
              <div className="space-y-1.5">
                <Label htmlFor="login-username">{t('login.username')}</Label>
                <Input
                  id="login-username"
                  name="username"
                  type="text"
                  autoComplete="username"
                  maxLength={AUTH_CONFIG.usernameMaxLength}
                  value={credentials.username}
                  onChange={updateCredential}
                  className="h-10 bg-black/35"
                />
                {fieldErrors.username && (
                  <p className="text-xs text-danger">{fieldErrors.username}</p>
                )}
              </div>

              <div className="space-y-1.5">
                <Label htmlFor="login-password">{t('login.password')}</Label>
                <Input
                  id="login-password"
                  name="password"
                  type="password"
                  autoComplete="current-password"
                  maxLength={AUTH_CONFIG.passwordMaxLength}
                  value={credentials.password}
                  onChange={updateCredential}
                  className="h-10 bg-black/35"
                />
                {fieldErrors.password && (
                  <p className="text-xs text-danger">{fieldErrors.password}</p>
                )}
              </div>

              {error && (
                <p
                  role="alert"
                  className="rounded-lg border border-danger/35 bg-danger/10 px-3 py-2 text-xs text-danger"
                >
                  {error}
                </p>
              )}

              <Button type="submit" size="lg" className="w-full" disabled={loading}>
                {accountMutation.isPending
                  ? <LoaderCircle className="h-4 w-4 animate-spin" />
                  : <ArrowRight className="h-4 w-4" />}
                <span>{t('login.submit')}</span>
              </Button>
            </form>

            <div className="relative flex items-center justify-center py-0.5">
              <span className="h-px w-full bg-white/10" />
              <span className="absolute bg-[#101013] px-3 text-xs text-zinc-500">
                {t('login.or')}
              </span>
            </div>

            <div className="space-y-2.5">
              <Button
                type="button"
                variant="outline"
                size="lg"
                disabled={loading}
                onClick={startWechatLogin}
                className="w-full border-emerald-500/30 bg-emerald-500/10 text-emerald-200 hover:border-emerald-400/50 hover:bg-emerald-500/18"
              >
                {wechatQrMutation.isPending
                  ? <LoaderCircle className="h-4 w-4 animate-spin" />
                  : <QrCode className="h-4 w-4" />}
                <span>{t('login.wechat')}</span>
              </Button>

              <Button
                type="button"
                variant="secondary"
                size="lg"
                disabled={loading}
                onClick={() => {
                  setError('')
                  guestMutation.mutate()
                }}
                className="w-full"
              >
                {guestMutation.isPending
                  ? <LoaderCircle className="h-4 w-4 animate-spin" />
                  : <UserRound className="h-4 w-4" />}
                <span>{t('login.guest')}</span>
              </Button>

              <p className="text-center text-[11px] leading-relaxed text-muted-foreground">
                {t('login.guestNote')}
              </p>
            </div>
          </div>
        ) : (
          <div className="mt-2 flex flex-col items-center gap-3.5">
            {wechatSession && wechatStatus === EXTERNAL_LOGIN_STATUS.WAITING && (
              <>
                <div className="rounded-2xl border border-white/12 bg-white p-3 shadow-lg">
                  <img
                    src={wechatSession.qrCodeUrl}
                    alt={t('login.wechatQrAlt')}
                    className="h-48 w-48 object-contain"
                  />
                </div>
                <p className="inline-flex items-center gap-2 text-xs text-muted-foreground">
                  <LoaderCircle className="h-3.5 w-3.5 animate-spin text-accent-foreground" />
                  <span>{t('login.wechatWaiting')}</span>
                </p>
              </>
            )}

            {!wechatSession && wechatQrMutation.isPending && (
              <div className="flex h-48 w-48 items-center justify-center rounded-2xl border border-border bg-muted/70">
                <LoaderCircle className="h-7 w-7 animate-spin text-accent-foreground" />
              </div>
            )}

            {wechatStatus === EXTERNAL_LOGIN_STATUS.EXPIRED && (
              <p role="alert" className="w-full rounded-lg border border-danger/35 bg-danger/10 px-3 py-2 text-center text-xs text-danger">
                {t('login.wechatExpired')}
              </p>
            )}
            {wechatStatus === EXTERNAL_LOGIN_STATUS.CONSUMED && (
              <p role="alert" className="w-full rounded-lg border border-danger/35 bg-danger/10 px-3 py-2 text-center text-xs text-danger">
                {t('login.wechatUnavailable')}
              </p>
            )}
            {error && (
              <p role="alert" className="w-full rounded-lg border border-danger/35 bg-danger/10 px-3 py-2 text-center text-xs text-danger">
                {error}
              </p>
            )}

            {(error
              || wechatStatus === EXTERNAL_LOGIN_STATUS.EXPIRED
              || wechatStatus === EXTERNAL_LOGIN_STATUS.CONSUMED) && (
              <Button
                type="button"
                variant="outline"
                disabled={loading}
                onClick={startWechatLogin}
                className="w-full border-emerald-500/30 bg-emerald-500/10 text-emerald-200 hover:bg-emerald-500/18"
              >
                <RefreshCw className="h-4 w-4" />
                <span>{t('login.wechatRetry')}</span>
              </Button>
            )}

            <Button type="button" variant="ghost" className="w-full" onClick={returnToPasswordLogin}>
              <ArrowLeft className="h-4 w-4" />
              <span>{t('login.backToPassword')}</span>
            </Button>
          </div>
        )}
      </DialogContent>
    </Dialog>
  )
}
