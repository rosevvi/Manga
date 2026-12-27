/** 前端页面路径，集中维护页面跳转与规范化控制台子路由契约。 */
export const APP_ROUTE = Object.freeze({
  HOME: '/',
  CONSOLE: '/console',
  CONSOLE_PROJECTS: '/console/projects',
  CONSOLE_ASSETS: '/console/assets',
  CONSOLE_AI_TOOLS: '/console/ai-tools',
  CONSOLE_AI_SETTINGS: '/console/ai-settings',
  CONSOLE_AGENT_PROFILES: '/console/agent-profiles',
  CONSOLE_SYSTEM_CONFIG: '/console/system-config',
  CONSOLE_OPERATIONS: '/console/creative-operations',
} as const)

export const CONSOLE_NAV_ROUTES: Readonly<Record<string, string>> = Object.freeze({
  home: APP_ROUTE.CONSOLE,
  projects: APP_ROUTE.CONSOLE_PROJECTS,
  assets: APP_ROUTE.CONSOLE_ASSETS,
  'ai-tools': APP_ROUTE.CONSOLE_AI_TOOLS,
  'ai-settings': APP_ROUTE.CONSOLE_AI_SETTINGS,
  'agent-profiles': APP_ROUTE.CONSOLE_AGENT_PROFILES,
  'system-config': APP_ROUTE.CONSOLE_SYSTEM_CONFIG,
  'creative-operations': APP_ROUTE.CONSOLE_OPERATIONS,
})

export function consoleNavPath(navId: string): string {
  return CONSOLE_NAV_ROUTES[navId] ?? APP_ROUTE.CONSOLE
}

export function consoleProjectPath(
  projectId: string | number,
  stage = 'OVERVIEW',
  search = '',
): string {
  const encodedId = encodeURIComponent(String(projectId))
  const suffix =
    stage === 'OVERVIEW' ? '' : `/${stage === 'STORYBOARD' ? 'storyboards' : stage.toLowerCase()}`
  return `${APP_ROUTE.CONSOLE_PROJECTS}/${encodedId}${suffix}${search}`
}

export function consoleChapterPath(
  projectId: string | number,
  chapterId: string | number,
  search = '',
): string {
  return `${APP_ROUTE.CONSOLE_PROJECTS}/${encodeURIComponent(String(projectId))}/script/chapters/${encodeURIComponent(String(chapterId))}${search}`
}
