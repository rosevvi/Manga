import { create } from 'zustand'

interface CreativeTaskUiState {
  drawerOpen: boolean
  focusedRunId: string | null
  focusedProjectId: number | null
  openTask: (runId?: string | null, projectId?: number | null) => void
  closeDrawer: () => void
}

/** 任务中心与跨页面创作任务的轻量客户端 UI 状态。 */
export const useCreativeTaskStore = create<CreativeTaskUiState>((set) => ({
  drawerOpen: false,
  focusedRunId: null,
  focusedProjectId: null,

  openTask: (runId = null, projectId = null) => set({
    drawerOpen: true,
    focusedRunId: runId,
    focusedProjectId: projectId,
  }),

  closeDrawer: () => set({ drawerOpen: false }),
}))
