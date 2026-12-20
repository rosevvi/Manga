import { useEffect, useMemo, useRef, useState } from 'react'
import {
  ArrowDown,
  ArrowLeftRight,
  ArrowUp,
  Check,
  Film,
  Image as ImageIcon,
  Images,
  Link2,
  LoaderCircle,
  Music,
  Upload,
  X,
} from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { listChapterAssets } from '@/api/projectAssetApi'
import { uploadProjectAudio, uploadProjectImage } from '@/api/projectApi'
import {
  VIDEO_GENERATION_MODE,
  VIDEO_MEDIA_LIMITS,
  VIDEO_MODE_OPTIONS,
  type VideoGenerationMode,
} from '@/constants/generation'
import { Button } from '@/components/ui/button'
import { Dialog, DialogDescription, DialogTitle, DrawerContent } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { queryClient, queryKeys } from '@/lib/queryClient'
import { cn } from '@/lib/utils'
import {
  formatMediaLabel,
  isValidExternalMediaUrl,
  type VideoMediaItem,
  type VideoMediaSelection,
} from './videoMediaReferences'

interface VideoMediaReferencesFieldProps {
  accessToken: string
  projectId: number | string
  chapterId?: number | string | null
  selectedShot?: any
  maxImages: number
  vectron: boolean
  value: VideoMediaSelection
  disabled?: boolean
  onChange: (next: VideoMediaSelection) => void
}

type AssetPickerTarget = 'first' | 'last' | 'reference' | null
type UrlInputTarget = 'first' | 'last' | 'referenceImage' | 'referenceAudio' | null

interface AssetVisualChoice {
  id: number
  assetId: number
  assetKind: string
  assetName: string
  visualLabel: string
  url: string
}

interface AssetVisualGroup {
  assetId: number
  assetKind: string
  assetName: string
  visuals: AssetVisualChoice[]
}

const ASSET_KIND_TABS = [
  { value: 'ALL', label: '全部' },
  { value: 'CHARACTER', label: '角色' },
  { value: 'SCENE', label: '场景' },
  { value: 'PROP', label: '道具' },
] as const

const ASSET_KIND_LABEL: Record<string, string> = {
  CHARACTER: '角色',
  SCENE: '场景',
  PROP: '道具',
}

const IMAGE_ACCEPT = 'image/jpeg,image/png,image/webp,image/gif'
const AUDIO_ACCEPT = '.mp3,.wav,.m4a,.aac,.ogg,.webm,audio/*'

