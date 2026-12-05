import { useEffect, useState, type FormEvent } from 'react'
import { useMutation } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  BellRing,
  Check,
  ChevronRight,
  CircleHelp,
  CreditCard,
  KeyRound,
  LoaderCircle,
  LogOut,
  Palette,
  ShieldCheck,
  SlidersHorizontal,
  UserRound,
} from 'lucide-react'
import { changeCurrentPassword, updateCurrentUser } from '@/api/authApi'
import { AUTH_CONFIG, DEFAULT_ACCOUNT_AVATAR, REGISTRATION_SOURCE } from '@/constants/auth'
import type { AuthSession, RegistrationSource, UserProfile } from '@/types/auth'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Badge } from '@/components/ui/badge'
import { Switch } from '@/components/ui/switch'
import { cn } from '@/lib/utils'

type AccountPanelId = 'profile' | 'security' | 'preferences' | 'billing' | 'help'

interface FeedbackState {
  type: 'success' | 'error'
  message: string
}

interface PreferencesState {
  emailUpdates: boolean
  creationTips: boolean
  securityAlerts: boolean
}

interface UserAccountMenuProps {
  authSession: AuthSession | null
  displayName: string
  onLogout: () => void | Promise<void>
  onUserUpdated: (user: UserProfile) => void
}

const ACCOUNT_MENU_ITEMS: Array<{
  id: AccountPanelId
  labelKey: string
  descriptionKey: string
  icon: typeof UserRound
}> = [
  { id: 'profile', labelKey: 'account.profile', descriptionKey: 'account.profileDescription', icon: UserRound },
  { id: 'security', labelKey: 'account.security', descriptionKey: 'account.securityDescription', icon: ShieldCheck },
  { id: 'preferences', labelKey: 'account.preferences', descriptionKey: 'account.preferencesDescription', icon: SlidersHorizontal },
  { id: 'billing', labelKey: 'account.billing', descriptionKey: 'account.billingDescription', icon: CreditCard },
  { id: 'help', labelKey: 'account.help', descriptionKey: 'account.helpDescription', icon: CircleHelp },
]

const PANEL_TITLES: Record<AccountPanelId, string> = {
  profile: 'account.profile',
  security: 'account.security',
  preferences: 'account.preferences',
  billing: 'account.billing',
  help: 'account.help',
}

const INITIAL_PREFERENCES: PreferencesState = {
  emailUpdates: true,
  creationTips: true,
  securityAlerts: true,
}

