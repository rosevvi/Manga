import { create } from 'zustand'

export type ToastVariant = 'error' | 'warning' | 'success' | 'info'

export interface ToastItem {
  id: string
  variant: ToastVariant
  title?: string
  message: string
  durationMs: number
  createdAt: number
}

interface ToastInput {
  variant: ToastVariant
  message: string
  title?: string
  durationMs?: number
}

interface ToastState {
  items: ToastItem[]
  push: (input: ToastInput) => string
  dismiss: (id: string) => void
  clear: () => void
}

const DEFAULT_DURATION_MS: Record<ToastVariant, number> = {
  error: 6000,
  warning: 5000,
  success: 3200,
  info: 3600,
}

const MAX_VISIBLE_TOASTS = 4

let nextToastSeq = 1

export const useToastStore = create<ToastState>((set) => ({
  items: [],
  push: ({ variant, message, title, durationMs }) => {
    const trimmed = message.trim()
    if (!trimmed) return ''
    const now = Date.now()
    const id = `toast-${now}-${nextToastSeq++}`
    const resolvedDuration = durationMs ?? DEFAULT_DURATION_MS[variant]

    set((state) => {
      // 相同文案去重并刷新到顶部，避免重复点击刷屏
      const filtered = state.items.filter(
        (item) => !(item.variant === variant && item.message === trimmed && item.title === title),
      )
      const next: ToastItem = {
        id,
        variant,
        title,
        message: trimmed,
        durationMs: resolvedDuration,
        createdAt: now,
      }
      return { items: [next, ...filtered].slice(0, MAX_VISIBLE_TOASTS) }
    })

    return id
  },
  dismiss: (id) =>
    set((state) => ({
      items: state.items.filter((item) => item.id !== id),
    })),
  clear: () => set({ items: [] }),
}))

/** 全局悬浮提示入口，可在组件外或异步回调中直接调用。 */
export const toast = {
  error: (message: string, title?: string, durationMs?: number) =>
    useToastStore.getState().push({ variant: 'error', message, title, durationMs }),
  warning: (message: string, title?: string, durationMs?: number) =>
    useToastStore.getState().push({ variant: 'warning', message, title, durationMs }),
  success: (message: string, title?: string, durationMs?: number) =>
    useToastStore.getState().push({ variant: 'success', message, title, durationMs }),
  info: (message: string, title?: string, durationMs?: number) =>
    useToastStore.getState().push({ variant: 'info', message, title, durationMs }),
  dismiss: (id: string) => useToastStore.getState().dismiss(id),
  clear: () => useToastStore.getState().clear(),
}
