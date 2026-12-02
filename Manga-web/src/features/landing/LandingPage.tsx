import { useState } from 'react'
import { useNavigate } from 'react-router'
import { useTranslation } from 'react-i18next'
import {
  ArrowRight,
  Clapperboard,
  Heart,
  LayoutDashboard,
  LogOut,
  Menu,
  Play,
  Sparkles,
  Users,
  WandSparkles,
  X,
  Zap,
} from 'lucide-react'
import LanguageSelector from '@/components/LanguageSelector'
import LoginModal from '@/features/auth/LoginModal'
import { APP_ROUTE } from '@/constants/routes'
import { useAuthStore } from '@/stores/authStore'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { cn } from '@/lib/utils'
import type { AuthResponse } from '@/types/auth'

const WORKS = [
  { title: "Shadow's Awakening", creator: 'Akira', likes: '1.2K', image: '/assets/shadow-awakening.png' },
  { title: 'Winds of the Realm', creator: 'Yunshen', likes: '5.4K', image: '/assets/winds-realm.png' },
  { title: 'Lost in the Rain', creator: 'MangaLover', likes: '967', image: '/assets/lost-rain.png' },
  { title: 'Neon Genesis', creator: 'CyberFan', likes: '4.1K', image: '/assets/neon-genesis.png' },
  { title: 'Sakura Dream', creator: 'Hikari', likes: '1.5K', image: '/assets/sakura-dream.png' },
  { title: "Demon's Blade", creator: 'NightOwl', likes: '2.8K', image: '/assets/demon-blade.png' },
]

const FEATURES = [
  { titleKey: 'home.feature.ai.title', descriptionKey: 'home.feature.ai.description', icon: WandSparkles },
  { titleKey: 'home.feature.easy.title', descriptionKey: 'home.feature.easy.description', icon: Zap },
  { titleKey: 'home.feature.quality.title', descriptionKey: 'home.feature.quality.description', icon: Clapperboard },
  { titleKey: 'home.feature.community.title', descriptionKey: 'home.feature.community.description', icon: Users },
]

const NAV_ITEMS = [
  { id: 'home', labelKey: 'home.nav.home' },
  { id: 'explore', labelKey: 'home.nav.explore' },
  { id: 'create', labelKey: 'home.nav.create' },
  { id: 'resources', labelKey: 'home.nav.resources' },
  { id: 'pricing', labelKey: 'home.nav.pricing' },
] as const