/** 控制台用户下拉菜单与账号设置弹窗（TS + Tailwind + shadcn/ui + TanStack Query）。 */
export default function UserAccountMenu({
  authSession,
  displayName,
  onLogout,
  onUserUpdated,
}: UserAccountMenuProps) {
  const { t, i18n } = useTranslation()
  const locale = i18n.language
  const [activePanel, setActivePanel] = useState<AccountPanelId | null>(null)
  const [displayNameInput, setDisplayNameInput] = useState(displayName)
  const [passwordForm, setPasswordForm] = useState({
    currentPassword: '',
    newPassword: '',
    confirmPassword: '',
  })
  const [preferences, setPreferences] = useState<PreferencesState>(INITIAL_PREFERENCES)
  const [feedback, setFeedback] = useState<FeedbackState | null>(null)

  const user = authSession?.user
  const canManageAccount = Boolean(authSession?.accessToken && !user?.guest)
  const isWechatAccount = user?.registrationSource === REGISTRATION_SOURCE.WECHAT_OFFICIAL_ACCOUNT

  useEffect(() => {
    setDisplayNameInput(displayName)
  }, [displayName])

  const profileMutation = useMutation({
    mutationFn: (nextName: string) => updateCurrentUser(authSession!.accessToken, nextName),
    onSuccess: (updatedUser) => {
      onUserUpdated(updatedUser)
      setFeedback({ type: 'success', message: t('account.profileSaved') })
    },
    onError: (err: Error) => {
      setFeedback({ type: 'error', message: err.message })
    },
  })

  const passwordMutation = useMutation({
    mutationFn: (payload: { currentPassword: string; newPassword: string }) =>
      changeCurrentPassword(authSession!.accessToken, payload.currentPassword, payload.newPassword),
    onSuccess: () => {
      setPasswordForm({ currentPassword: '', newPassword: '', confirmPassword: '' })
      setFeedback({ type: 'success', message: t('account.passwordSaved') })
    },
    onError: (err: Error) => {
      setFeedback({ type: 'error', message: err.message })
    },
  })

  const openPanel = (panel: AccountPanelId) => {
    setActivePanel(panel)
    setFeedback(null)
  }

  const closePanel = () => {
    setActivePanel(null)
    setFeedback(null)
    setPasswordForm({ currentPassword: '', newPassword: '', confirmPassword: '' })
  }

  const submitProfile = (event: FormEvent) => {
    event.preventDefault()
    const nextDisplayName = displayNameInput.trim()
    if (!canManageAccount) {
      setFeedback({ type: 'error', message: t('account.guestProfileDenied') })
      return
    }
    if (
      nextDisplayName.length < AUTH_CONFIG.displayNameMinLength
      || nextDisplayName.length > AUTH_CONFIG.displayNameMaxLength
    ) {
      setFeedback({ type: 'error', message: t('account.displayNameInvalid') })
      return
    }
    setFeedback(null)
    profileMutation.mutate(nextDisplayName)
  }

  const submitPassword = (event: FormEvent) => {
    event.preventDefault()
    if (!canManageAccount) {
      setFeedback({ type: 'error', message: t('account.guestPasswordDenied') })
      return
    }
    if (passwordForm.newPassword.length < AUTH_CONFIG.passwordMinLength) {
      setFeedback({ type: 'error', message: t('account.newPasswordTooShort') })
      return
    }
    if (passwordForm.newPassword !== passwordForm.confirmPassword) {
      setFeedback({ type: 'error', message: t('account.passwordMismatch') })
      return
    }
    setFeedback(null)
    passwordMutation.mutate({
      currentPassword: passwordForm.currentPassword,
      newPassword: passwordForm.newPassword,
    })
  }

  const togglePreference = (key: keyof PreferencesState) => {
    setPreferences((current) => ({ ...current, [key]: !current[key] }))
  }

  const loading = profileMutation.isPending || passwordMutation.isPending

  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <button
            type="button"
            className="inline-flex h-9 cursor-pointer items-center gap-2 rounded-full border border-white/12 bg-white/[0.04] pl-1.5 pr-3 text-[13px] font-medium text-foreground transition-colors hover:border-accent-foreground/45 hover:bg-white/[0.08] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:border-primary/55"
          >
            <img
              src={DEFAULT_ACCOUNT_AVATAR}
              alt=""
              className="h-6 w-6 rounded-full object-cover ring-1 ring-white/15"
            />
            <span className="max-w-[120px] truncate">{displayName}</span>
            <ChevronRight className="h-3.5 w-3.5 text-muted-foreground transition-transform duration-150 [[data-state=open]>&]:rotate-90" />
          </button>
        </DropdownMenuTrigger>

        <DropdownMenuContent align="end" className="w-[290px] p-2">
          <div className="flex items-center gap-3 rounded-lg border border-white/[0.06] bg-white/[0.03] px-3 py-2.5">
            <img
              src={DEFAULT_ACCOUNT_AVATAR}
              alt=""
              className="h-9 w-9 shrink-0 rounded-full object-cover ring-1 ring-primary/40"
            />
            <div className="min-w-0 flex-1">
              <div className="truncate text-[13px] font-semibold text-foreground">{displayName}</div>
              {user?.username && (
                <div className="truncate text-xs text-muted-foreground">@{user.username}</div>
              )}
            </div>
            {user?.roles?.[0] && (
              <Badge variant="default" className="shrink-0 text-[10px]">
                {user.roles[0]}
              </Badge>
            )}
          </div>

          <div className="mt-1.5 space-y-0.5">
            {ACCOUNT_MENU_ITEMS.map(({ id, labelKey, descriptionKey, icon: Icon }) => (
              <DropdownMenuItem
                key={id}
                onSelect={() => openPanel(id)}
                className="flex items-center gap-3 px-2.5 py-2"
              >
                <span className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-border/80 bg-white/[0.03] text-accent-foreground">
                  <Icon className="h-4 w-4" />
                </span>
                <span className="min-w-0 flex-1">
                  <strong className="block truncate text-[13px] font-medium text-foreground">
                    {t(labelKey)}
                  </strong>
                  <small className="block truncate text-[11px] text-muted-foreground">
                    {t(descriptionKey)}
                  </small>
                </span>
                <ChevronRight className="h-3.5 w-3.5 shrink-0 text-muted-foreground" />
              </DropdownMenuItem>
            ))}
          </div>

          <DropdownMenuSeparator />

          <DropdownMenuItem
            onSelect={() => { void onLogout() }}
            className="text-danger focus:bg-danger/12 focus:text-danger"
          >
            <LogOut className="h-4 w-4" />
            <span>{t('account.signOut')}</span>
          </DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>

      <Dialog
        open={activePanel !== null}
        onOpenChange={(open) => {
          if (!open) closePanel()
        }}
      >
        <DialogContent closeLabel={t('account.closeSettings')} className="max-w-[520px] p-6">
          {activePanel && (
            <>
              <DialogHeader className="border-b border-border/70 pb-3.5">
                <span className="text-[11px] font-semibold tracking-[0.16em] text-accent-foreground uppercase">
                  {t('account.section')}
                </span>
                <DialogTitle className="text-lg">{t(PANEL_TITLES[activePanel])}</DialogTitle>
              </DialogHeader>

              {activePanel === 'profile' && (
                <form className="space-y-4" onSubmit={submitProfile}>
                  <div className="flex items-center gap-3.5 rounded-xl border border-border/80 bg-muted/70 p-3.5">
                    <img
                      src={DEFAULT_ACCOUNT_AVATAR}
                      alt=""
                      className="h-11 w-11 rounded-full object-cover ring-1 ring-primary/40"
                    />
                    <div className="min-w-0 flex-1">
                      <strong className="block truncate text-sm font-semibold text-foreground">{displayName}</strong>
                      {user?.username && (
                        <span className="block truncate text-xs text-muted-foreground">@{user.username}</span>
                      )}
                    </div>
                    <Badge variant="default">{user?.status ?? (user?.guest ? 'GUEST' : '—')}</Badge>
                  </div>

                  <div className="space-y-1.5">
                    <Label htmlFor="profile-display-name">{t('account.displayName')}</Label>
                    <Input
                      id="profile-display-name"
                      value={displayNameInput}
                      maxLength={AUTH_CONFIG.displayNameMaxLength}
                      onChange={(event) => setDisplayNameInput(event.target.value)}
                    />
                  </div>

                  <div className="space-y-1.5">
                    <Label htmlFor="profile-username">{t('account.username')}</Label>
                    <Input id="profile-username" value={user?.username ?? ''} disabled />
                  </div>

                  <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-3">
                    <DetailTile label={t('account.userId')} value={String(user?.id ?? '—')} />
                    <DetailTile label={t('account.roles')} value={user?.roles?.join(', ') || '—'} />
                    <DetailTile label={t('account.loginMethod')} value={registrationSourceLabel(user?.registrationSource, t)} />
                    <DetailTile label={t('account.created')} value={formatAccountDate(user?.createdAt, locale)} />
                    <DetailTile label={t('account.updated')} value={formatAccountDate(user?.updatedAt, locale)} />
                  </div>

                  <FeedbackBanner feedback={feedback} />

                  <DialogFooter>
                    <Button variant="secondary" onClick={closePanel}>{t('common.cancel')}</Button>
                    <Button type="submit" disabled={loading}>
                      {loading ? <LoaderCircle className="h-4 w-4 animate-spin" /> : <Check className="h-4 w-4" />}
                      <span>{t('account.save')}</span>
                    </Button>
                  </DialogFooter>
                </form>
              )}

              {activePanel === 'security' && isWechatAccount && (
                <div className="flex items-start gap-3 rounded-xl border border-primary/25 bg-primary/10 p-4 text-accent-foreground">
                  <KeyRound className="mt-0.5 h-5 w-5 shrink-0" />
                  <div className="space-y-1">
                    <strong className="block text-[13px] text-foreground">{t('account.wechatSecurityTitle')}</strong>
                    <p className="text-xs leading-relaxed text-muted-foreground">{t('account.wechatSecurityHint')}</p>
                  </div>
                </div>
              )}

              {activePanel === 'security' && !isWechatAccount && (
                <form className="space-y-3.5" onSubmit={submitPassword}>
                  <div className="flex items-start gap-3 rounded-xl border border-primary/25 bg-primary/10 p-3.5 text-accent-foreground">
                    <KeyRound className="mt-0.5 h-5 w-5 shrink-0" />
                    <div className="space-y-1">
                      <strong className="block text-[13px] text-foreground">{t('account.securityNotice')}</strong>
                      <p className="text-xs leading-relaxed text-muted-foreground">{t('account.securityHint')}</p>
                    </div>
                  </div>

                  <div className="space-y-1.5">
                    <Label htmlFor="current-password">{t('account.currentPassword')}</Label>
                    <Input
                      id="current-password"
                      type="password"
                      autoComplete="current-password"
                      value={passwordForm.currentPassword}
                      onChange={(event) => setPasswordForm((current) => ({ ...current, currentPassword: event.target.value }))}
                    />
                  </div>
                  <div className="space-y-1.5">
                    <Label htmlFor="new-password">{t('account.newPassword')}</Label>
                    <Input
                      id="new-password"
                      type="password"
                      autoComplete="new-password"
                      value={passwordForm.newPassword}
                      onChange={(event) => setPasswordForm((current) => ({ ...current, newPassword: event.target.value }))}
                    />
                  </div>
                  <div className="space-y-1.5">
                    <Label htmlFor="confirm-password">{t('account.confirmPassword')}</Label>
                    <Input
                      id="confirm-password"
                      type="password"
                      autoComplete="new-password"
                      value={passwordForm.confirmPassword}
                      onChange={(event) => setPasswordForm((current) => ({ ...current, confirmPassword: event.target.value }))}
                    />
                  </div>

                  <FeedbackBanner feedback={feedback} />

                  <DialogFooter>
                    <Button variant="secondary" onClick={closePanel}>{t('common.cancel')}</Button>
                    <Button type="submit" disabled={loading}>
                      {loading ? <LoaderCircle className="h-4 w-4 animate-spin" /> : <ShieldCheck className="h-4 w-4" />}
                      <span>{t('account.changePassword')}</span>
                    </Button>
                  </DialogFooter>
                </form>
              )}

              {activePanel === 'preferences' && (
                <div className="space-y-2.5">
                  <div className="flex items-center gap-3.5 rounded-xl border border-border/80 bg-muted/60 p-3.5">
                    <Palette className="h-[18px] w-[18px] shrink-0 text-accent-foreground" />
                    <div className="min-w-0 flex-1">
                      <strong className="block text-[13px] font-medium text-foreground">{t('account.appearance')}</strong>
                      <p className="text-xs text-muted-foreground">{t('account.appearanceHint')}</p>
                    </div>
                    <Badge variant="default">{t('account.dark')}</Badge>
                  </div>

                  <PreferenceRow
                    icon={BellRing}
                    title={t('account.emailUpdates')}
                    description={t('account.emailUpdatesHint')}
                    checked={preferences.emailUpdates}
                    onCheckedChange={() => togglePreference('emailUpdates')}
                  />
                  <PreferenceRow
                    icon={SlidersHorizontal}
                    title={t('account.creationTips')}
                    description={t('account.creationTipsHint')}
                    checked={preferences.creationTips}
                    onCheckedChange={() => togglePreference('creationTips')}
                  />
                  <PreferenceRow
                    icon={ShieldCheck}
                    title={t('account.securityAlerts')}
                    description={t('account.securityAlertsHint')}
                    checked={preferences.securityAlerts}
                    onCheckedChange={() => togglePreference('securityAlerts')}
                  />
                </div>
              )}

              {activePanel === 'billing' && (
                <div className="flex flex-col items-center gap-3 rounded-xl border border-border/80 bg-muted/60 p-6 text-center">
                  <span className="inline-flex h-12 w-12 items-center justify-center rounded-2xl border border-primary/35 bg-primary/15 text-accent-foreground">
                    <CreditCard className="h-6 w-6" />
                  </span>
                  <p className="text-xs text-muted-foreground">{t('account.currentPlan')}</p>
                  <h3 className="text-lg font-semibold text-foreground">{t('account.planName')}</h3>
                  <span className="text-xs text-accent-foreground">{t('account.creditsRemaining')}</span>
                  <div className="h-2 w-full overflow-hidden rounded-full bg-white/10">
                    <span className="block h-full w-3/4 rounded-full bg-gradient-to-r from-primary to-primary-bright" />
                  </div>
                  <Button variant="secondary" className="mt-2">{t('account.manageSubscription')}</Button>
                </div>
              )}

              {activePanel === 'help' && (
                <div className="flex flex-col items-center gap-3 rounded-xl border border-border/80 bg-muted/60 p-6 text-center">
                  <CircleHelp className="h-9 w-9 text-accent-foreground" />
                  <h3 className="text-base font-semibold text-foreground">{t('account.helpTitle')}</h3>
                  <p className="max-w-sm text-xs leading-relaxed text-muted-foreground">{t('account.helpText')}</p>
                  <div className="mt-1 flex flex-wrap justify-center gap-2.5">
                    <Button variant="secondary">{t('account.documentation')}</Button>
                    <Button variant="subtle">{t('account.contactSupport')}</Button>
                  </div>
                </div>
              )}
            </>
          )}
        </DialogContent>
      </Dialog>
    </>
  )
}

