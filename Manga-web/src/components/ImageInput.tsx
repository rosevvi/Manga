import { useRef, useState, type ChangeEvent, type DragEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { ImagePlus, Images, Link, LoaderCircle, Upload, X } from 'lucide-react'
import { uploadProjectImage } from '@/api/projectApi'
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
  onError?: (message: string) => void
}

/** 图片输入组件，支持本地拖拽上传、点击上传、URL 手动填写和预览清除。 */
export default function ImageInput({
  accessToken,
  value,
  previewUrl,
  onChange,
  maxLength,
  uploadSubDir = 'images',
  placeholder,
  previewClassName = '',
  onError,
}: ImageInputProps) {
  const { t } = useTranslation()
  const fileRef = useRef<HTMLInputElement>(null)
  const [mode, setMode] = useState<'upload' | 'url'>('upload')
  const [uploading, setUploading] = useState(false)
  const [uploaded, setUploaded] = useState<{ url: string; previewUrl?: string } | null>(null)

  const uploadFile = async (file: File) => {
    if (!file.type.startsWith('image/')) {
      onError?.(t('common.imageTypeUnsupported'))
      return
    }
    setUploading(true)
    try {
      const result = await uploadProjectImage(accessToken, file, uploadSubDir)
      setUploaded(result)
      onChange(result.url)
    } catch (requestError) {
      onError?.(requestError instanceof Error ? requestError.message : String(requestError))
    } finally {
      setUploading(false)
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

  return (
    <div className="space-y-2.5">
      <div
        role="group"
        aria-label={t('common.imageInputMode')}
        className="inline-flex gap-1 rounded-lg border border-white/[0.08] bg-[#0b0b0d] p-0.5"
      >
        <button
          type="button"
          onClick={() => setMode('upload')}
          className={cn(
            'inline-flex h-7 cursor-pointer items-center gap-1.5 rounded-md px-2.5 text-xs font-medium transition-colors',
            mode === 'upload' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
          )}
        >
          <Upload size={12} />
          <span>{t('common.upload')}</span>
        </button>
        <button
          type="button"
          onClick={() => setMode('url')}
          className={cn(
            'inline-flex h-7 cursor-pointer items-center gap-1.5 rounded-md px-2.5 text-xs font-medium transition-colors',
            mode === 'url' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
          )}
        >
          <Link size={12} />
          <span>{t('common.link')}</span>
        </button>
      </div>

      {value ? (
        <div className={cn('relative grid h-36 w-full place-items-center overflow-hidden rounded-xl border border-white/[0.1] bg-[#0c0c0e]', previewClassName)}>
          <MediaImage src={(uploaded?.url === value ? uploaded.previewUrl : previewUrl) || value} showErrorText />
          <button
            type="button"
            aria-label={t('common.clearImage')}
            onClick={clearImage}
            className="absolute right-2 top-2 inline-flex h-7 w-7 cursor-pointer items-center justify-center rounded-full border border-white/15 bg-black/70 text-zinc-100 backdrop-blur-sm transition-colors hover:bg-black"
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
          className="flex h-32 w-full cursor-pointer flex-col items-center justify-center gap-2 rounded-xl border border-dashed border-white/[0.15] bg-[#141418] text-xs text-zinc-400 transition-colors hover:border-white/[0.28] hover:text-zinc-100 disabled:cursor-wait disabled:opacity-60"
        >
          {uploading ? <LoaderCircle className="h-5 w-5 animate-spin" /> : <ImagePlus size={20} />}
          <span>{t(uploading ? 'common.uploading' : 'common.dropImage')}</span>
        </button>
      ) : (
        <div className="flex h-24 w-full flex-col items-center justify-center gap-1.5 rounded-xl border border-dashed border-white/[0.1] bg-[#131316] text-xs text-zinc-500">
          <Images size={19} />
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
        />
      )}
    </div>
  )
}
