import { Image as ImageIcon, LoaderCircle } from 'lucide-react'
import MediaImage from './MediaImage'
import { cn } from '@/lib/utils'

interface ChapterAssetImageProps {
  preview?: { src: string } | null
  alt?: string
  className?: string
  busy?: boolean
  busyLabel?: string
  compact?: boolean
}

/** 仅展示真实图片地址，空图统一居中呈现图标占位；生图进行中展示旋转指示。 */
export default function ChapterAssetImage({
  preview,
  alt = '',
  className,
  busy = false,
  busyLabel,
  compact = false,
}: ChapterAssetImageProps) {
  if (preview?.src) {
    return (
      <>
        <MediaImage
          src={preview.src}
          alt={alt}
          fallback={
            <span className="flex h-full w-full items-center justify-center text-zinc-600">
              <ImageIcon size={20} aria-hidden="true" />
            </span>
          }
          className={cn('absolute inset-0 h-full w-full object-cover', className)}
        />
        {busy && (
          <span
            role="status"
            aria-label={busyLabel || '正在生成图片'}
            className="pointer-events-none absolute inset-0 z-[1] flex flex-col items-center justify-center gap-1.5 bg-black/55 text-amber-300 backdrop-blur-[1px]"
          >
            <LoaderCircle size={compact ? 16 : 20} aria-hidden="true" className="animate-spin" />
            {!compact && busyLabel && (
              <span className="text-[11px] font-medium text-amber-200">{busyLabel}</span>
            )}
          </span>
        )}
      </>
    )
  }

  if (busy) {
    return (
      <span
        role="status"
        aria-label={busyLabel || '正在生成图片'}
        className="flex h-full w-full flex-col items-center justify-center gap-1.5 text-amber-300"
      >
        <LoaderCircle size={compact ? 18 : 20} aria-hidden="true" className="animate-spin" />
        {!compact && busyLabel && (
          <span className="text-[11px] font-medium text-amber-200/90">{busyLabel}</span>
        )}
      </span>
    )
  }

  return (
    <span className="flex h-full w-full items-center justify-center text-zinc-600">
      <ImageIcon size={20} aria-hidden="true" />
    </span>
  )
}
