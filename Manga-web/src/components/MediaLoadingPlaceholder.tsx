import { mediaJobLoadingLabel } from './assistantActivitySummary'

interface MediaLoadingPlaceholderProps {
  kind: 'IMAGE' | 'VIDEO'
  status?: string | null
  progress?: number | null
  note?: string | null
}

/**
 * 现代 AI 创作媒体生成占位态：
 * - 图片：点阵呼吸流光画布 + 右下角进度胶囊（仿 Gemini / ChatGPT / 即梦）；
 * - 视频：16:9 柔焦电影氛围渐变画布 + 左上角毛玻璃状态胶囊（仿即梦）。
 */
export default function MediaLoadingPlaceholder({
  kind,
  status,
  progress,
  note,
}: MediaLoadingPlaceholderProps) {
  const label = mediaJobLoadingLabel(kind, status, progress)
  const numericProgress = typeof progress === 'number' && Number.isFinite(progress)
    ? Math.max(0, Math.min(100, Math.round(progress)))
    : null

  if (kind === 'VIDEO') {
    return (
      <div
        role="status"
        aria-live="polite"
        className="relative aspect-video w-full max-w-[560px] overflow-hidden rounded-2xl border border-white/[0.1] bg-[#0e1017] shadow-[0_12px_36px_rgba(0,0,0,0.45)]"
      >
        <div aria-hidden="true" className="media-loading-video-mesh absolute -inset-8" />
        <div
          aria-hidden="true"
          className="absolute inset-0 bg-gradient-to-t from-black/35 via-transparent to-black/15"
        />

        <span className="absolute left-3 top-3 inline-flex items-center gap-1.5 rounded-lg border border-white/[0.14] bg-black/45 px-2.5 py-1 text-[11px] font-medium text-zinc-100 backdrop-blur-md">
          <span className="h-1.5 w-1.5 rounded-full bg-white/85 animate-pulse" aria-hidden="true" />
          <span>{label}</span>
        </span>

        {note && (
          <p className="absolute bottom-3 left-3 right-3 truncate text-[11px] text-zinc-200/80 drop-shadow">
            {note}
          </p>
        )}
      </div>
    )
  }

  return (
    <div role="status" aria-live="polite" className="w-full max-w-[360px] space-y-2">
      <div className="flex items-center gap-2 text-xs font-medium text-zinc-300">
        <span className="h-1.5 w-1.5 rounded-full bg-sky-400 animate-pulse" aria-hidden="true" />
        <span>{label}</span>
      </div>

      <div className="relative aspect-[4/3] w-full overflow-hidden rounded-2xl border border-white/[0.09] bg-[#10121a]">
        <div aria-hidden="true" className="media-loading-dot-grid absolute inset-0 opacity-90" />
        <div aria-hidden="true" className="media-loading-dot-sweep absolute -inset-12" />

        <span className="absolute bottom-3 right-3 inline-flex items-center rounded-full border border-white/[0.14] bg-[#161925]/85 px-3 py-1 text-xs font-semibold tabular-nums text-sky-300 shadow-lg backdrop-blur-md">
          {numericProgress != null ? `${numericProgress}%` : '生成中…'}
        </span>

        {note && (
          <p className="absolute bottom-3 left-3 max-w-[65%] truncate text-[11px] text-zinc-400">
            {note}
          </p>
        )}
      </div>
    </div>
  )
}
