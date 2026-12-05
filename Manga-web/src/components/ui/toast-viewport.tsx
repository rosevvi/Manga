import { useEffect, useRef } from 'react'
import { AlertCircle, AlertTriangle, CheckCircle2, Info, X } from 'lucide-react'
import { useToastStore, type ToastItem, type ToastVariant } from '@/stores/toastStore'
import { cn } from '@/lib/utils'

const VARIANT_META: Record<
  ToastVariant,
  { icon: typeof AlertCircle; cardClass: string; iconClass: string; titleClass: string }
> = {
  error: {
    icon: AlertCircle,
    cardClass: 'border-red-500/40 bg-[#1a1114]/95 text-red-100',
    iconClass: 'text-red-400',
    titleClass: 'text-red-200',
  },
  warning: {
    icon: AlertTriangle,
    cardClass: 'border-amber-500/40 bg-[#19150f]/95 text-amber-100',
    iconClass: 'text-amber-400',
    titleClass: 'text-amber-200',
  },
  success: {
    icon: CheckCircle2,
    cardClass: 'border-emerald-500/35 bg-[#101815]/95 text-emerald-100',
    iconClass: 'text-emerald-400',
    titleClass: 'text-emerald-200',
  },
  info: {
    icon: Info,
    cardClass: 'border-white/[0.16] bg-[#141418]/95 text-zinc-100',
    iconClass: 'text-zinc-300',
    titleClass: 'text-zinc-50',
  },
}

function ToastCard({ item, onDismiss }: { item: ToastItem; onDismiss: (id: string) => void }) {
  const timerRef = useRef<number | null>(null)
  const remainingRef = useRef(item.durationMs)
  const startedAtRef = useRef(Date.now())
  const meta = VARIANT_META[item.variant]
  const Icon = meta.icon

  const startTimer = () => {
    if (remainingRef.current <= 0) return
    startedAtRef.current = Date.now()
    timerRef.current = window.setTimeout(() => {
      onDismiss(item.id)
    }, remainingRef.current)
  }

  const pauseTimer = () => {
    if (timerRef.current !== null) {
      window.clearTimeout(timerRef.current)
      timerRef.current = null
      remainingRef.current = Math.max(400, remainingRef.current - (Date.now() - startedAtRef.current))
    }
  }

  useEffect(() => {
    startTimer()
    return () => {
      if (timerRef.current !== null) window.clearTimeout(timerRef.current)
    }
  }, [item.id])

  const assertive = item.variant === 'error' || item.variant === 'warning'

  return (
    <div
      role={assertive ? 'alert' : 'status'}
      aria-live={assertive ? 'assertive' : 'polite'}
      onMouseEnter={pauseTimer}
      onMouseLeave={startTimer}
      className={cn(
        'pointer-events-auto flex w-full items-start gap-2.5 rounded-xl border px-3.5 py-2.5 shadow-[0_18px_52px_rgba(0,0,0,0.78)] backdrop-blur-xl animate-studio-toast',
        meta.cardClass,
      )}
    >
      <Icon size={16} aria-hidden="true" className={cn('mt-0.5 shrink-0', meta.iconClass)} />
      <div className="min-w-0 flex-1 space-y-0.5 text-xs leading-relaxed">
        {item.title && (
          <strong className={cn('block font-semibold', meta.titleClass)}>{item.title}</strong>
        )}
        <p className="break-words text-current/90">{item.message}</p>
      </div>
      <button
        type="button"
        aria-label="关闭提示"
        onClick={() => onDismiss(item.id)}
        className="inline-flex h-6 w-6 shrink-0 cursor-pointer items-center justify-center rounded-md text-current/60 transition-colors hover:bg-white/[0.08] hover:text-current"
      >
        <X size={13} />
      </button>
    </div>
  )
}

/** 全局悬浮提示容器：始终置于弹窗遮罩之上（z-[220]），不遮挡底层操作。 */
export function ToastViewport() {
  const items = useToastStore((state) => state.items)
  const dismiss = useToastStore((state) => state.dismiss)

  if (!items.length) return null

  return (
    <div
      aria-label="系统消息提示"
      className="pointer-events-none fixed left-1/2 top-4 z-[220] flex w-[min(460px,calc(100vw-2rem))] -translate-x-1/2 flex-col gap-2"
    >
      {items.map((item) => (
        <ToastCard key={item.id} item={item} onDismiss={dismiss} />
      ))}
    </div>
  )
}
