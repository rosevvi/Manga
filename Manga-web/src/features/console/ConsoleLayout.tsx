import { useCallback, useEffect, useState, type CSSProperties } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  ArrowRight,
  Bell,
  ChevronDown,
  CirclePlay,
  Clapperboard,
  FolderOpen,
  Grid2X2,
  HelpCircle,
  Home,
  Image as ImageIcon,
  LayoutPanelTop,
  Menu,
  MoreVertical,
  PanelLeftClose,
  PanelLeftOpen,
  Play,
  Plus,
  Search,
  Settings2,
  Sparkles,
  UserRoundCheck,
  Video,
  WandSparkles,
  X,
} from 'lucide-react'
import LanguageSelector from '@/components/LanguageSelector'
import UserAccountMenu from '@/features/auth/UserAccountMenu'
import ProjectModule from '@/features/console/ProjectModule'
import AiProviderSettings from '@/features/settings/AiProviderSettings'
import AdminAgentProfiles from '@/features/admin/AdminAgentProfiles'
import RuntimeOperations from '@/features/admin/RuntimeOperations'
import MediaImage from '@/components/MediaImage'
import StoryboardModule from '@/components/StoryboardModule'
import ProjectWorkspace from '@/components/ProjectWorkspace'
import MangaAssistant from '@/components/MangaAssistant'
import { useConfirmCreativeNavigation } from '@/components/useUnsavedChanges'
import { CREATIVE_PROJECT_CHANGED } from '@/components/creativeProjectEvents'
import { OPERATIONS_NAV } from '@/api/runtimeOperationsApi'
import { getActiveTasks, getProjects } from '@/api/projectApi'
import { AGENT_ADMIN_ROLE, AGENT_PROFILE_NAV } from '@/constants/agentProfile'
import { consoleChapterPath, consoleNavPath, consoleProjectPath } from '@/constants/routes'
import { queryKeys } from '@/lib/queryClient'
import { useWorkbenchStore } from '@/stores/workbenchStore'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'
import type { AuthSession, UserProfile } from '@/types/auth'

const SIDEBAR_NAV_ITEMS = [
  { id: 'home', labelKey: 'dashboard.nav.home', icon: Home, adminOnly: false },
  { id: 'projects', labelKey: 'dashboard.nav.projects', icon: FolderOpen, adminOnly: false },
  { id: 'assets', labelKey: 'dashboard.nav.assets', icon: ImageIcon, adminOnly: false },
  { id: 'ai-tools', labelKey: 'dashboard.nav.aiTools', icon: WandSparkles, adminOnly: false },
  { id: 'ai-settings', labelKey: 'dashboard.nav.aiSettings', icon: Settings2, adminOnly: false },
  { id: AGENT_PROFILE_NAV, labelKey: 'dashboard.nav.agentProfiles', icon: Sparkles, adminOnly: true },
  { id: OPERATIONS_NAV, labelKey: 'dashboard.nav.runtimeOperations', icon: Grid2X2, adminOnly: true },
] as const

const AI_TOOL_ITEMS = [
  { titleKey: 'dashboard.tool.video.title', descriptionKey: 'dashboard.tool.video.description', icon: Clapperboard },
  { titleKey: 'dashboard.tool.storyboard.title', descriptionKey: 'dashboard.tool.storyboard.description', icon: LayoutPanelTop },
  { titleKey: 'dashboard.tool.character.title', descriptionKey: 'dashboard.tool.character.description', icon: UserRoundCheck },
  { titleKey: 'dashboard.tool.extend.title', descriptionKey: 'dashboard.tool.extend.description', icon: CirclePlay },
] as const

const CREATIONS = [
  { title: "Demon's Blade EP.3", views: '3.2K', days: 2, duration: '01:24', image: '/assets/manga-duel-hero.png' },
  { title: 'Lost in the Rain', views: '1.1K', days: 3, duration: '01:36', image: '/assets/lost-rain.png' },
  { title: 'Awakening', views: '2.7K', days: 4, duration: '01:36', image: '/assets/shadow-awakening.png' },
  { title: 'Moonlit Promise', views: '1.9K', days: 5, duration: '01:12', image: '/assets/sakura-dream.png' },
]