/** 视频生成的模式切换、首尾帧、普通参考图（<Picture N>）与参考音频（<Audio N>）选择区。 */
export default function VideoMediaReferencesField({
  accessToken,
  projectId,
  chapterId,
  selectedShot,
  maxImages,
  vectron,
  value,
  disabled = false,
  onChange,
}: VideoMediaReferencesFieldProps) {
  const [assetPickerTarget, setAssetPickerTarget] = useState<AssetPickerTarget>(null)
  const [assetKindFilter, setAssetKindFilter] = useState<string>('ALL')
  const [urlInputTarget, setUrlInputTarget] = useState<UrlInputTarget>(null)
  const [urlDraft, setUrlDraft] = useState('')
  const [uploadingSlot, setUploadingSlot] = useState<string | null>(null)
  const [localError, setLocalError] = useState('')
  const [chapterAssets, setChapterAssets] = useState<any[] | null>(null)
  const [loadingAssets, setLoadingAssets] = useState(false)

  const firstInputRef = useRef<HTMLInputElement>(null)
  const lastInputRef = useRef<HTMLInputElement>(null)
  const refImagesInputRef = useRef<HTMLInputElement>(null)
  const refAudiosInputRef = useRef<HTMLInputElement>(null)

  const maxAudios = VIDEO_MEDIA_LIMITS.maxAudios

  const shotImageItem = useMemo<VideoMediaItem | null>(() => {
    const rawUrl = selectedShot?.imageUrl?.trim()
    if (!rawUrl) return null
    const preview = selectedShot?.imagePreviewUrl?.trim() || rawUrl
    return {
      value: rawUrl,
      previewUrl: preview,
      label: selectedShot?.title ? `当前镜头 · ${selectedShot.title}` : '当前镜头图',
    }
  }, [selectedShot?.imageUrl, selectedShot?.imagePreviewUrl, selectedShot?.title])

  useEffect(() => {
    setAssetPickerTarget(null)
    setUrlInputTarget(null)
    setUrlDraft('')
    setLocalError('')
  }, [value.mode, selectedShot?.id])

  useEffect(() => {
    if (!assetPickerTarget || !chapterId) return
    const cached = queryClient.getQueryData<any[]>(queryKeys.projects.chapterAssets(projectId, chapterId))
    if (cached) {
      setChapterAssets(cached)
      return
    }
    let active = true
    setLoadingAssets(true)
    queryClient
      .fetchQuery({
        queryKey: queryKeys.projects.chapterAssets(projectId, chapterId),
        queryFn: () => listChapterAssets(accessToken, projectId, chapterId),
      })
      .then((items) => {
        if (active) setChapterAssets(Array.isArray(items) ? items : [])
      })
      .catch((failure: Error) => {
        if (active) setLocalError(failure.message || '加载章节资产失败')
      })
      .finally(() => {
        if (active) setLoadingAssets(false)
      })
    return () => { active = false }
  }, [accessToken, assetPickerTarget, chapterId, projectId])

  const assetChoices = useMemo<AssetVisualChoice[]>(() => {
    if (!chapterAssets) return []
    const choices: AssetVisualChoice[] = []
    for (const asset of chapterAssets) {
      const assetName = asset.fields?.displayName || asset.displayName || '未命名资产'
      const assetKind = asset.assetKind || 'CHARACTER'
      for (const visual of asset.visuals || []) {
        if (visual?.previewUrl) {
          choices.push({
            id: visual.id,
            assetId: asset.id,
            assetKind,
            assetName,
            visualLabel: visual.displayName || visual.visualKind || '设定图',
            url: visual.previewUrl,
          })
        }
      }
    }
    return choices
  }, [chapterAssets])

  const filteredAssetGroups = useMemo<AssetVisualGroup[]>(() => {
    const groups = new Map<number, AssetVisualGroup>()
    for (const choice of assetChoices) {
      if (assetKindFilter !== 'ALL' && choice.assetKind !== assetKindFilter) continue
      const existing = groups.get(choice.assetId)
      if (existing) {
        existing.visuals.push(choice)
      } else {
        groups.set(choice.assetId, {
          assetId: choice.assetId,
          assetKind: choice.assetKind,
          assetName: choice.assetName,
          visuals: [choice],
        })
      }
    }
    return [...groups.values()]
  }, [assetChoices, assetKindFilter])

  const assetKindCounts = useMemo<Record<string, number>>(() => {
    const counts: Record<string, number> = { ALL: assetChoices.length, CHARACTER: 0, SCENE: 0, PROP: 0 }
    for (const choice of assetChoices) {
      if (choice.assetKind in counts) counts[choice.assetKind] += 1
    }
    return counts
  }, [assetChoices])

  const switchMode = (mode: VideoGenerationMode) => {
    if (mode === value.mode) return
    setLocalError('')
    onChange({ ...value, mode })
  }

  const setKeyframeSlot = (slot: 'first' | 'last', item: VideoMediaItem | null) => {
    setLocalError('')
    onChange(slot === 'first' ? { ...value, firstFrame: item } : { ...value, lastFrame: item })
  }

  const swapKeyframes = () => {
    setLocalError('')
    onChange({ ...value, firstFrame: value.lastFrame, lastFrame: value.firstFrame })
  }

  const appendReferenceImage = (item: VideoMediaItem) => {
    setLocalError('')
    if (value.referenceImages.some((existing) => existing.value === item.value)) {
      return
    }
    if (value.referenceImages.length >= maxImages) {
      setLocalError(`当前模型最多支持 ${maxImages} 张参考图。`)
      return
    }
    onChange({ ...value, referenceImages: [...value.referenceImages, item] })
  }

  const toggleReferenceImage = (item: VideoMediaItem) => {
    setLocalError('')
    const exists = value.referenceImages.some((existing) => existing.value === item.value)
    if (exists) {
      onChange({
        ...value,
        referenceImages: value.referenceImages.filter((existing) => existing.value !== item.value),
      })
      return
    }
    appendReferenceImage(item)
  }

  const moveReferenceImage = (index: number, delta: -1 | 1) => {
    const nextIndex = index + delta
    if (nextIndex < 0 || nextIndex >= value.referenceImages.length) return
    const next = [...value.referenceImages]
    const [moved] = next.splice(index, 1)
    next.splice(nextIndex, 0, moved)
    onChange({ ...value, referenceImages: next })
  }

  const removeReferenceImage = (index: number) => {
    onChange({
      ...value,
      referenceImages: value.referenceImages.filter((_, idx) => idx !== index),
    })
  }

  const appendReferenceAudio = (item: VideoMediaItem) => {
    setLocalError('')
    if (value.referenceAudios.length >= maxAudios) {
      setLocalError(`最多支持 ${maxAudios} 段参考音频。`)
      return
    }
    onChange({ ...value, referenceAudios: [...value.referenceAudios, item] })
  }

  const removeReferenceAudio = (index: number) => {
    onChange({
      ...value,
      referenceAudios: value.referenceAudios.filter((_, idx) => idx !== index),
    })
  }

  const handleImageUpload = async (files: FileList | null, target: 'first' | 'last' | 'reference') => {
    if (!files || files.length === 0) return
    setLocalError('')
    setUploadingSlot(target)
    try {
      if (target === 'first' || target === 'last') {
        const file = files[0]
        const uploaded = await uploadProjectImage(accessToken, file, 'video-keyframes')
        const item: VideoMediaItem = {
          value: uploaded.path || uploaded.url,
          previewUrl: uploaded.previewUrl || uploaded.url || uploaded.path,
          label: uploaded.originalFilename || file.name,
        }
        setKeyframeSlot(target, item)
      } else {
        const remaining = maxImages - value.referenceImages.length
        if (remaining <= 0) {
          setLocalError(`当前模型最多支持 ${maxImages} 张参考图。`)
          return
        }
        const selectedFiles = Array.from(files).slice(0, remaining)
        const uploadedItems: VideoMediaItem[] = []
        for (const file of selectedFiles) {
          const uploaded = await uploadProjectImage(accessToken, file, 'video-refs')
          uploadedItems.push({
            value: uploaded.path || uploaded.url,
            previewUrl: uploaded.previewUrl || uploaded.url || uploaded.path,
            label: uploaded.originalFilename || file.name,
          })
        }
        const existingValues = new Set(value.referenceImages.map((item) => item.value))
        const merged = [
          ...value.referenceImages,
          ...uploadedItems.filter((item) => !existingValues.has(item.value)),
        ].slice(0, maxImages)
        onChange({ ...value, referenceImages: merged })
        if (files.length > remaining) {
          setLocalError(`已按上限（${maxImages} 张）添加前 ${remaining} 张参考图。`)
        }
      }
    } catch (failure) {
      setLocalError(failure instanceof Error ? failure.message : '图片上传失败')
    } finally {
      setUploadingSlot(null)
    }
  }

  const handleAudioUpload = async (files: FileList | null) => {
    if (!files || files.length === 0) return
    setLocalError('')
    const remaining = maxAudios - value.referenceAudios.length
    if (remaining <= 0) {
      setLocalError(`最多支持 ${maxAudios} 段参考音频。`)
      return
    }
    setUploadingSlot('audio')
    try {
      const selectedFiles = Array.from(files).slice(0, remaining)
      const uploadedItems: VideoMediaItem[] = []
      for (const file of selectedFiles) {
        const uploaded = await uploadProjectAudio(accessToken, file, 'video-audios')
        uploadedItems.push({
          value: uploaded.path || uploaded.url,
          previewUrl: uploaded.previewUrl || uploaded.url || uploaded.path,
          label: uploaded.originalFilename || file.name,
        })
      }
      onChange({
        ...value,
        referenceAudios: [...value.referenceAudios, ...uploadedItems].slice(0, maxAudios),
      })
      if (files.length > remaining) {
        setLocalError(`已按上限（${maxAudios} 段）添加前 ${remaining} 段参考音频。`)
      }
    } catch (failure) {
      setLocalError(failure instanceof Error ? failure.message : '音频上传失败')
    } finally {
      setUploadingSlot(null)
    }
  }

  const commitUrlDraft = () => {
    if (!urlInputTarget) return
    const trimmed = urlDraft.trim()
    if (!isValidExternalMediaUrl(trimmed)) {
      setLocalError('请输入有效的 HTTP/HTTPS 公网素材链接（不含锚点或账号凭据）。')
      return
    }
    const item: VideoMediaItem = {
      value: trimmed,
      previewUrl: trimmed,
      label: formatMediaLabel(trimmed, urlInputTarget === 'referenceAudio' ? '外部音频' : '外部图片'),
    }
    if (urlInputTarget === 'first' || urlInputTarget === 'last') {
      setKeyframeSlot(urlInputTarget, item)
    } else if (urlInputTarget === 'referenceImage') {
      appendReferenceImage(item)
    } else {
      appendReferenceAudio(item)
    }
    setUrlDraft('')
    setUrlInputTarget(null)
  }

  const busyUploading = uploadingSlot !== null

  return (
    <div className="space-y-2.5">
      {/* 模式切换 */}
      <div className="space-y-1.5">
        <Label>生成模式</Label>
        <div
          role="group"
          aria-label="视频生成模式"
          className="grid grid-cols-3 gap-1 rounded-lg border border-white/[0.08] bg-[#0b0b0e] p-1"
        >
          {VIDEO_MODE_OPTIONS.map((option) => {
            const active = value.mode === option.value
            return (
              <button
                key={option.value}
                type="button"
                disabled={disabled || busyUploading}
                aria-pressed={active}
                onClick={() => switchMode(option.value)}
                className={cn(
                  'h-7 cursor-pointer rounded-md text-[11px] font-medium transition-colors',
                  active
                    ? 'bg-white text-zinc-950 shadow-xs'
                    : 'text-zinc-400 hover:text-zinc-100',
                  (disabled || busyUploading) && 'cursor-not-allowed opacity-60',
                )}
              >
                {option.label}
              </button>
            )
          })}
        </div>
      </div>

      {/* 首尾帧模式 */}
      {value.mode === VIDEO_GENERATION_MODE.KEYFRAME && (
        <div className="space-y-2 rounded-lg border border-white/[0.07] bg-[#101014] p-2.5">
          <div className="flex items-center justify-between gap-2">
            <span className="text-[11px] font-medium text-zinc-300">首尾帧控制（支持仅首帧、仅尾帧或双帧）</span>
            {(value.firstFrame || value.lastFrame) && (
              <button
                type="button"
                disabled={disabled || busyUploading}
                onClick={swapKeyframes}
                className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-white/[0.08] px-1.5 py-0.5 text-[10px] text-zinc-300 hover:border-white/[0.18] hover:text-white"
              >
                <ArrowLeftRight size={11} />
                <span>互换</span>
              </button>
            )}
          </div>

          <input
            ref={firstInputRef}
            type="file"
            accept={vectron ? 'image/jpeg,image/png' : IMAGE_ACCEPT}
            className="hidden"
            onChange={(event) => {
              void handleImageUpload(event.target.files, 'first')
              event.target.value = ''
            }}
          />
          <input
            ref={lastInputRef}
            type="file"
            accept={vectron ? 'image/jpeg,image/png' : IMAGE_ACCEPT}
            className="hidden"
            onChange={(event) => {
              void handleImageUpload(event.target.files, 'last')
              event.target.value = ''
            }}
          />

          <div className="grid grid-cols-2 gap-2">
            {([
              ['first', '首帧图', value.firstFrame, firstInputRef],
              ['last', '尾帧图', value.lastFrame, lastInputRef],
            ] as const).map(([slot, title, item, inputRef]) => (
              <div
                key={slot}
                className="flex flex-col gap-1.5 rounded-lg border border-white/[0.07] bg-[#16161b] p-2"
              >
                <div className="flex items-center justify-between gap-1">
                  <span className="text-[11px] font-medium text-zinc-200">{title}</span>
                  {item && (
                    <button
                      type="button"
                      aria-label={`移除${title}`}
                      disabled={disabled || busyUploading}
                      onClick={() => setKeyframeSlot(slot, null)}
                      className="cursor-pointer rounded p-0.5 text-zinc-500 hover:bg-white/[0.08] hover:text-zinc-200"
                    >
                      <X size={12} />
                    </button>
                  )}
                </div>

                {item ? (
                  <div className="space-y-1">
                    <div className="overflow-hidden rounded-md border border-white/[0.08] bg-black/40">
                      <img
                        src={resolveMediaUrl(item.previewUrl)}
                        alt={title}
                        className="aspect-video w-full object-cover"
                      />
                    </div>
                    <p className="truncate text-[10px] text-zinc-400" title={item.label}>{item.label}</p>
                  </div>
                ) : (
                  <div className="flex aspect-video items-center justify-center rounded-md border border-dashed border-white/[0.1] bg-[#0d0d11] text-[10px] text-zinc-500">
                    {uploadingSlot === slot ? (
                      <span className="inline-flex items-center gap-1">
                        <LoaderCircle size={12} className="animate-spin" />
                        上传中…
                      </span>
                    ) : '未选择'}
                  </div>
                )}

                <div className="flex flex-wrap gap-1">
                  {shotImageItem && (
                    <button
                      type="button"
                      disabled={disabled || busyUploading}
                      onClick={() => setKeyframeSlot(slot, shotImageItem)}
                      className="inline-flex cursor-pointer items-center gap-1 rounded border border-white/[0.08] bg-white/[0.04] px-1.5 py-0.5 text-[10px] text-zinc-200 hover:bg-white/[0.1]"
                    >
                      <Film size={10} />
                      <span>镜头图</span>
                    </button>
                  )}
                  {chapterId != null && (
                    <button
                      type="button"
                      disabled={disabled || busyUploading}
                      onClick={() => setAssetPickerTarget((cur) => (cur === slot ? null : slot))}
                      className={cn(
                        'inline-flex cursor-pointer items-center gap-1 rounded border px-1.5 py-0.5 text-[10px]',
                        assetPickerTarget === slot
                          ? 'border-white/30 bg-white/15 text-white'
                          : 'border-white/[0.08] bg-white/[0.04] text-zinc-200 hover:bg-white/[0.1]',
                      )}
                    >
                      <Images size={10} />
                      <span>资产</span>
                    </button>
                  )}
                  <button
                    type="button"
                    disabled={disabled || busyUploading}
                    onClick={() => inputRef.current?.click()}
                    className="inline-flex cursor-pointer items-center gap-1 rounded border border-white/[0.08] bg-white/[0.04] px-1.5 py-0.5 text-[10px] text-zinc-200 hover:bg-white/[0.1]"
                  >
                    <Upload size={10} />
                    <span>上传</span>
                  </button>
                  {!vectron && <button
                    type="button"
                    disabled={disabled || busyUploading}
                    onClick={() => {
                      setUrlDraft('')
                      setUrlInputTarget((cur) => (cur === slot ? null : slot))
                    }}
                    className={cn(
                      'inline-flex cursor-pointer items-center gap-1 rounded border px-1.5 py-0.5 text-[10px]',
                      urlInputTarget === slot
                        ? 'border-white/30 bg-white/15 text-white'
                        : 'border-white/[0.08] bg-white/[0.04] text-zinc-200 hover:bg-white/[0.1]',
                    )}
                  >
                    <Link2 size={10} />
                    <span>链接</span>
                  </button>}
                </div>
              </div>
            ))}
          </div>

          {!vectron && (urlInputTarget === 'first' || urlInputTarget === 'last') && (
            <div className="flex items-center gap-1.5 pt-1">
              <Input
                type="url"
                value={urlDraft}
                onChange={(event) => setUrlDraft(event.target.value)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter') {
                    event.preventDefault()
                    commitUrlDraft()
                  }
                }}
                placeholder={urlInputTarget === 'first' ? '粘贴首帧图片 https:// 链接' : '粘贴尾帧图片 https:// 链接'}
                className="h-7 text-[11px]"
              />
              <Button type="button" size="sm" className="h-7 px-2 text-[11px]" onClick={commitUrlDraft}>
                添加
              </Button>
            </div>
          )}
        </div>
      )}

      {/* 普通参考图 + 参考音频模式 */}
      {value.mode === VIDEO_GENERATION_MODE.REFERENCE && (
        <div className="space-y-2.5 rounded-lg border border-white/[0.07] bg-[#101014] p-2.5">
          {/* 普通参考图 */}
          <div className="space-y-2">
            <div className="flex items-center justify-between gap-2">
              <span className="inline-flex items-center gap-1 text-[11px] font-medium text-zinc-200">
                <ImageIcon size={12} className="text-zinc-400" />
                <span>普通参考图</span>
              </span>
              <span className="text-[10px] tabular-nums text-zinc-400">
                {value.referenceImages.length} / {maxImages}
              </span>
            </div>

            <input
              ref={refImagesInputRef}
              type="file"
              multiple
              accept={vectron ? 'image/jpeg,image/png' : IMAGE_ACCEPT}
              className="hidden"
              onChange={(event) => {
                void handleImageUpload(event.target.files, 'reference')
                event.target.value = ''
              }}
            />

            <div className="flex flex-wrap gap-1.5">
              {shotImageItem && (
                <button
                  type="button"
                  disabled={disabled || busyUploading || value.referenceImages.length >= maxImages}
                  onClick={() => appendReferenceImage(shotImageItem)}
                  className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-white/[0.08] bg-white/[0.04] px-2 py-1 text-[10px] text-zinc-200 hover:bg-white/[0.1] disabled:cursor-not-allowed disabled:opacity-45"
                >
                  <Film size={11} />
                  <span>当前镜头图</span>
                </button>
              )}
              {chapterId != null && (
                <button
                  type="button"
                  disabled={disabled || busyUploading}
                  onClick={() => setAssetPickerTarget((cur) => (cur === 'reference' ? null : 'reference'))}
                  className={cn(
                    'inline-flex cursor-pointer items-center gap-1 rounded-md border px-2 py-1 text-[10px]',
                    assetPickerTarget === 'reference'
                      ? 'border-white/30 bg-white/15 text-white'
                      : 'border-white/[0.08] bg-white/[0.04] text-zinc-200 hover:bg-white/[0.1]',
                  )}
                >
                  <Images size={11} />
                  <span>章节资产</span>
                </button>
              )}
              <button
                type="button"
                disabled={disabled || busyUploading || value.referenceImages.length >= maxImages}
                onClick={() => refImagesInputRef.current?.click()}
                className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-white/[0.08] bg-white/[0.04] px-2 py-1 text-[10px] text-zinc-200 hover:bg-white/[0.1] disabled:cursor-not-allowed disabled:opacity-45"
              >
                {uploadingSlot === 'reference'
                  ? <LoaderCircle size={11} className="animate-spin" />
                  : <Upload size={11} />}
                <span>上传图片</span>
              </button>
              {!vectron && <button
                type="button"
                disabled={disabled || busyUploading || value.referenceImages.length >= maxImages}
                onClick={() => {
                  setUrlDraft('')
                  setUrlInputTarget((cur) => (cur === 'referenceImage' ? null : 'referenceImage'))
                }}
                className={cn(
                  'inline-flex cursor-pointer items-center gap-1 rounded-md border px-2 py-1 text-[10px] disabled:cursor-not-allowed disabled:opacity-45',
                  urlInputTarget === 'referenceImage'
                    ? 'border-white/30 bg-white/15 text-white'
                    : 'border-white/[0.08] bg-white/[0.04] text-zinc-200 hover:bg-white/[0.1]',
                )}
              >
                <Link2 size={11} />
                <span>图片链接</span>
              </button>}
            </div>

            {!vectron && urlInputTarget === 'referenceImage' && (
              <div className="flex items-center gap-1.5">
                <Input
                  type="url"
                  value={urlDraft}
                  onChange={(event) => setUrlDraft(event.target.value)}
                  onKeyDown={(event) => {
                    if (event.key === 'Enter') {
                      event.preventDefault()
                      commitUrlDraft()
                    }
                  }}
                  placeholder="粘贴参考图 https:// 链接"
                  className="h-7 text-[11px]"
                />
                <Button type="button" size="sm" className="h-7 px-2 text-[11px]" onClick={commitUrlDraft}>
                  添加
                </Button>
              </div>
            )}

            {value.referenceImages.length > 0 && (
              <ul className="space-y-1.5">
                {value.referenceImages.map((item, index) => (
                  <li
                    key={`${item.value}-${index}`}
                    className="flex items-center gap-2 rounded-lg border border-white/[0.07] bg-[#16161b] p-1.5"
                  >
                    <img
                      src={resolveMediaUrl(item.previewUrl)}
                      alt={`参考图 ${index + 1}`}
                      className="h-9 w-12 shrink-0 rounded object-cover"
                    />
                    <div className="min-w-0 flex-1">
                      <span className="inline-block rounded bg-white/[0.08] px-1.5 py-0.5 font-mono text-[10px] text-zinc-200">
                        {`<Picture ${index + 1}>`}
                      </span>
                      <p className="mt-0.5 truncate text-[10px] text-zinc-400" title={item.label}>{item.label}</p>
                    </div>
                    <div className="flex shrink-0 items-center gap-0.5">
                      <button
                        type="button"
                        aria-label="上移参考图"
                        disabled={disabled || index === 0}
                        onClick={() => moveReferenceImage(index, -1)}
                        className="cursor-pointer rounded p-1 text-zinc-400 hover:bg-white/[0.08] hover:text-white disabled:opacity-30"
                      >
                        <ArrowUp size={11} />
                      </button>
                      <button
                        type="button"
                        aria-label="下移参考图"
                        disabled={disabled || index === value.referenceImages.length - 1}
                        onClick={() => moveReferenceImage(index, 1)}
                        className="cursor-pointer rounded p-1 text-zinc-400 hover:bg-white/[0.08] hover:text-white disabled:opacity-30"
                      >
                        <ArrowDown size={11} />
                      </button>
                      <button
                        type="button"
                        aria-label="移除参考图"
                        disabled={disabled}
                        onClick={() => removeReferenceImage(index)}
                        className="cursor-pointer rounded p-1 text-zinc-500 hover:bg-white/[0.08] hover:text-red-300"
                      >
                        <X size={12} />
                      </button>
                    </div>
                  </li>
                ))}
              </ul>
            )}

            <p className="text-[10px] text-zinc-500">
              在提示词中输入 <code className="text-zinc-300">@</code> 可快速关联（如 <code className="text-zinc-300">@Picture1</code> / <code className="text-zinc-300">@图1</code>），提交时自动编译为 <code className="text-zinc-300">{'<Picture 1>'}</code>。
            </p>
          </div>

          <div className="h-px bg-white/[0.07]" />

          {/* 参考音频 */}
          <div className="space-y-2">
            <div className="flex items-center justify-between gap-2">
              <span className="inline-flex items-center gap-1 text-[11px] font-medium text-zinc-200">
                <Music size={12} className="text-zinc-400" />
                <span>参考音频</span>
              </span>
              <span className="text-[10px] tabular-nums text-zinc-400">
                {value.referenceAudios.length} / {maxAudios}
              </span>
            </div>

            <input
              ref={refAudiosInputRef}
              type="file"
              multiple
              accept={vectron ? '.mp3,.wav' : AUDIO_ACCEPT}
              className="hidden"
              onChange={(event) => {
                void handleAudioUpload(event.target.files)
                event.target.value = ''
              }}
            />

            <div className="flex flex-wrap gap-1.5">
              <button
                type="button"
                disabled={disabled || busyUploading || value.referenceAudios.length >= maxAudios}
                onClick={() => refAudiosInputRef.current?.click()}
                className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-white/[0.08] bg-white/[0.04] px-2 py-1 text-[10px] text-zinc-200 hover:bg-white/[0.1] disabled:cursor-not-allowed disabled:opacity-45"
              >
                {uploadingSlot === 'audio'
                  ? <LoaderCircle size={11} className="animate-spin" />
                  : <Upload size={11} />}
                <span>上传音频</span>
              </button>
              {!vectron && <button
                type="button"
                disabled={disabled || busyUploading || value.referenceAudios.length >= maxAudios}
                onClick={() => {
                  setUrlDraft('')
                  setUrlInputTarget((cur) => (cur === 'referenceAudio' ? null : 'referenceAudio'))
                }}
                className={cn(
                  'inline-flex cursor-pointer items-center gap-1 rounded-md border px-2 py-1 text-[10px] disabled:cursor-not-allowed disabled:opacity-45',
                  urlInputTarget === 'referenceAudio'
                    ? 'border-white/30 bg-white/15 text-white'
                    : 'border-white/[0.08] bg-white/[0.04] text-zinc-200 hover:bg-white/[0.1]',
                )}
              >
                <Link2 size={11} />
                <span>音频链接</span>
              </button>}
            </div>

            {!vectron && urlInputTarget === 'referenceAudio' && (
              <div className="flex items-center gap-1.5">
                <Input
                  type="url"
                  value={urlDraft}
                  onChange={(event) => setUrlDraft(event.target.value)}
                  onKeyDown={(event) => {
                    if (event.key === 'Enter') {
                      event.preventDefault()
                      commitUrlDraft()
                    }
                  }}
                  placeholder="粘贴参考音频 https:// 链接（MP3/WAV/M4A）"
                  className="h-7 text-[11px]"
                />
                <Button type="button" size="sm" className="h-7 px-2 text-[11px]" onClick={commitUrlDraft}>
                  添加
                </Button>
              </div>
            )}

            {value.referenceAudios.length > 0 && (
              <ul className="space-y-1.5">
                {value.referenceAudios.map((item, index) => (
                  <li
                    key={`${item.value}-${index}`}
                    className="space-y-1.5 rounded-lg border border-white/[0.07] bg-[#16161b] p-2"
                  >
                    <div className="flex items-center gap-1.5">
                      <span className="shrink-0 rounded bg-white/[0.08] px-1.5 py-0.5 font-mono text-[10px] text-zinc-200">
                        {`<Audio ${index + 1}>`}
                      </span>
                      <span className="min-w-0 flex-1 truncate text-[10px] text-zinc-300" title={item.label}>
                        {item.label}
                      </span>
                      <button
                        type="button"
                        aria-label="移除参考音频"
                        disabled={disabled}
                        onClick={() => removeReferenceAudio(index)}
                        className="shrink-0 cursor-pointer rounded p-0.5 text-zinc-500 hover:bg-white/[0.08] hover:text-red-300"
                      >
                        <X size={12} />
                      </button>
                    </div>
                    <audio
                      controls
                      preload="metadata"
                      src={resolveMediaUrl(item.previewUrl)}
                      className="h-7 w-full"
                    />
                  </li>
                ))}
              </ul>
            )}

            <p className="text-[10px] text-zinc-500">
              支持 {vectron ? 'MP3/WAV' : 'MP3/WAV/M4A/AAC/OGG'}（≤15MB），提示词中可输入 <code className="text-zinc-300">@Audio1</code> / <code className="text-zinc-300">@音频1</code>，提交时自动编译为 <code className="text-zinc-300">{'<Audio 1>'}</code>。
            </p>
          </div>
        </div>
      )}

      {/* 章节资产图片右侧滑出抽屉（首尾帧 / 普通参考图共用） */}
      <Dialog
        open={Boolean(assetPickerTarget && chapterId != null)}
        onOpenChange={(open) => {
          if (!open) setAssetPickerTarget(null)
        }}
      >
        <DrawerContent closeLabel="关闭章节资产选择" className="max-w-[540px] p-0">
          <header className="shrink-0 space-y-3 border-b border-white/[0.08] px-5 py-4 pr-12">
            <div>
              <DialogTitle className="text-[15px] font-semibold text-zinc-50">
                {assetPickerTarget === 'first'
                  ? '从章节资产选择首帧图'
                  : assetPickerTarget === 'last'
                    ? '从章节资产选择尾帧图'
                    : '从章节资产选择参考图'}
              </DialogTitle>
              <DialogDescription className="mt-1 text-xs text-zinc-400">
                {assetPickerTarget === 'reference'
                  ? `点击图片即可勾选或取消，提示词中可用 <Picture 1>、<Picture 2> 指代对应顺序（上限 ${maxImages} 张）。`
                  : '点击任意资产设定图或当前镜头图即可填入对应帧位。'}
              </DialogDescription>
            </div>

            <div role="tablist" aria-label="资产类型筛选" className="flex flex-wrap gap-1.5">
              {ASSET_KIND_TABS.map((tab) => {
                const active = assetKindFilter === tab.value
                return (
                  <button
                    key={tab.value}
                    type="button"
                    role="tab"
                    aria-selected={active}
                    onClick={() => setAssetKindFilter(tab.value)}
                    className={cn(
                      'inline-flex h-7 cursor-pointer items-center gap-1.5 rounded-lg border px-2.5 text-xs font-medium transition-colors',
                      active
                        ? 'border-white/30 bg-white text-zinc-950'
                        : 'border-white/[0.08] bg-white/[0.03] text-zinc-300 hover:border-white/[0.18] hover:text-white',
                    )}
                  >
                    <span>{tab.label}</span>
                    <span className={cn('text-[10px] tabular-nums', active ? 'text-zinc-700' : 'text-zinc-500')}>
                      {assetKindCounts[tab.value] ?? 0}
                    </span>
                  </button>
                )
              })}
            </div>
          </header>

          <div className="min-h-0 flex-1 space-y-5 overflow-y-auto px-5 py-4">
            {shotImageItem && (
              <section className="space-y-2">
                <h3 className="text-xs font-semibold text-zinc-300">当前镜头</h3>
                <div className="grid grid-cols-3 gap-2.5">
                  {(() => {
                    const refIndex = value.referenceImages.findIndex((item) => item.value === shotImageItem.value)
                    const selected = assetPickerTarget === 'first'
                      ? value.firstFrame?.value === shotImageItem.value
                      : assetPickerTarget === 'last'
                        ? value.lastFrame?.value === shotImageItem.value
                        : refIndex >= 0
                    const disableAdd = assetPickerTarget === 'reference'
                      && !selected
                      && value.referenceImages.length >= maxImages
                    return (
                      <button
                        type="button"
                        disabled={disableAdd}
                        onClick={() => {
                          if (assetPickerTarget === 'first' || assetPickerTarget === 'last') {
                            setKeyframeSlot(assetPickerTarget, shotImageItem)
                            setAssetPickerTarget(null)
                          } else {
                            toggleReferenceImage(shotImageItem)
                          }
                        }}
                        className={cn(
                          'group relative flex cursor-pointer flex-col gap-1.5 rounded-xl border p-1.5 text-left transition-all disabled:cursor-not-allowed disabled:opacity-45',
                          selected
                            ? 'border-white/70 bg-white/[0.09]'
                            : 'border-white/[0.08] bg-[#16161b] hover:border-white/[0.24]',
                        )}
                      >
                        <span className="relative block aspect-square w-full overflow-hidden rounded-lg bg-[#0b0b0e]">
                          <img
                            src={resolveMediaUrl(shotImageItem.previewUrl)}
                            alt={shotImageItem.label}
                            className="h-full w-full object-cover"
                          />
                          {selected && (
                            assetPickerTarget === 'reference' ? (
                              <span className="absolute right-1.5 top-1.5 rounded bg-white px-1.5 py-0.5 font-mono text-[10px] font-semibold text-zinc-950 shadow">
                                {`Picture ${refIndex + 1}`}
                              </span>
                            ) : (
                              <span className="absolute right-1.5 top-1.5 inline-flex h-5 w-5 items-center justify-center rounded-full bg-white text-zinc-950 shadow">
                                <Check size={11} aria-hidden="true" />
                              </span>
                            )
                          )}
                        </span>
                        <span className="truncate text-[11px] text-zinc-200" title={shotImageItem.label}>
                          {shotImageItem.label}
                        </span>
                      </button>
                    )
                  })()}
                </div>
              </section>
            )}

            {loadingAssets ? (
              <div className="flex items-center justify-center gap-2 py-12 text-xs text-zinc-400">
                <LoaderCircle size={16} className="animate-spin" />
                <span>正在加载章节资产图片…</span>
              </div>
            ) : filteredAssetGroups.length === 0 ? (
              <p className="py-10 text-center text-xs text-zinc-500">
                {assetChoices.length === 0
                  ? '当前章节还没有已生成的资产图片，可先在剧本页生成资产图，或直接上传本地图片 / 粘贴链接。'
                  : '该分类下暂无已生成的资产图片。'}
              </p>
            ) : (
              filteredAssetGroups.map((group) => (
                <section key={group.assetId} className="space-y-2">
                  <div className="flex items-center gap-2">
                    <h3 className="text-xs font-semibold text-zinc-200">{group.assetName}</h3>
                    <span className="rounded bg-white/[0.06] px-1.5 py-0.5 text-[10px] text-zinc-400">
                      {ASSET_KIND_LABEL[group.assetKind] ?? group.assetKind}
                    </span>
                  </div>
                  <div className="grid grid-cols-3 gap-2.5">
                    {group.visuals.map((choice) => {
                      const refIndex = value.referenceImages.findIndex((item) => item.value === choice.url)
                      const selected = assetPickerTarget === 'first'
                        ? value.firstFrame?.value === choice.url
                        : assetPickerTarget === 'last'
                          ? value.lastFrame?.value === choice.url
                          : refIndex >= 0
                      const disableAdd = assetPickerTarget === 'reference'
                        && !selected
                        && value.referenceImages.length >= maxImages
                      const item: VideoMediaItem = {
                        value: choice.url,
                        previewUrl: choice.url,
                        label: `${choice.assetName} · ${choice.visualLabel}`,
                      }
                      return (
                        <button
                          key={choice.id}
                          type="button"
                          disabled={disableAdd}
                          aria-pressed={selected}
                          onClick={() => {
                            if (assetPickerTarget === 'first' || assetPickerTarget === 'last') {
                              setKeyframeSlot(assetPickerTarget, item)
                              setAssetPickerTarget(null)
                            } else {
                              toggleReferenceImage(item)
                            }
                          }}
                          className={cn(
                            'group relative flex cursor-pointer flex-col gap-1.5 rounded-xl border p-1.5 text-left transition-all disabled:cursor-not-allowed disabled:opacity-45',
                            selected
                              ? 'border-white/70 bg-white/[0.09]'
                              : 'border-white/[0.08] bg-[#16161b] hover:border-white/[0.24]',
                          )}
                        >
                          <span className="relative block aspect-square w-full overflow-hidden rounded-lg bg-[#0b0b0e]">
                            <img
                              src={resolveMediaUrl(choice.url)}
                              alt={item.label}
                              className="h-full w-full object-cover"
                            />
                            {selected && (
                              assetPickerTarget === 'reference' ? (
                                <span className="absolute right-1.5 top-1.5 rounded bg-white px-1.5 py-0.5 font-mono text-[10px] font-semibold text-zinc-950 shadow">
                                  {`Picture ${refIndex + 1}`}
                                </span>
                              ) : (
                                <span className="absolute right-1.5 top-1.5 inline-flex h-5 w-5 items-center justify-center rounded-full bg-white text-zinc-950 shadow">
                                  <Check size={11} aria-hidden="true" />
                                </span>
                              )
                            )}
                          </span>
                          <span className="truncate text-[11px] text-zinc-200" title={item.label}>
                            {choice.visualLabel}
                          </span>
                        </button>
                      )
                    })}
                  </div>
                </section>
              ))
            )}
          </div>

          <footer className="flex shrink-0 items-center justify-between gap-2 border-t border-white/[0.08] bg-[#111113] px-5 py-3.5">
            <div className="flex items-center gap-3 text-xs text-zinc-400">
              {assetPickerTarget === 'reference' ? (
                <>
                  <span>已选 {value.referenceImages.length} / {maxImages} 张参考图</span>
                  {value.referenceImages.length > 0 && (
                    <button
                      type="button"
                      onClick={() => onChange({ ...value, referenceImages: [] })}
                      className="cursor-pointer text-zinc-400 underline-offset-2 hover:text-white hover:underline"
                    >
                      清空已选
                    </button>
                  )}
                </>
              ) : (
                <span>点击任意图片即选中</span>
              )}
            </div>
            <Button type="button" size="sm" onClick={() => setAssetPickerTarget(null)}>
              完成
            </Button>
          </footer>
        </DrawerContent>
      </Dialog>

      {localError && (
        <p role="alert" className="text-[11px] text-amber-300">{localError}</p>
      )}
    </div>
  )
}
