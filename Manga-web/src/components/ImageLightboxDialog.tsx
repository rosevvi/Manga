import {
  useEffect,
  useRef,
  useState,
  type PointerEvent as ReactPointerEvent,
} from 'react'
import { ExternalLink, RotateCcw, X, ZoomIn, ZoomOut } from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import MediaImage from './MediaImage'
import { Dialog, DialogContent, DialogTitle } from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

/** 图片大图预览缩放区间与步进配置。 */
export const IMAGE_LIGHTBOX_ZOOM = Object.freeze({
  min: 1,
  max: 4,
  step: 0.25,
  doubleClick: 2,
})

/** 将缩放倍率钳制到合法区间并保留两位小数，避免浮点累积误差。 */
export function clampLightboxZoom(value: number): number {
  const clamped = Math.min(IMAGE_LIGHTBOX_ZOOM.max, Math.max(IMAGE_LIGHTBOX_ZOOM.min, value))
  return Math.round(clamped * 100) / 100
}

interface ImageLightboxDialogProps {
  src: string
  title: string
  subtitle?: string
  onClose: () => void
}

/** 支持滚轮缩放、双击放大、拖拽查看细节与新标签页打开原图的大图预览弹窗。 */
export default function ImageLightboxDialog({
  src,
  title,
  subtitle,
  onClose,
}: ImageLightboxDialogProps) {
  const [zoom, setZoom] = useState<number>(IMAGE_LIGHTBOX_ZOOM.min)
  const [offset, setOffset] = useState({ x: 0, y: 0 })
  const [dragging, setDragging] = useState(false)
  const [canvasEl, setCanvasEl] = useState<HTMLDivElement | null>(null)
  const dragOrigin = useRef<{ pointerId: number; startX: number; startY: number; originX: number; originY: number } | null>(null)
  const resolvedUrl = resolveMediaUrl(src)

  const updateZoom = (nextValue: number) => {
    const next = clampLightboxZoom(nextValue)
    setZoom(next)
    if (next <= IMAGE_LIGHTBOX_ZOOM.min) {
      setOffset({ x: 0, y: 0 })
    }
  }

  const resetView = () => {
    setZoom(IMAGE_LIGHTBOX_ZOOM.min)
    setOffset({ x: 0, y: 0 })
  }

  const toggleDoubleClickZoom = () => {
    if (zoom > IMAGE_LIGHTBOX_ZOOM.min) {
      resetView()
    } else {
      updateZoom(IMAGE_LIGHTBOX_ZOOM.doubleClick)
    }
  }

  useEffect(() => {
    if (!canvasEl) return undefined
    const onWheel = (event: WheelEvent) => {
      event.preventDefault()
      const delta = event.deltaY < 0 ? IMAGE_LIGHTBOX_ZOOM.step : -IMAGE_LIGHTBOX_ZOOM.step
      setZoom((current) => {
        const next = clampLightboxZoom(current + delta)
        if (next <= IMAGE_LIGHTBOX_ZOOM.min) setOffset({ x: 0, y: 0 })
        return next
      })
    }
    canvasEl.addEventListener('wheel', onWheel, { passive: false })
    return () => canvasEl.removeEventListener('wheel', onWheel)
  }, [canvasEl])

  const handlePointerDown = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (zoom <= IMAGE_LIGHTBOX_ZOOM.min || event.button !== 0) return
    event.currentTarget.setPointerCapture(event.pointerId)
    dragOrigin.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      originX: offset.x,
      originY: offset.y,
    }
    setDragging(true)
  }

  const handlePointerMove = (event: ReactPointerEvent<HTMLDivElement>) => {
    const origin = dragOrigin.current
    if (!origin || origin.pointerId !== event.pointerId) return
    setOffset({
      x: origin.originX + (event.clientX - origin.startX),
      y: origin.originY + (event.clientY - origin.startY),
    })
  }

  const endDrag = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (dragOrigin.current?.pointerId === event.pointerId) {
      dragOrigin.current = null
      setDragging(false)
    }
  }

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === '+' || event.key === '=') {
        event.preventDefault()
        setZoom((current) => clampLightboxZoom(current + IMAGE_LIGHTBOX_ZOOM.step))
      } else if (event.key === '-' || event.key === '_') {
        event.preventDefault()
        setZoom((current) => {
          const next = clampLightboxZoom(current - IMAGE_LIGHTBOX_ZOOM.step)
          if (next <= IMAGE_LIGHTBOX_ZOOM.min) setOffset({ x: 0, y: 0 })
          return next
        })
      } else if (event.key === '0') {
        event.preventDefault()
        setZoom(IMAGE_LIGHTBOX_ZOOM.min)
        setOffset({ x: 0, y: 0 })
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [])

  const zoomPercent = Math.round(zoom * 100)
  const isZoomed = zoom > IMAGE_LIGHTBOX_ZOOM.min

  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open) onClose()
      }}
    >
      <DialogContent
        hideClose
        overlayClassName="z-[140] bg-black/90 backdrop-blur-md"
        className="z-[145] flex h-[min(92dvh,940px)] max-h-[92dvh] w-[min(94vw,1280px)] max-w-[94vw] flex-col gap-0 overflow-hidden border-white/[0.12] bg-[#0b0b0e] p-0"
      >
        <header className="flex shrink-0 items-center justify-between gap-3 border-b border-white/[0.08] bg-[#101014] px-4 py-2.5">
          <div className="min-w-0">
            <DialogTitle className="truncate text-sm font-medium text-zinc-100">
              {title}
            </DialogTitle>
            {subtitle && (
              <p className="truncate text-[11px] text-zinc-500">{subtitle}</p>
            )}
          </div>

          <div className="flex shrink-0 items-center gap-1">
            <Button
              type="button"
              variant="ghost"
              size="icon"
              aria-label="缩小图片"
              title="缩小 (-)"
              disabled={zoom <= IMAGE_LIGHTBOX_ZOOM.min}
              onClick={() => updateZoom(zoom - IMAGE_LIGHTBOX_ZOOM.step)}
              className="h-8 w-8 text-zinc-300 hover:text-white"
            >
              <ZoomOut size={15} />
            </Button>

            <button
              type="button"
              title="重置为适应窗口 (0)"
              onClick={resetView}
              className="h-7 min-w-[52px] cursor-pointer rounded-md border border-white/[0.08] bg-white/[0.04] px-2 text-xs font-medium tabular-nums text-zinc-200 transition-colors hover:border-white/[0.2] hover:bg-white/[0.08]"
            >
              {zoomPercent}%
            </button>

            <Button
              type="button"
              variant="ghost"
              size="icon"
              aria-label="放大图片"
              title="放大 (+)"
              disabled={zoom >= IMAGE_LIGHTBOX_ZOOM.max}
              onClick={() => updateZoom(zoom + IMAGE_LIGHTBOX_ZOOM.step)}
              className="h-8 w-8 text-zinc-300 hover:text-white"
            >
              <ZoomIn size={15} />
            </Button>

            <Button
              type="button"
              variant="ghost"
              size="icon"
              aria-label="重置视图"
              title="重置视图 (0)"
              disabled={!isZoomed && offset.x === 0 && offset.y === 0}
              onClick={resetView}
              className="h-8 w-8 text-zinc-300 hover:text-white"
            >
              <RotateCcw size={14} />
            </Button>

            {resolvedUrl && (
              <a
                href={resolvedUrl}
                target="_blank"
                rel="noreferrer"
                aria-label="在新标签页查看原图"
                title="在新标签页查看原图"
                className="inline-flex h-8 w-8 items-center justify-center rounded-lg text-zinc-300 transition-colors hover:bg-white/[0.06] hover:text-white"
              >
                <ExternalLink size={14} />
              </a>
            )}

            <div className="mx-1 h-4 w-px bg-white/[0.1]" aria-hidden="true" />

            <Button
              type="button"
              variant="ghost"
              size="icon"
              aria-label="关闭大图预览"
              autoFocus
              onClick={onClose}
              className="h-8 w-8 text-zinc-300 hover:text-white"
            >
              <X size={16} />
            </Button>
          </div>
        </header>

        <div
          ref={setCanvasEl}
          onDoubleClick={toggleDoubleClickZoom}
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={endDrag}
          onPointerCancel={endDrag}
          className={cn(
            'relative flex min-h-0 flex-1 select-none items-center justify-center overflow-hidden bg-[#070709] p-4',
            isZoomed ? (dragging ? 'cursor-grabbing' : 'cursor-grab') : 'cursor-zoom-in',
          )}
        >
          <div
            style={{
              transform: `translate3d(${offset.x}px, ${offset.y}px, 0) scale(${zoom})`,
              transition: dragging ? 'none' : 'transform 140ms ease-out',
            }}
            className="flex h-full w-full items-center justify-center will-change-transform"
          >
            <MediaImage
              src={src}
              alt={title}
              showErrorText
              className="pointer-events-none h-full w-full object-contain"
            />
          </div>
        </div>

        <footer className="flex shrink-0 items-center justify-between border-t border-white/[0.07] bg-[#101014] px-4 py-2 text-[11px] text-zinc-500">
          <span>滚轮缩放 · 双击切换 200% · 放大后可拖拽查看细节</span>
          <span>按 Esc 关闭</span>
        </footer>
      </DialogContent>
    </Dialog>
  )
}