const CREATION_FILTERS = [
  { id: 'all', labelKey: 'dashboard.filter.all' },
  { id: 'videos', labelKey: 'dashboard.filter.videos' },
  { id: 'storyboards', labelKey: 'dashboard.filter.storyboards' },
  { id: 'drafts', labelKey: 'dashboard.filter.drafts' },
] as const

const ACTIVE_TASK_POLL_MS = 5000
const IDLE_TASK_POLL_MS = 30000

const PROJECT_ROUTE_STAGES: Record<string, string> = {
  script: 'SCRIPT',
  storyboards: 'STORYBOARD',
  generation: 'GENERATION',
}

const VALID_CONSOLE_SECTIONS = new Set([
  'home', 'projects', 'assets', 'ai-tools', 'ai-settings', AGENT_PROFILE_NAV, OPERATIONS_NAV,
])

function parseConsoleRoute(pathname: string) {
  const projectMatch = pathname.match(
    /^\/console\/projects\/(\d+)(?:\/(script\/chapters\/(\d+)|storyboards|script|assets|generation|export))?$/,
  )
  if (projectMatch) {
    return {
      nav: 'project',
      projectId: Number(projectMatch[1]),
      stage: projectMatch[3] ? 'SCRIPT_CHAPTER' : PROJECT_ROUTE_STAGES[projectMatch[2]] ?? 'OVERVIEW',
      chapterId: projectMatch[3] ? Number(projectMatch[3]) : null,
    }
  }
  const sectionMatch = pathname.match(/^\/console\/([^/]+)\/?$/)
  const section = sectionMatch && VALID_CONSOLE_SECTIONS.has(sectionMatch[1]) ? sectionMatch[1] : 'home'
  return { nav: section, projectId: null, stage: 'OVERVIEW', chapterId: null }
}

interface ConsoleLayoutProps {
  authSession: AuthSession | null
  /** 同次登录内保持稳定的令牌句柄，供子组件依赖数组使用；底层 httpClient/sseClient 会自动注入最新轮换令牌。 */
  stableAccessToken?: string
  onExit: () => void
  onLogout: () => void
  onUserUpdated: (user: UserProfile) => void
}

