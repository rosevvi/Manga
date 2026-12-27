import { useEffect, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { CircleAlert, Trash2 } from 'lucide-react'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { useConfirmStore, type ConfirmRequestOptions } from '@/stores/confirmStore'
import { cn } from '@/lib/utils'

/** 全局异步确认弹窗宿主：底层由 shadcn Dialog + Zustand confirmStore 驱动。 */
export function WorkspaceConfirmProvider({ children }: { children: ReactNode }) {
  const { t } = useTranslation()
  const request = useConfirmStore((state) => state.request)
  const resolve = useConfirmStore((state) => state.resolve)

  useEffect(() => () => {
    if (useConfirmStore.getState().resolver) {
      useConfirmStore.getState().resolve(false)
    }
  }, [])

  const Icon = request?.danger ? Trash2 : CircleAlert

  return (
    <>
      {children}
      <Dialog
        open={Boolean(request)}
        onOpenChange={(open) => {
          if (!open) resolve(false)
        }}
      >
        <DialogContent hideClose overlayClassName="z-[150]" className="z-[155] max-w-[420px] p-5">
          {request && (
            <>
              <DialogHeader className="flex-row items-start gap-3.5 space-y-0">
                <span
                  aria-hidden="true"
                  className={cn(
                    'mt-0.5 inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-xl border',
                    request.danger
                      ? 'border-red-500/30 bg-red-500/12 text-red-300'
                      : 'border-white/[0.14] bg-white/[0.06] text-zinc-100',
                  )}
                >
                  <Icon className="h-[19px] w-[19px]" />
                </span>
                <div className="min-w-0 flex-1 space-y-1">
                  <DialogTitle className="text-[15px]">{request.title}</DialogTitle>
                  <DialogDescription className="max-h-[55vh] overflow-y-auto whitespace-pre-wrap break-words text-[13px] leading-relaxed">
                    {request.message}
                  </DialogDescription>
                </div>
              </DialogHeader>
              <DialogFooter className="pt-3">
                <Button variant="secondary" autoFocus onClick={() => resolve(false)}>
                  {t('common.cancel')}
                </Button>
                <Button
                  variant={request.danger ? 'dangerSolid' : 'default'}
                  onClick={() => resolve(true)}
                >
                  {request.confirmLabel}
                </Button>
              </DialogFooter>
            </>
          )}
        </DialogContent>
      </Dialog>
    </>
  )
}

/** 返回异步确认函数，取消、Esc 和点击遮罩均解析为 false。 */
export function useWorkspaceConfirm(): (options: ConfirmRequestOptions) => Promise<boolean> {
  return useConfirmStore((state) => state.confirm)
}
