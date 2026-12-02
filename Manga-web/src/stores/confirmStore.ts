import { create } from 'zustand'

export interface ConfirmRequestOptions {
  title: string
  message: string
  confirmLabel: string
  danger?: boolean
}

interface ConfirmState {
  request: ConfirmRequestOptions | null
  resolver: ((accepted: boolean) => void) | null
  confirm: (options: ConfirmRequestOptions) => Promise<boolean>
  resolve: (accepted: boolean) => void
}

/** 全局单实例异步确认弹窗状态，阻止重复点击叠加弹窗。 */
export const useConfirmStore = create<ConfirmState>((set, get) => ({
  request: null,
  resolver: null,

  confirm: (options) => {
    if (get().resolver) return Promise.resolve(false)
    return new Promise<boolean>((resolve) => {
      set({ request: options, resolver: resolve })
    })
  },

  resolve: (accepted) => {
    const pending = get().resolver
    set({ request: null, resolver: null })
    pending?.(accepted)
  },
}))