/** 漫剧系统主控制台壳层（Obsidian 纯黑 Pro Studio 风格 + TanStack Query + Zustand + React Router）。 */
export default function ConsoleLayout({
  authSession,
  stableAccessToken,
  onExit,
  onLogout,
  onUserUpdated,
}: ConsoleLayoutProps) {
  const { t } = useTranslation()
  const location = useLocation()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const confirmCreativeNavigation = useConfirmCreativeNavigation()

  const parsedRoute = parseConsoleRoute(location.pathname)
  const activeNav = parsedRoute.nav
  const selectedProjectId = parsedRoute.projectId
  const selectedChapterId = parsedRoute.chapterId
  const projectStage = parsedRoute.stage

  const [activeFilter, setActiveFilter] = useState<string>(CREATION_FILTERS[0].id)
  const sidebarOpen = useWorkbenchStore((state) => state.sidebarMobileOpen)
  const setSidebarOpen = useWorkbenchStore((state) => state.setSidebarMobileOpen)
  const sidebarCollapsed = useWorkbenchStore((state) => state.sidebarCollapsed)
  const toggleSidebarCollapsed = useWorkbenchStore((state) => state.toggleSidebarCollapsed)
  const taskPanelOpen = useWorkbenchStore((state) => state.taskPanelOpen)
  const setTaskPanelOpen = useWorkbenchStore((state) => state.setTaskPanelOpen)

  const displayName = authSession?.user?.displayName || authSession?.user?.username || ''
  const accessToken = stableAccessToken ?? authSession?.accessToken ?? ''
  const isGuest = Boolean(authSession?.user?.guest)
  const isAdmin = Boolean(authSession?.user?.roles?.includes(AGENT_ADMIN_ROLE))
  const [assistantProjectsEnabled, setAssistantProjectsEnabled] = useState(false)
  const needsProjectList = activeNav !== 'project' && activeNav !== 'ai-settings' && activeNav !== OPERATIONS_NAV
  const loadProjectList = needsProjectList || assistantProjectsEnabled
  const storyboardOpen = activeNav === 'project' && ['STORYBOARD', 'GENERATION'].includes(projectStage)
  const highlightedNav = activeNav === 'project' ? 'projects' : activeNav

  const projectsQuery = useQuery<any[]>({
    queryKey: queryKeys.projects.list(accessToken),
    queryFn: () => getProjects(accessToken),
    enabled: Boolean(accessToken && !isGuest && loadProjectList),
  })

  const tasksQuery = useQuery<any[]>({
    queryKey: queryKeys.tasks.active(accessToken),
    queryFn: () => getActiveTasks(accessToken),
    enabled: Boolean(accessToken && !isGuest),
    refetchInterval: (query) => {
      if (typeof document !== 'undefined' && document.hidden) return false
      const hasTasks = (query.state.data?.length ?? 0) > 0
      return hasTasks || taskPanelOpen ? ACTIVE_TASK_POLL_MS : IDLE_TASK_POLL_MS
    },
  })

  const projects = isGuest ? [] : (projectsQuery.data ?? [])
  const projectsError = isGuest ? t('projects.guestDenied') : (projectsQuery.error?.message ?? '')
  const activeTasks = tasksQuery.data ?? []

  const reloadProjects = useCallback(
    () => queryClient.invalidateQueries({ queryKey: queryKeys.projects.list(accessToken) }),
    [queryClient, accessToken],
  )

  const handleAssistantOpened = useCallback(() => {
    setAssistantProjectsEnabled(true)
    return queryClient.invalidateQueries({ queryKey: queryKeys.projects.list(accessToken) })
  }, [queryClient, accessToken])

  useEffect(() => {
    if (!loadProjectList) return undefined
    const handleChanged = () => { void reloadProjects() }
    window.addEventListener(CREATIVE_PROJECT_CHANGED, handleChanged)
    return () => window.removeEventListener(CREATIVE_PROJECT_CHANGED, handleChanged)
  }, [loadProjectList, reloadProjects])

  const selectNavigation = async (navigationId: string) => {
    if (!(await confirmCreativeNavigation())) return
    navigate(consoleNavPath(navigationId))
    setSidebarOpen(false)
  }

  const navigateProject = async (project: { id: number }, stage = 'OVERVIEW', search = '') => {
    if (!(await confirmCreativeNavigation())) return false
    const keepSelection = !search && storyboardOpen && ['STORYBOARD', 'GENERATION'].includes(stage) && project.id === selectedProjectId
    navigate(consoleProjectPath(project.id, stage, search || (keepSelection ? location.search : '')))
    setSidebarOpen(false)
    return true
  }

  const openProject = (project: { id: number }) => navigateProject(project)

  const openChapter = async (chapterId: number, search = '') => {
    if (!selectedProjectId || !(await confirmCreativeNavigation())) return false
    navigate(consoleChapterPath(selectedProjectId, chapterId, search))
    return true
  }

  const navigateProjectStage = (stage: string, search = '') =>
    selectedProjectId ? navigateProject({ id: selectedProjectId }, stage, search) : false

  const isStudioFullBleed = activeNav === 'project'

  return (
    <div
      data-view={activeNav === 'project' ? 'project-studio' : activeNav}
      data-sidebar-collapsed={sidebarCollapsed}
      className={cn(
        'flex min-h-screen bg-[#09090b] text-zinc-100',
        isStudioFullBleed && 'lg:h-dvh lg:overflow-hidden',
      )}
    >
      {/* 左侧导航栏（桌面可折叠，移动端抽屉） */}
      <aside
        id="dashboard-sidebar"
        className={cn(
          'fixed inset-y-0 left-0 z-40 flex flex-col border-r border-white/[0.08] bg-[#0c0c0e] transition-all duration-200 ease-out lg:sticky lg:top-0 lg:h-dvh',
          sidebarCollapsed ? 'lg:w-[58px]' : 'lg:w-[196px]',
          sidebarOpen ? 'w-[228px] translate-x-0 shadow-2xl' : 'w-[228px] -translate-x-full lg:translate-x-0',
        )}
      >
        <div className={cn(
          'flex items-center border-b border-white/[0.07] px-3',
          isStudioFullBleed ? 'h-12' : 'h-14',
          sidebarCollapsed ? 'lg:justify-center lg:px-2' : 'justify-between',
        )}>
          {!sidebarCollapsed && (
            <button
              type="button"
              aria-label="Manga"
              title="Manga"
              onClick={async () => { if (await confirmCreativeNavigation()) onExit() }}
              className="inline-flex cursor-pointer items-center gap-1.5 font-serif text-[26px] font-semibold leading-none tracking-tight text-zinc-50 transition-opacity hover:opacity-85"
            >
              <span>Manga</span>
              <Sparkles size={12} aria-hidden="true" className="text-zinc-400" />
            </button>
          )}
          <button
            type="button"
            aria-controls="dashboard-navigation"
            aria-expanded={!sidebarCollapsed}
            aria-label={t(sidebarCollapsed ? 'dashboard.expandSidebar' : 'dashboard.collapseSidebar')}
            title={t(sidebarCollapsed ? 'dashboard.expandSidebar' : 'dashboard.collapseSidebar')}
            onClick={toggleSidebarCollapsed}
            className="hidden h-8 w-8 cursor-pointer items-center justify-center rounded-lg text-zinc-400 transition-colors hover:bg-white/[0.06] hover:text-zinc-100 lg:inline-flex"
          >
            {sidebarCollapsed ? <PanelLeftOpen size={17} /> : <PanelLeftClose size={17} />}
          </button>
        </div>

        <nav
          id="dashboard-navigation"
          aria-label={t('dashboard.navigation')}
          className="flex-1 space-y-1 overflow-y-auto p-2.5"
        >
          {SIDEBAR_NAV_ITEMS.filter((item) => !item.adminOnly || isAdmin).map(({ id, labelKey, icon: Icon }) => {
            const active = highlightedNav === id
            return (
              <button
                key={id}
                type="button"
                aria-current={active ? 'page' : undefined}
                aria-label={t(labelKey)}
                title={t(labelKey)}
                onClick={() => { void selectNavigation(id) }}
                className={cn(
                  'group flex h-9 w-full cursor-pointer items-center gap-2.5 rounded-xl px-2.5 text-[13px] font-medium transition-all duration-150',
                  sidebarCollapsed && 'lg:justify-center lg:px-0',
                  active
                    ? 'bg-white/[0.11] text-white shadow-[inset_0_1px_0_rgba(255,255,255,0.08)]'
                    : 'text-zinc-400 hover:bg-white/[0.05] hover:text-zinc-100',
                )}
              >
                <Icon
                  size={17}
                  strokeWidth={1.8}
                  className={cn('shrink-0 transition-colors', active ? 'text-white' : 'text-zinc-400 group-hover:text-zinc-200')}
                />
                <span className={cn('truncate', sidebarCollapsed && 'lg:hidden')}>{t(labelKey)}</span>
              </button>
            )
          })}
        </nav>

        <div className="border-t border-white/[0.07] p-2.5">
          <button
            type="button"
            aria-label={t('dashboard.helpDocs')}
            title={t('dashboard.helpDocs')}
            className={cn(
              'flex h-9 w-full cursor-pointer items-center gap-2.5 rounded-xl px-2.5 text-xs text-zinc-400 transition-colors hover:bg-white/[0.05] hover:text-zinc-100',
              sidebarCollapsed && 'lg:justify-center lg:px-0',
            )}
          >
            <HelpCircle size={16} className="shrink-0" />
            <span className={cn('flex-1 truncate text-left', sidebarCollapsed && 'lg:hidden')}>
              {t('dashboard.helpDocs')}
            </span>
            <ChevronDown size={14} className={cn('shrink-0 opacity-60', sidebarCollapsed && 'lg:hidden')} />
          </button>
        </div>
      </aside>

      {sidebarOpen && (
        <button
          type="button"
          aria-label={t('dashboard.closeMenu')}
          onClick={() => setSidebarOpen(false)}
          className="fixed inset-0 z-30 bg-black/70 backdrop-blur-xs lg:hidden"
        />
      )}

      {/* 右侧主区 */}
      <div
        className={cn(
          'flex min-w-0 flex-1 flex-col',
          isStudioFullBleed && 'lg:min-h-0 lg:overflow-hidden',
        )}
      >
        <header
          className={cn(
            'sticky top-0 z-20 flex shrink-0 items-center justify-between gap-3 border-b border-white/[0.07] bg-[#09090b]/85 px-4 backdrop-blur-xl',
            isStudioFullBleed ? 'h-12' : 'h-14',
          )}
        >
          <button
            type="button"
            aria-controls="dashboard-sidebar"
            aria-expanded={sidebarOpen}
            aria-label={t(sidebarOpen ? 'dashboard.closeMenu' : 'dashboard.openMenu')}
            onClick={() => setSidebarOpen(!sidebarOpen)}
            className="inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-lg border border-white/[0.09] text-zinc-300 hover:bg-white/[0.06] lg:hidden"
          >
            {sidebarOpen ? <X size={18} /> : <Menu size={18} />}
          </button>

          <div className="relative ml-auto flex items-center gap-2">
            <button
              type="button"
              aria-label={t('dashboard.search')}
              className="inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-full border border-white/[0.08] bg-white/[0.03] text-zinc-400 transition-colors hover:border-white/[0.16] hover:text-zinc-100"
            >
              <Search size={16} />
            </button>

            <button
              type="button"
              aria-label={t('dashboard.notifications')}
              title={t('dashboard.notifications')}
              onClick={() => setTaskPanelOpen(!taskPanelOpen)}
              className="relative inline-flex h-9 w-9 cursor-pointer items-center justify-center rounded-full border border-white/[0.08] bg-white/[0.03] text-zinc-400 transition-colors hover:border-white/[0.16] hover:text-zinc-100"
            >
              <Bell size={16} />
              {activeTasks.length > 0 && (
                <span className="absolute -right-0.5 -top-0.5 inline-flex h-4 min-w-4 items-center justify-center rounded-full bg-white px-1 text-[10px] font-semibold text-zinc-950">
                  {activeTasks.length}
                </span>
              )}
            </button>

            {taskPanelOpen && (
              <div className="absolute right-0 top-11 z-40 w-[300px] overflow-hidden rounded-2xl border border-white/[0.11] bg-[#141417]/95 p-3 shadow-[0_20px_56px_rgba(0,0,0,0.75)] backdrop-blur-xl animate-studio-popover">
                <header className="mb-2 flex items-center justify-between border-b border-white/[0.07] pb-2">
                  <strong className="text-xs font-semibold text-zinc-100">{t('dashboard.notifications')}</strong>
                  <button
                    type="button"
                    onClick={() => setTaskPanelOpen(false)}
                    className="inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-md text-zinc-400 hover:bg-white/[0.06] hover:text-zinc-100"
                  >
                    <X size={13} />
                  </button>
                </header>
                {activeTasks.length === 0 ? (
                  <p className="py-4 text-center text-xs text-zinc-500">{t('tasks.none')}</p>
                ) : (
                  <div className="max-h-72 space-y-2 overflow-y-auto">
                    {activeTasks.map((task) => (
                      <article
                        key={task.id}
                        className="rounded-xl border border-white/[0.07] bg-[#1a1a1f] p-2.5 text-xs"
                      >
                        <strong className="block truncate font-medium text-zinc-100">{task.title}</strong>
                        <span className="mt-0.5 block text-[11px] text-zinc-400">
                          {task.completedUnits}/{task.totalUnits || '?'} · {task.status}
                        </span>
                        <small className="block truncate text-[11px] text-zinc-500">
                          {task.currentUnit || t('tasks.waiting')}
                        </small>
                      </article>
                    ))}
                  </div>
                )}
              </div>
            )}

            <LanguageSelector compact />
            <UserAccountMenu
              authSession={authSession}
              displayName={displayName}
              onLogout={async () => { if (await confirmCreativeNavigation()) onLogout() }}
              onUserUpdated={onUserUpdated}
            />
          </div>
        </header>

        <main
          style={isStudioFullBleed ? ({ '--studio-viewport-height': '100%' } as CSSProperties) : undefined}
          className={cn(
            'min-w-0 flex-1',
            isStudioFullBleed ? 'flex flex-col p-2.5 sm:p-3 lg:min-h-0 lg:overflow-hidden' : 'p-4 sm:p-6',
          )}
        >
          {storyboardOpen && selectedProjectId != null ? (
            <StoryboardModule
              key={`${authSession?.user?.id}.${selectedProjectId}`}
              accessToken={accessToken}
              projectId={selectedProjectId}
              stage={projectStage}
              onBackToProjects={() => { void selectNavigation('projects') }}
              onNavigateStage={navigateProjectStage}
            />
          ) : activeNav === 'project' && selectedProjectId != null ? (
            <ProjectWorkspace
              key={`${authSession?.user?.id}.${selectedProjectId}`}
              accessToken={accessToken}
              projectId={selectedProjectId}
              initialStage={projectStage}
              initialChapterId={selectedChapterId}
              onBack={() => { void selectNavigation('projects') }}
              onNavigateStage={navigateProjectStage}
              onNavigateChapter={openChapter}
            />
          ) : activeNav === 'projects' ? (
            <ProjectModule
              accessToken={accessToken}
              projects={projects}
              loading={projectsQuery.isLoading}
              error={projectsError}
              onProjectsChanged={reloadProjects}
              onOpenProject={openProject}
            />
          ) : activeNav === 'ai-settings' ? (
            <AiProviderSettings accessToken={accessToken} isGuest={isGuest} />
          ) : activeNav === OPERATIONS_NAV && isAdmin ? (
            <RuntimeOperations accessToken={accessToken} />
          ) : activeNav === AGENT_PROFILE_NAV && isAdmin ? (
            <AdminAgentProfiles accessToken={accessToken} projects={projects} />
          ) : (
            <div className="mx-auto w-full max-w-[1320px] space-y-8 pb-10 animate-studio-fade">
              {/* 欢迎头部 */}
              <section aria-labelledby="dashboard-title" className="flex flex-wrap items-center justify-between gap-4">
                <div className="space-y-1">
                  <h1 id="dashboard-title" className="text-2xl font-semibold tracking-tight text-zinc-50">
                    {t('dashboard.welcome', { name: displayName })}
                  </h1>
                  <p className="text-xs text-zinc-400">{t('dashboard.welcomeDescription')}</p>
                </div>
                <Button onClick={() => { void selectNavigation('projects') }}>
                  <Plus className="h-4 w-4" />
                  <span>{t('dashboard.newProject')}</span>
                </Button>
              </section>

              {/* 快捷创作工具卡片 */}
              <section aria-label={t('dashboard.aiToolsLabel')} className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
                {AI_TOOL_ITEMS.map(({ titleKey, descriptionKey, icon: Icon }, index) => (
                  <button
                    key={titleKey}
                    type="button"
                    onClick={() => { if (index === 1) void selectNavigation('projects') }}
                    className="group flex cursor-pointer items-center gap-3.5 rounded-2xl border border-white/[0.08] bg-[#111113] p-4 text-left transition-all duration-150 hover:border-white/[0.18] hover:bg-[#151519]"
                  >
                    <span className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-xl border border-white/[0.09] bg-[#1a1a1f] text-zinc-100 transition-transform duration-200 group-hover:scale-105">
                      <Icon size={20} />
                    </span>
                    <span className="min-w-0 flex-1">
                      <strong className="block truncate text-[13px] font-semibold text-zinc-100">
                        {t(titleKey)}
                      </strong>
                      <small className="mt-0.5 block truncate text-[11px] text-zinc-500">
                        {t(descriptionKey)}
                      </small>
                    </span>
                    <ArrowRight
                      size={15}
                      className="shrink-0 text-zinc-500 transition-transform duration-150 group-hover:translate-x-0.5 group-hover:text-zinc-200"
                    />
                  </button>
                ))}
              </section>

              {/* 创作横幅 */}
              <section
                aria-labelledby="creation-hero-title"
                className="relative overflow-hidden rounded-2xl border border-white/[0.09] bg-[#111113]"
              >
                <img
                  src="/assets/manga-duel-hero.png"
                  alt={t('dashboard.hero.imageAlt')}
                  className="h-[220px] w-full object-cover opacity-55"
                />
                <div className="absolute inset-0 bg-gradient-to-r from-[#09090b] via-[#09090b]/80 to-transparent" />
                <div className="absolute inset-0 flex flex-col justify-center gap-3 p-7">
                  <h2 id="creation-hero-title" className="max-w-md text-xl font-semibold tracking-tight text-white">
                    {t('dashboard.hero.title')}
                  </h2>
                  <p className="max-w-md text-xs leading-relaxed text-zinc-300">
                    {t('dashboard.hero.description')}
                  </p>
                  <div className="pt-1">
                    <Button onClick={() => { void selectNavigation('projects') }}>
                      <WandSparkles className="h-4 w-4" />
                      <span>{t('dashboard.hero.action')}</span>
                    </Button>
                  </div>
                </div>
              </section>

              {/* 最近项目 */}
              <section aria-labelledby="recent-projects-title" className="space-y-3.5">
                <div className="flex items-center justify-between">
                  <h2 id="recent-projects-title" className="text-sm font-semibold text-zinc-100">
                    {t('dashboard.recentProjects')}
                  </h2>
                  <Button variant="ghost" size="sm" onClick={() => { void selectNavigation('projects') }}>
                    <span>{t('common.viewAll')}</span>
                    <ArrowRight size={13} />
                  </Button>
                </div>

                <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
                  {projects.slice(0, 4).map((project) => (
                    <button
                      key={project.id}
                      type="button"
                      onClick={() => { void openProject(project) }}
                      className="group flex cursor-pointer flex-col overflow-hidden rounded-2xl border border-white/[0.08] bg-[#111113] text-left transition-all duration-150 hover:border-white/[0.18] hover:bg-[#151518]"
                    >
                      <div className="relative grid aspect-[16/10] w-full place-items-center overflow-hidden bg-[#18181c]">
                        <MediaImage
                          src={project.coverPreviewUrl || project.coverUrl}
                          fallback={<div className="flex h-full w-full items-center justify-center text-zinc-600"><ImageIcon size={24} /></div>}
                          className="absolute inset-0 h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]"
                        />
                        <MoreVertical size={15} className="absolute right-2.5 top-2.5 text-zinc-300 drop-shadow" />
                      </div>
                      <div className="flex items-center justify-between gap-2 p-3.5">
                        <div className="min-w-0">
                          <h3 className="truncate text-[13px] font-semibold text-zinc-100">{project.name}</h3>
                          <p className="mt-0.5 text-[11px] text-zinc-500">
                            {new Date(project.updatedAt).toLocaleDateString()}
                          </p>
                        </div>
                        <span className="shrink-0 rounded-md border border-white/[0.08] bg-white/[0.04] px-2 py-0.5 text-[11px] text-zinc-300">
                          {t('projects.shotCount', { count: project.shotCount })}
                        </span>
                      </div>
                    </button>
                  ))}
                  {!projectsQuery.isLoading && projects.length === 0 && (
                    <p className="col-span-full rounded-2xl border border-dashed border-white/[0.1] bg-[#111113] py-8 text-center text-xs text-zinc-500">
                      {projectsError || t('projects.emptyHint')}
                    </p>
                  )}
                </div>
              </section>

              {/* 我的作品 */}
              <section aria-labelledby="my-creations-title" className="space-y-4">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div className="flex flex-wrap items-center gap-3">
                    <h2 id="my-creations-title" className="text-sm font-semibold text-zinc-100">
                      {t('dashboard.creations')}
                    </h2>
                    <div
                      role="group"
                      aria-label={t('dashboard.filters.label')}
                      className="inline-flex gap-1 rounded-xl border border-white/[0.07] bg-[#111113] p-1"
                    >
                      {CREATION_FILTERS.map(({ id, labelKey }) => (
                        <button
                          key={id}
                          type="button"
                          onClick={() => setActiveFilter(id)}
                          className={cn(
                            'h-7 cursor-pointer rounded-lg px-2.5 text-xs font-medium transition-colors',
                            activeFilter === id
                              ? 'bg-white text-zinc-950'
                              : 'text-zinc-400 hover:text-zinc-100',
                          )}
                        >
                          {t(labelKey)}
                        </button>
                      ))}
                    </div>
                  </div>
                  <div className="flex items-center gap-1.5">
                    <Button variant="ghost" size="sm">
                      <span>{t('common.viewAll')}</span>
                      <ArrowRight size={13} />
                    </Button>
                    <Button variant="secondary" size="icon" aria-label={t('dashboard.gridView')}>
                      <Grid2X2 size={14} />
                    </Button>
                  </div>
                </div>

                <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
                  {CREATIONS.map((creation) => (
                    <article
                      key={creation.title}
                      className="group overflow-hidden rounded-2xl border border-white/[0.08] bg-[#111113] transition-colors hover:border-white/[0.18]"
                    >
                      <div className="relative aspect-[16/10] overflow-hidden bg-[#18181c]">
                        <img
                          src={creation.image}
                          alt=""
                          className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]"
                        />
                        <span className="absolute bottom-2 left-2 inline-flex items-center gap-1 rounded-md bg-black/75 px-2 py-0.5 text-[11px] text-zinc-100 backdrop-blur-sm">
                          <Play size={10} fill="currentColor" /> {creation.duration}
                        </span>
                        <span className="absolute bottom-2 right-2 inline-flex items-center gap-1 rounded-md bg-black/75 px-2 py-0.5 text-[11px] text-zinc-300 backdrop-blur-sm">
                          <Video size={11} /> HD
                        </span>
                      </div>
                      <div className="flex items-center justify-between gap-2 p-3.5">
                        <div className="min-w-0">
                          <h3 className="truncate text-[13px] font-semibold text-zinc-100">{creation.title}</h3>
                          <p className="mt-0.5 text-[11px] text-zinc-500">
                            {t('dashboard.creation.meta', { views: creation.views, days: creation.days })}
                          </p>
                        </div>
                        <MoreVertical size={15} className="shrink-0 text-zinc-500" />
                      </div>
                    </article>
                  ))}
                </div>
              </section>
            </div>
          )}
        </main>
      </div>

      {!isGuest && (
        <MangaAssistant
          accessToken={accessToken}
          userId={authSession?.user?.id}
          projects={projects}
          onOpened={handleAssistantOpened}
          projectId={activeNav === 'project' ? selectedProjectId : null}
        />
      )}
    </div>
  )
}