function DetailTile({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-lg border border-border/70 bg-muted/60 px-3 py-2">
      <span className="block text-[11px] text-muted-foreground">{label}</span>
      <strong className="mt-0.5 block truncate text-xs font-medium text-foreground">{value}</strong>
    </div>
  )
}

function PreferenceRow({
  icon: Icon,
  title,
  description,
  checked,
  onCheckedChange,
}: {
  icon: typeof BellRing
  title: string
  description: string
  checked: boolean
  onCheckedChange: () => void
}) {
  return (
    <div className="flex items-center gap-3.5 rounded-xl border border-border/80 bg-muted/60 p-3.5">
      <Icon className="h-[18px] w-[18px] shrink-0 text-accent-foreground" />
      <div className="min-w-0 flex-1">
        <strong className="block text-[13px] font-medium text-foreground">{title}</strong>
        <p className="text-xs text-muted-foreground">{description}</p>
      </div>
      <Switch checked={checked} onCheckedChange={onCheckedChange} aria-label={title} />
    </div>
  )
}

function FeedbackBanner({ feedback }: { feedback: FeedbackState | null }) {
  if (!feedback) return null
  return (
    <p
      role={feedback.type === 'error' ? 'alert' : 'status'}
      className={cn(
        'rounded-lg border px-3 py-2 text-xs',
        feedback.type === 'success'
          ? 'border-success/35 bg-success/10 text-success'
          : 'border-danger/35 bg-danger/10 text-danger',
      )}
    >
      {feedback.message}
    </p>
  )
}

function formatAccountDate(value: string | undefined, locale: string): string {
  if (!value) return '—'
  return new Intl.DateTimeFormat(locale, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
  }).format(new Date(value))
}

function registrationSourceLabel(
  source: RegistrationSource | undefined,
  t: (key: string) => string,
): string {
  return source === REGISTRATION_SOURCE.WECHAT_OFFICIAL_ACCOUNT
    ? t('account.loginMethod.wechat')
    : t('account.loginMethod.password')
}
