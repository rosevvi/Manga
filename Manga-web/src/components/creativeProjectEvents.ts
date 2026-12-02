import { queryClient, queryKeys } from '@/lib/queryClient'

/** 审批落库后通知当前控制台刷新项目事实。 */
export const CREATIVE_PROJECT_CHANGED = 'manga:creative-project-changed'

/** 同步失效 TanStack Query 缓存并触发自定义事件，确保所有组件重新拉取最新数据。 */
export function notifyCreativeProjectChanged(projectId?: string | number | null): void {
  void queryClient.invalidateQueries({ queryKey: queryKeys.projects.all })
  if (projectId !== undefined && projectId !== null) {
    void queryClient.invalidateQueries({ queryKey: queryKeys.projects.workspace(projectId) })
  }
  if (typeof window !== 'undefined') {
    window.dispatchEvent(new CustomEvent(CREATIVE_PROJECT_CHANGED, { detail: { projectId } }))
  }
}