/** 漫剧平台落地页（Obsidian 影院级极简纯黑视觉）。 */
export default function LandingPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const authSession = useAuthStore((state) => state.session)
  const setSession = useAuthStore((state) => state.setSession)
  const clearSession = useAuthStore((state) => state.clearSession)

  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)
  const [modalOpen, setModalOpen] = useState(false)
  const [loginOpen, setLoginOpen] = useState(false)
  const [savedWorks, setSavedWorks] = useState<string[]>([])

  const handleAuthenticated = (authResponse: AuthResponse) => {
    setSession(authResponse)
    setLoginOpen(false)
  }

  const navigateToPath = (path: string) => {
    navigate(path)
    window.scrollTo({ top: 0 })
  }

  const navigateToSection = (itemId: string) => {
    setMobileMenuOpen(false)
    if (itemId === 'home') {
      window.scrollTo({ top: 0, behavior: 'smooth' })
      return
    }
    if (itemId === 'explore') {
      document.getElementById('featured')?.scrollIntoView({ behavior: 'smooth' })
      return
    }
    if (itemId === 'create') {
      if (authSession) navigateToPath(APP_ROUTE.CONSOLE)
      else setModalOpen(true)
      return
    }
    document.getElementById('features')?.scrollIntoView({ behavior: 'smooth' })
  }

  const toggleSaved = (title: string) => {
    setSavedWorks((current) =>
      current.includes(title) ? current.filter((item) => item !== title) : [...current, title],
    )
  }

  return (
    <div className="min-h-screen bg-[#09090b] text-zinc-100">
      <header className="fixed inset-x-0 top-0 z-50 h-16 border-b border-white/[0.07] bg-[#09090b]/85 backdrop-blur-xl">
        <div className="mx-auto flex h-full max-w-[1380px] items-center justify-between px-6">
          <button
            type="button"
            onClick={() => navigateToSection('home')}
            className="inline-flex cursor-pointer items-center gap-1.5 font-serif text-[30px] font-semibold leading-none text-white"
          >
            <span>Manga</span>
            <Sparkles size={13} strokeWidth={2} className="text-zinc-400" />
          </button>

          <nav aria-label={t('home.nav.primary')} className="hidden items-center gap-1 md:flex">
            {NAV_ITEMS.map(({ id, labelKey }) => (
              <button
                key={id}
                type="button"
                onClick={() => navigateToSection(id)}
                className={cn(
                  'h-8 cursor-pointer rounded-full px-3.5 text-[13px] font-medium transition-colors',
                  id === 'home'
                    ? 'bg-white/[0.09] text-white'
                    : 'text-zinc-400 hover:bg-white/[0.05] hover:text-zinc-100',
                )}
              >
                {t(labelKey)}
              </button>
            ))}
          </nav>

          <div className="flex items-center gap-2.5">
            <LanguageSelector />
            {authSession ? (
              <>
                <Button size="sm" onClick={() => navigateToPath(APP_ROUTE.CONSOLE)} className="hidden sm:inline-flex">
                  <LayoutDashboard size={14} />
                  <span>{t('home.console')}</span>
                </Button>
                <div className="hidden items-center gap-2 rounded-full border border-white/[0.1] bg-white/[0.04] py-1 pl-3 pr-1.5 sm:flex">
                  <span className="max-w-[110px] truncate text-xs font-medium text-zinc-200" title={authSession.user.username}>
                    {authSession.user.displayName}
                  </span>
                  <button
                    type="button"
                    aria-label={t('home.signOut')}
                    onClick={() => clearSession()}
                    className="inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-full text-zinc-400 transition-colors hover:bg-white/[0.08] hover:text-white"
                  >
                    <LogOut size={13} />
                  </button>
                </div>
              </>
            ) : (
              <Button size="sm" onClick={() => setLoginOpen(true)} className="hidden sm:inline-flex">
                {t('home.signIn')}
              </Button>
            )}

            <button
              type="button"
              aria-label={t(mobileMenuOpen ? 'home.closeNavigation' : 'home.openNavigation')}
              aria-expanded={mobileMenuOpen}
              onClick={() => setMobileMenuOpen((open) => !open)}
              className="inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-lg border border-white/[0.1] text-zinc-300 md:hidden"
            >
              {mobileMenuOpen ? <X size={19} /> : <Menu size={19} />}
            </button>
          </div>
        </div>

        {mobileMenuOpen && (
          <nav
            aria-label={t('home.nav.mobile')}
            className="flex flex-col gap-1 border-b border-white/[0.08] bg-[#111113] p-4 shadow-2xl md:hidden animate-studio-popover"
          >
            {NAV_ITEMS.map(({ id, labelKey }) => (
              <button
                key={id}
                type="button"
                onClick={() => navigateToSection(id)}
                className="rounded-lg px-3 py-2 text-left text-sm text-zinc-200 hover:bg-white/[0.06]"
              >
                {t(labelKey)}
              </button>
            ))}
            <div className="mt-2 flex gap-2 border-t border-white/[0.07] pt-3">
              {authSession ? (
                <>
                  <Button className="flex-1" onClick={() => navigateToPath(APP_ROUTE.CONSOLE)}>
                    {t('home.console')}
                  </Button>
                  <Button variant="secondary" onClick={() => clearSession()}>
                    {t('home.signOut')}
                  </Button>
                </>
              ) : (
                <Button className="w-full" onClick={() => { setMobileMenuOpen(false); setLoginOpen(true) }}>
                  {t('home.signIn')}
                </Button>
              )}
            </div>
          </nav>
        )}
      </header>

      <main className="pt-16">
        {/* Hero */}
        <section aria-labelledby="hero-title" className="relative flex min-h-[78vh] items-center overflow-hidden border-b border-white/[0.06]">
          <img
            src="/assets/manga-duel-hero.png"
            alt={t('home.hero.imageAlt')}
            className="absolute inset-0 h-full w-full object-cover opacity-45"
          />
          <div className="absolute inset-0 bg-gradient-to-t from-[#09090b] via-[#09090b]/55 to-[#09090b]/35" />
          <div className="relative mx-auto flex w-full max-w-[1380px] flex-col items-start gap-6 px-6 py-24 animate-studio-fade">
            <span className="inline-flex items-center gap-2 rounded-full border border-white/[0.12] bg-black/50 px-3.5 py-1 text-xs font-medium text-zinc-300 backdrop-blur-md">
              <Sparkles size={12} />
              AI MANGA HARNESS STUDIO
            </span>
            <h1 id="hero-title" className="max-w-3xl font-serif text-5xl font-semibold leading-[1.08] tracking-tight text-white sm:text-6xl">
              {t('home.hero.title')}
            </h1>
            <p className="max-w-xl text-base leading-relaxed text-zinc-300">
              {t('home.hero.description')}
            </p>
            <div className="flex flex-wrap items-center gap-3 pt-2">
              <Button
                size="lg"
                onClick={() => (authSession ? navigateToPath(APP_ROUTE.CONSOLE) : setLoginOpen(true))}
                className="h-11 rounded-full px-6"
              >
                <span>{t('home.hero.action')}</span>
                <ArrowRight size={17} />
              </Button>
              <Button
                variant="outline"
                size="lg"
                onClick={() => navigateToSection('explore')}
                className="h-11 rounded-full px-6"
              >
                {t('home.nav.explore')}
              </Button>
            </div>
          </div>
        </section>

        {/* Featured Works */}
        <section id="featured" aria-labelledby="featured-title" className="mx-auto max-w-[1380px] space-y-6 px-6 py-20">
          <div className="flex items-end justify-between">
            <h2 id="featured-title" className="text-2xl font-semibold tracking-tight text-zinc-50">
              {t('home.featured.title')}
            </h2>
          </div>

          <div className="grid grid-cols-1 gap-5 sm:grid-cols-2 lg:grid-cols-3">
            {WORKS.map((work) => {
              const saved = savedWorks.includes(work.title)
              return (
                <article
                  key={work.title}
                  className="group overflow-hidden rounded-2xl border border-white/[0.08] bg-[#111113] transition-all duration-200 hover:border-white/[0.18]"
                >
                  <div className="relative aspect-[16/10] overflow-hidden bg-[#18181c]">
                    <img
                      src={work.image}
                      alt={work.title}
                      className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.04]"
                    />
                    <button
                      type="button"
                      aria-label={t('home.work.play', { title: work.title })}
                      onClick={() => setModalOpen(true)}
                      className="absolute inset-0 flex cursor-pointer items-center justify-center bg-black/25 opacity-0 transition-opacity duration-200 group-hover:opacity-100"
                    >
                      <span className="inline-flex h-12 w-12 items-center justify-center rounded-full bg-white text-zinc-950 shadow-lg">
                        <Play size={18} fill="currentColor" className="ml-0.5" />
                      </span>
                    </button>
                  </div>
                  <div className="flex items-center justify-between gap-3 p-4">
                    <div className="min-w-0">
                      <h3 className="truncate text-sm font-semibold text-zinc-100">{work.title}</h3>
                      <p className="mt-0.5 text-xs text-zinc-500">
                        {t('home.work.by', { creator: work.creator })}
                      </p>
                    </div>
                    <button
                      type="button"
                      aria-label={t(saved ? 'home.work.remove' : 'home.work.save', { title: work.title })}
                      aria-pressed={saved}
                      onClick={() => toggleSaved(work.title)}
                      className={cn(
                        'inline-flex cursor-pointer items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs transition-colors',
                        saved
                          ? 'border-white/30 bg-white text-zinc-950'
                          : 'border-white/[0.1] bg-white/[0.03] text-zinc-300 hover:border-white/[0.2]',
                      )}
                    >
                      <Heart size={12} fill={saved ? 'currentColor' : 'none'} />
                      <span>{work.likes}</span>
                    </button>
                  </div>
                </article>
              )
            })}
          </div>
        </section>

        {/* Features */}
        <section id="features" aria-label={t('home.features.label')} className="border-t border-white/[0.06] bg-[#0c0c0e]/70 py-20">
          <div className="mx-auto grid max-w-[1380px] grid-cols-1 gap-4 px-6 sm:grid-cols-2 lg:grid-cols-4">
            {FEATURES.map(({ titleKey, descriptionKey, icon: Icon }) => (
              <div
                key={titleKey}
                className="rounded-2xl border border-white/[0.08] bg-[#111113] p-5 transition-colors hover:border-white/[0.16]"
              >
                <span className="mb-4 inline-flex h-10 w-10 items-center justify-center rounded-xl border border-white/[0.1] bg-[#1a1a1f] text-zinc-100">
                  <Icon size={18} />
                </span>
                <h3 className="text-sm font-semibold text-zinc-100">{t(titleKey)}</h3>
                <p className="mt-1.5 text-xs leading-relaxed text-zinc-400">{t(descriptionKey)}</p>
              </div>
            ))}
          </div>
        </section>
      </main>

      <footer className="border-t border-white/[0.07] py-10 text-center text-xs text-zinc-500">
        <p className="font-serif text-xl text-zinc-200">Manga</p>
        <p className="mt-1">{t('home.footer.tagline')}</p>
      </footer>

      <Dialog open={modalOpen} onOpenChange={setModalOpen}>
        <DialogContent className="max-w-[420px]">
          <DialogHeader>
            <DialogTitle>{t('home.modal.title')}</DialogTitle>
            <DialogDescription>{t('home.modal.description')}</DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button onClick={() => setModalOpen(false)}>{t('home.modal.action')}</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {loginOpen && (
        <LoginModal
          onClose={() => setLoginOpen(false)}
          onAuthenticated={handleAuthenticated}
        />
      )}
    </div>
  )
}
