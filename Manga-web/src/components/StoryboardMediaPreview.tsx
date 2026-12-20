import { useEffect, useRef, useState } from 'react'
import { ChevronDown, Video } from 'lucide-react'
import type { PromptLanguage } from '@/api/promptDraftApi'
import { resolveMediaUrl } from '@/api/mediaUrl'
import GeneratedMediaPreview from './GeneratedMediaPreview'
import ImageGenerationPanel from './ImageGenerationPanel'
import type { VideoMediaSelection } from './videoMediaReferences'
import type { VideoDurationRecommendation } from './videoPromptHelpers'

interface StoryboardMediaPreviewProps {
  accessToken: string
  projectId: number | string
  chapterId?: number | string | null
  shot?: any
  loading: boolean
  prompt: string
  promptLanguage?: PromptLanguage
  promptTranslating?: boolean
  unsavedShot: boolean
  videoSettings: { seconds: number; aspectRatio: string }
  onVideoSettingsChange: (patch: Partial<{ seconds: number; aspectRatio: string }>) => void
  videoMedia?: VideoMediaSelection
  onVideoMediaChange?: (next: VideoMediaSelection) => void
  /** 当导演演出方案自动关联参考素材时递增，自动展开右侧视频面板以便立即查看已关联素材。 */
  autoExpandSignal?: number
  recommendedDuration?: VideoDurationRecommendation | null
  onReferenceLimitChange?: (maxImages: number) => void
}

/** 工作台与镜头条共用镜头响应中的视频，生成参数按需展开（保留 .storyboard-video-generation 契约）。 */
export default function StoryboardMediaPreview({
  accessToken,
  projectId,
  chapterId,
  shot,
  loading,
  prompt,
  promptLanguage,
  promptTranslating = false,
  unsavedShot,
  videoSettings,
  onVideoSettingsChange,
  videoMedia,
  onVideoMediaChange,
  autoExpandSignal = 0,
  recommendedDuration,
  onReferenceLimitChange,
}: StoryboardMediaPreviewProps) {
  const [generationOpened, setGenerationOpened] = useState(false)
  const [detailsOpen, setDetailsOpen] = useState(false)
  const detailsRef = useRef<HTMLDetailsElement>(null)
  const lastAutoExpandRef = useRef(autoExpandSignal)
  const preview = shot?.videoPreview

  useEffect(() => {
    if (autoExpandSignal > lastAutoExpandRef.current) {
      lastAutoExpandRef.current = autoExpandSignal
      setDetailsOpen(true)
      setGenerationOpened(true)
      if (detailsRef.current && !detailsRef.current.open) {
        detailsRef.current.open = true
      }
    }
  }, [autoExpandSignal])

  const attachedRefCount = videoMedia
    ? (videoMedia.mode === 'REFERENCE'
      ? videoMedia.referenceImages.length + videoMedia.referenceAudios.length
      : videoMedia.mode === 'KEYFRAME'
        ? (videoMedia.firstFrame ? 1 : 0) + (videoMedia.lastFrame ? 1 : 0)
        : 0)
    : 0

  return (
    <div className="space-y-3">
      <h2 className="flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
        <Video size={15} aria-hidden="true" className="text-zinc-400" />
        <span>视频生成</span>
      </h2>

      {preview?.url ? (
        <GeneratedMediaPreview
          accessToken={accessToken}
          job={{ jobId: preview.jobId, shotId: shot.id }}
          src={preview.url}
          video
        />
      ) : (
        <div
          role="status"
          className="flex aspect-video flex-col items-center justify-center gap-2 rounded-xl border border-dashed border-white/[0.1] bg-[#0c0c0e] px-4 text-center text-xs text-zinc-500"
        >
          <Video size={22} aria-hidden="true" className="text-zinc-600" />
          <span>{loading ? '正在加载镜头…' : shot ? '当前镜头暂无视频' : '选择镜头后可生成视频'}</span>
        </div>
      )}

      {shot && (
        <details
          ref={detailsRef}
          open={detailsOpen}
          className="storyboard-video-generation group space-y-2.5"
          onToggle={(event) => {
            const opened = event.currentTarget.open
            setDetailsOpen(opened)
            if (opened) setGenerationOpened(true)
          }}
        >
          <summary className="flex h-9 w-full cursor-pointer list-none items-center justify-center gap-1.5 rounded-xl border border-white/[0.1] bg-[#1c1c20] px-3 text-xs font-medium text-zinc-100 transition-colors hover:border-white/[0.18] hover:bg-[#25252b]">
            <span>生成视频</span>
            {attachedRefCount > 0 && (
              <span className="rounded-md border border-sky-400/35 bg-sky-500/15 px-1.5 py-px text-[10px] font-medium text-sky-200">
                已关联 {attachedRefCount}
              </span>
            )}
            <ChevronDown size={14} aria-hidden="true" className="transition-transform group-open:rotate-180" />
          </summary>
          {generationOpened && (
            <ImageGenerationPanel
              accessToken={accessToken}
              projectId={projectId}
              chapterId={chapterId}
              selectedShot={shot}
              mediaType="VIDEO"
              promptOverride={prompt}
              promptLanguage={promptLanguage}
              promptTranslating={promptTranslating}
              unsavedShot={unsavedShot}
              videoSettings={videoSettings}
              onVideoSettingsChange={onVideoSettingsChange}
              videoMedia={videoMedia}
              onVideoMediaChange={onVideoMediaChange}
              recommendedDuration={recommendedDuration}
              onReferenceLimitChange={onReferenceLimitChange}
            />
          )}
        </details>
      )}
    </div>
  )
}

/** 只在缩略图进入视口后读取视频元数据和首帧，点击镜头后由右侧播放器播放。 */
export function StoryboardVideoThumbnail({ src }: { src?: string | null }) {
  const host = useRef<HTMLSpanElement>(null)
  const [inView, setInView] = useState(false)
  const [failedUrl, setFailedUrl] = useState<string | null>(null)
  const url = resolveMediaUrl(src)

  useEffect(() => {
    if (!url || inView || !host.current) return
    if (typeof IntersectionObserver === 'undefined') {
      setInView(true)
      return
    }
    const observer = new IntersectionObserver(([entry]) => {
      if (entry.isIntersecting) setInView(true)
    })
    observer.observe(host.current)
    return () => observer.disconnect()
  }, [url, inView])

  let frameUrl: string | undefined
  if (inView && url && failedUrl !== url) {
    try {
      const frame = new URL(url, window.location.href)
      frame.hash = 't=0.1'
      frameUrl = frame.href
    } catch {
      frameUrl = url
    }
  }

  return (
    <span
      ref={host}
      aria-hidden="true"
      className="relative flex h-full w-full items-center justify-center bg-[#0d0d10] text-zinc-600"
    >
      <Video size={18} />
      {frameUrl && (
        <video
          src={frameUrl}
          muted
          playsInline
          preload="metadata"
          tabIndex={-1}
          onError={() => setFailedUrl(url)}
          className="absolute inset-0 h-full w-full object-cover"
        />
      )}
    </span>
  )
}
