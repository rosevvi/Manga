import { useRef, useState, type ChangeEvent, type DragEvent, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { ImagePlus, Images, Link, LoaderCircle, Upload, X } from 'lucide-react'
import { uploadProjectImage } from '@/api/projectApi'
import { toast } from '@/stores/toastStore'
import MediaImage from './MediaImage'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'

interface ImageInputProps {
  accessToken: string
  value: string
  previewUrl?: string
  onChange: (value: string) => void
  maxLength?: number
  uploadSubDir?: string
  placeholder?: string
  previewClassName?: string
  /** 可选内联标签，设置后与「上传 / 链接」模式切换合并到同一行，节省纵向空间。 */
  label?: ReactNode
  compact?: boolean
  uploadOnly?: boolean
  onUploadingChange?: (uploading: boolean) => void
  onError?: (message: string) => void
}

/** 图片输入组件，支持本地拖拽上传、点击上传、URL 手动填写、预览清除与悬浮错误提示。 */
export default function ImageInput({
  accessToken,
  value,
  previewUrl,
  onChange,
  maxLength,
  uploadSubDir = 'images',
  placeholder,
  previewClassName = '',
  label,
  compact = false,
  uploadOnly = false,
  onUploadingChange,
  onError,
}: ImageInputProps) {
  const { t } = useTranslation()
  const fileRef = useRef<HTMLInputElement>(null)
  const [mode, setMode] = useState<'upload' | 'url'>('upload')
  const [uploading, setUploading] = useState(false)
  const [uploaded, setUploaded] = useState<{ url: string; previewUrl?: string } | null>(null)

  const reportError = (message: string) => {
    toast.error(message, '图片上传失败')
    onError?.(message)
  }

  const uploadFile = async (file: File) => {
    if (!file.type.startsWith('image/')) {
      reportError(t('common.imageTypeUnsupported'))
      return
    }
    setUploading(true)
    onUploadingChange?.(true)
    try {
      const result = await uploadProjectImage(accessToken, file, uploadSubDir)
      const url = uploadOnly ? result.path : result.url
      setUploaded({ url, previewUrl: result.previewUrl })
      onChange(url)
    } catch (requestError) {
      reportError(requestError instanceof Error ? requestError.message : String(requestError))
    } finally {
      setUploading(false)
      onUploadingChange?.(false)
    }
  }

  const handleFileChange = (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return
    void uploadFile(file)
  }

  const handleDrop = (event: DragEvent<HTMLButtonElement>) => {
    event.preventDefault()
    if (uploading) return
    const file = event.dataTransfer.files?.[0]
    if (!file) return
    void uploadFile(file)
  }

  const clearImage = () => {
    onChange('')
    if (fileRef.current) fileRef.current.value = ''
  }

  const commitUrl = (rawValue: string) => {
    const nextValue = rawValue.trim()
    if (nextValue !== value) onChange(nextValue)
  }

  const modeToggle = !uploadOnly && (
    <div
      role="group"
      aria-label={t('common.imageInputMode')}
      className="inline-flex gap-1 rounded-lg border border-white/[0.08] bg-[#0b0b0d] p-0.5"
    >
      <button
        type="button"
        onClick={() => setMode('upload')}
        className={cn(
          'inline-flex cursor-pointer items-center gap-1 rounded-md px-2 text-xs font-medium transition-colors',
          compact ? 'h-6 text-[11px]' : 'h-7 px-2.5',
          mode === 'upload' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
        )}
      >
        <Upload size={11} />
        <span>{t('common.upload')}</span>
      </button>
      <button
        type="button"
        onClick={() => setMode('url')}
        className={cn(
          'inline-flex cursor-pointer items-center gap-1 rounded-md px-2 text-xs font-medium transition-colors',
          compact ? 'h-6 text-[11px]' : 'h-7 px-2.5',
          mode === 'url' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
        )}
      >
        <Link size={11} />
        <span>{t('common.link')}</span>
      </button>
    </div>
  )

  return (
    <div className={compact ? 'space-y-1.5' : 'space-y-2.5'}>
      {label ? (
        <div className="flex items-center justify-between gap-2">
          {label}
          {modeToggle}
        </div>
      ) : (
        modeToggle
      )}

      {value ? (
        <div
          className={cn(
            'relative grid w-full place-items-center overflow-hidden rounded-xl border border-white/[0.1] bg-[#0c0c0e]',
            compact ? 'h-28' : 'h-36',
            previewClassName,
          )}
        >
          <MediaImage
            src={(uploaded?.url === value ? uploaded.previewUrl : previewUrl) || value}
            showErrorText
            className={cn('absolute inset-0 h-full w-full', uploadOnly ? 'object-contain' : 'object-cover')}
          />
          <button
            type="button"
            aria-label={t('common.clearImage')}
            onClick={clearImage}
            className="absolute right-2 top-2 z-10 inline-flex h-7 w-7 cursor-pointer items-center justify-center rounded-full border border-white/15 bg-black/70 text-zinc-100 backdrop-blur-sm transition-colors hover:bg-black"
          >
            <X size={13} />
          </button>
        </div>
      ) : mode === 'upload' ? (
        <button
          type="button"
          disabled={uploading}
          onClick={() => fileRef.current?.click()}
          onDragOver={(event) => event.preventDefault()}
          onDrop={handleDrop}
          className={cn(
            'flex w-full cursor-pointer flex-col items-center justify-center gap-1.5 rounded-xl border border-dashed border-white/[0.15] bg-[#141418] text-xs text-zinc-400 transition-colors hover:border-white/[0.28] hover:text-zinc-100 disabled:cursor-wait disabled:opacity-60',
            compact ? 'h-28' : 'h-32',
            previewClassName,
          )}
        >
          {uploading ? <LoaderCircle className="h-5 w-5 animate-spin" /> : <ImagePlus size={19} />}
          <span>{t(uploading ? 'common.uploading' : 'common.dropImage')}</span>
        </button>
      ) : (
        <div
          className={cn(
            'flex w-full flex-col items-center justify-center gap-1 rounded-xl border border-dashed border-white/[0.1] bg-[#131316] text-xs text-zinc-500',
            compact ? 'h-20' : 'h-24',
          )}
        >
          <Images size={18} />
          <span>{t('common.noImage')}</span>
        </div>
      )}

      <input
        ref={fileRef}
        hidden
        type="file"
        accept="image/png,image/jpeg,image/webp,image/gif"
        onChange={handleFileChange}
      />

      {mode === 'url' && (
        <Input
          key={value || 'empty-url'}
          defaultValue={value}
          maxLength={maxLength}
          onBlur={(event) => commitUrl(event.currentTarget.value)}
          onKeyDown={(event) => {
            if (event.key === 'Enter') {
              event.preventDefault()
              commitUrl(event.currentTarget.value)
              event.currentTarget.blur()
            }
          }}
          placeholder={placeholder ?? t('common.imageUrlPlaceholder')}
          className={compact ? 'h-8 text-xs' : undefined}
        />
      )}
    </div>
  )
}
