const HISTORY_INDEX = 'mangaWorkspaceIndex'

/** 读取应用内历史位置，用于撤回和重放浏览器的前进或后退。 */
export function workspaceHistoryIndex(state: Record<string, any> | null = window.history.state): number | null {
  return Number.isInteger(state?.[HISTORY_INDEX]) ? (state![HISTORY_INDEX] as number) : null
}

/** 为直接打开的页面建立起点，保留当前入口的其他历史数据。 */
export function ensureWorkspaceHistoryIndex(): number {
  const index = workspaceHistoryIndex()
  if (index !== null) return index
  window.history.replaceState({ ...(window.history.state ?? {}), [HISTORY_INDEX]: 0 }, '')
  return 0
}
