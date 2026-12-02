import { Image as ImageIcon } from 'lucide-react'
import MediaImage from './MediaImage'
import { cn } from '@/lib/utils'

interface ChapterAssetImageProps {
  preview?: { src: string } | null
  alt?: string
  className?: string
}

/** 仅展示真实图片地址，空图统一居中呈现图标占位。 */
export default function ChapterAssetImage({ preview, alt = '', className }: ChapterAssetImageProps) {
  return preview?.src ? (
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
  ) : (
    <span className="flex h-full w-full items-center justify-center text-zinc-600">
      <ImageIcon size={20} aria-hidden="true" />
    </span>
  )
}
