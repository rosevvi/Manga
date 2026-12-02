import { useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { ImageOff } from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { cn } from '@/lib/utils'

export interface MediaImageProps {
  src?: string | null
  alt?: string
  fallback?: ReactNode
  showErrorText?: boolean
  className?: string
}

/** 图片读取失败时显示本地化占位。 */
export default function MediaImage({
  src,
  alt = '',
  fallback,
  showErrorText = false,
  className,
}: MediaImageProps) {
  const { t } = useTranslation()
  const url = resolveMediaUrl(src)
  return (
    <ImagePreview
      key={url || src || ''}
      url={url}
      alt={alt}
      fallback={fallback}
      unavailable={Boolean(src)}
      errorText={t('common.imageUnavailable')}
      showErrorText={showErrorText}
      className={className}
    />
  )
}

function ImagePreview({
  url,
  alt,
  fallback,
  unavailable,
  errorText,
  showErrorText,
  className,
}: {
  url: string
  alt: string
  fallback?: ReactNode
  unavailable: boolean
  errorText: string
  showErrorText: boolean
  className?: string
}) {
  const [failed, setFailed] = useState(false)
  if (url && !failed) {
    return (
      <img
        src={url}
        alt={alt}
        referrerPolicy="no-referrer"
        onError={() => setFailed(true)}
        className={cn('h-full w-full object-cover', className)}
      />
    )
  }
  if (!unavailable) {
    return (
      <>
        {fallback ?? (
          <span className="flex h-full w-full items-center justify-center text-zinc-600">
            <ImageOff aria-hidden="true" size={20} />
          </span>
        )}
      </>
    )
  }

  return (
    <span
      className="flex h-full w-full flex-col items-center justify-center gap-1.5 p-2 text-center text-xs text-zinc-500"
      role="img"
      aria-label={errorText}
      title={errorText}
    >
      <ImageOff aria-hidden="true" size={20} className="shrink-0" />
      {showErrorText && <span>{errorText}</span>}
    </span>
  )
}
