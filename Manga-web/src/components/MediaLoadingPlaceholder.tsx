import { mediaJobLoadingLabel } from './assistantActivitySummary'

interface MediaLoadingPlaceholderProps {
  status?: string | null
  progress?: number | null
  note?: string | null
}

export default function MediaLoadingPlaceholder({
  status,
  progress,
  note,
}: MediaLoadingPlaceholderProps) {
  const label = mediaJobLoadingLabel(status)
  const numericProgress = typeof progress === 'number' && Number.isFinite(progress)
    ? Math.max(0, Math.min(100, Math.round(progress)))
    : null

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
