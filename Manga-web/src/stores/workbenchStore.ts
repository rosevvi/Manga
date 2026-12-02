import { create } from 'zustand'

const SIDEBAR_PREFERENCE_KEY = 'manga.dashboard.sidebarCollapsed'

function readSidebarCollapsed(): boolean {
  try {
    return typeof window !== 'undefined' && window.localStorage.getItem(SIDEBAR_PREFERENCE_KEY) === 'true'
  } catch {
    return false
  }
}

interface WorkbenchState {
  sidebarCollapsed: boolean
  sidebarMobileOpen: boolean
  taskPanelOpen: boolean
  toggleSidebarCollapsed: () => void
  setSidebarMobileOpen: (open: boolean) => void
  setTaskPanelOpen: (open: boolean) => void
  toggleTaskPanel: () => void
}

export const useWorkbenchStore = create<WorkbenchState>((set) => ({
  sidebarCollapsed: readSidebarCollapsed(),
  sidebarMobileOpen: false,
  taskPanelOpen: false,

  toggleSidebarCollapsed: () => set((state) => {
    const next = !state.sidebarCollapsed
    try { window.localStorage.setItem(SIDEBAR_PREFERENCE_KEY, String(next)) } catch { /* ignore */ }
    return { sidebarCollapsed: next }
  }),

  setSidebarMobileOpen: (open) => set({ sidebarMobileOpen: open }),
  setTaskPanelOpen: (open) => set({ taskPanelOpen: open }),
  toggleTaskPanel: () => set((state) => ({ taskPanelOpen: !state.taskPanelOpen })),
}))
