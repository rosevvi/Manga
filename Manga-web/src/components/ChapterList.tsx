import { useEffect, useRef } from 'react'
import { BookOpen } from 'lucide-react'
import { cn } from '@/lib/utils'

export interface ChapterItem {
  id: number
  title: string
  rawContentLength?: number
  rawContent?: string
  sceneCount?: number
}

export default function ChapterList({ chapters, selectedChapterId, onSelect, className }: {
  chapters: ChapterItem[]
  selectedChapterId?: number | null
  onSelect: (item: ChapterItem) => void
  className?: string
}) {
  const list = useRef<HTMLDivElement>(null)
  useEffect(() => {
    const container = list.current
    const active = container?.querySelector<HTMLElement>('[aria-current]')
    if (container && active && container.scrollHeight > container.clientHeight) {
      active.scrollIntoView({ block: 'nearest' })
    }
  }, [selectedChapterId])

  return (
    <>
      <header className="flex shrink-0 items-center justify-between border-b border-white/[0.07] px-1 pb-2">
        <strong className="text-xs font-semibold text-zinc-100">章节目录</strong>
        <span className="rounded-md bg-white/[0.06] px-1.5 py-0.5 text-[11px] tabular-nums text-zinc-400">
          {chapters.length} 章
        </span>
      </header>

      <div ref={list} className={cn('min-h-0 space-y-1 overflow-y-auto overscroll-contain pr-0.5', className)}>
        {!chapters.length && (
          <p className="py-6 text-center text-xs text-zinc-500">暂无章节</p>
        )}
        {chapters.map((item) => {
          const active = String(item.id) === String(selectedChapterId)
          return (
            <button
              key={item.id}
              type="button"
              aria-current={active || undefined}
              onClick={() => { onSelect(item) }}
              className={cn(
                'flex w-full cursor-pointer flex-col gap-0.5 rounded-lg border px-2 py-1.5 text-left transition-all duration-150',
                active
                  ? 'border-white/[0.18] bg-white/[0.09] text-white'
                  : 'border-transparent bg-transparent text-zinc-300 hover:bg-white/[0.04] hover:text-white',
              )}
            >
              <span className="flex w-full items-center gap-1.5">
                <BookOpen size={12} aria-hidden="true" className="shrink-0 text-zinc-400" />
                <strong title={item.title} className="truncate text-xs font-medium">
                  {item.title}
                </strong>
              </span>
              <small className="pl-[18px] text-[10px] text-zinc-500">
                {!!item.sceneCount && `${item.sceneCount} 场 · `}{item.rawContentLength ?? item.rawContent?.length ?? 0} 字
              </small>
            </button>
          )
        })}
      </div>
    </>
  )
}
