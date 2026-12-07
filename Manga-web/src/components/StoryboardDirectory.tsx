import { useEffect, useState } from 'react'
import { ChevronDown, ChevronRight, Clock, Film, Folder, LoaderCircle, Plus } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'
import { storyboardRunDisplay, type ChapterStoryboardRun } from './storyboardChapterRuns'

interface ShotGroup {
  id: string
  title: string
  shots: any[]
}

interface StoryboardDirectoryProps {
  groups: ShotGroup[]
  allChapters: string
  chapter: string
  selectedShot: any
  chapterOf: (shot: any) => string
  activeChapterRuns?: Record<string, ChapterStoryboardRun>
  revealChapterSignal?: { chapterId: string; version: number } | null
  onOpenChapterRun?: (runId: string) => void
  onChapterChange: (id: string) => Promise<boolean>
  onShotChange: (shot: any, chapterId: string) => void | Promise<void>
  onCreate: () => void | Promise<void>
  saving: boolean
  className?: string
}

/** 按章节折叠镜头，支持从分镜目录直接切换当前选择，并在章节下方实时反馈分镜解析进度。 */
export default function StoryboardDirectory({
  groups,
  allChapters,
  chapter,
  selectedShot,
  chapterOf,
  activeChapterRuns = {},
  revealChapterSignal,
  onOpenChapterRun,
  onChapterChange,
  onShotChange,
  onCreate,
  saving,
  className,
}: StoryboardDirectoryProps) {
  const [closed, setClosed] = useState<string | null>(null)
  const activeChapter = chapter === allChapters && selectedShot ? chapterOf(selectedShot) : chapter

  useEffect(() => {
    if (revealChapterSignal && closed === revealChapterSignal.chapterId) {
      setClosed(null)
    }
  }, [revealChapterSignal, closed])

  async function toggleChapter(id: string) {
    if (chapter !== id) {
      if (await onChapterChange(id)) setClosed(null)
      return
    }
    setClosed(closed === id ? null : id)
  }

  return (
    <aside
      aria-label="分镜目录"
      className={cn(
        'flex min-w-0 flex-col gap-2 rounded-2xl border border-white/[0.08] bg-[#111113] p-2.5 lg:h-full lg:min-h-0 lg:overflow-hidden',
        className,
      )}
    >
      <header className="flex shrink-0 items-center justify-between border-b border-white/[0.07] px-1 pb-2">
        <strong className="text-xs font-semibold text-zinc-100">分镜目录</strong>
        <span className="rounded-md bg-white/[0.06] px-1.5 py-0.5 text-[11px] tabular-nums text-zinc-400">
          {groups.length} 组
        </span>
      </header>

      <div className="min-h-0 flex-1 space-y-1 overflow-y-auto overscroll-contain pr-0.5">
        <button
          type="button"
          aria-pressed={chapter === allChapters}
          onClick={async () => { if (await onChapterChange(allChapters)) setClosed(null) }}
          className={cn(
            'flex w-full cursor-pointer items-center gap-1.5 rounded-lg border px-2 py-1.5 text-left text-xs transition-all duration-150',
            chapter === allChapters
              ? 'border-white/[0.16] bg-white/[0.09] font-medium text-white'
              : 'border-transparent text-zinc-300 hover:bg-white/[0.04] hover:text-white',
          )}
        >
          <Film size={13} aria-hidden="true" className="shrink-0 text-zinc-400" />
          <strong className="truncate font-medium">全部镜头</strong>
        </button>

        {groups.map(({ id, title, shots }) => {
          const expanded = activeChapter === id && closed !== id
          const selected = chapter === id
          const chapterRun = activeChapterRuns[id]
          const runMeta = chapterRun ? storyboardRunDisplay(chapterRun.status) : null
          const showRunBelow = Boolean(chapterRun && runMeta && closed !== id)
          const runRow = chapterRun && runMeta ? (
            <button
              type="button"
              title={runMeta.tone === 'waiting' ? '点击查看并确认分镜提案' : '点击查看分镜解析进度'}
              onClick={() => onOpenChapterRun?.(chapterRun.runId)}
              className={cn(
                'flex w-full cursor-pointer items-center gap-1.5 rounded-lg border px-2 py-1.5 text-left text-[11px] transition-colors',
                runMeta.tone === 'waiting'
                  ? 'border-amber-500/30 bg-amber-500/[0.08] text-amber-200 hover:border-amber-400/50 hover:bg-amber-500/[0.14]'
                  : 'border-white/[0.1] bg-white/[0.04] text-zinc-200 hover:border-white/[0.2] hover:bg-white/[0.08] hover:text-white',
              )}
            >
              {runMeta.spinning ? (
                <LoaderCircle
                  size={12}
                  aria-hidden="true"
                  className="shrink-0 animate-spin text-zinc-200"
                />
              ) : (
                <Clock
                  size={12}
                  aria-hidden="true"
                  className="shrink-0 text-amber-300"
                />
              )}
              <span className="min-w-0 flex-1 truncate">{runMeta.label}</span>
            </button>
          ) : null

          return (
            <div key={id} className="space-y-0.5">
              <button
                type="button"
                aria-expanded={expanded}
                data-selected={selected}
                title={runMeta ? `${title} · ${runMeta.label}` : title}
                onClick={() => { void toggleChapter(id) }}
                className={cn(
                  'flex w-full cursor-pointer items-center gap-1 rounded-lg border px-2 py-1.5 text-left text-xs transition-all duration-150',
                  selected
                    ? 'border-white/[0.16] bg-white/[0.08] text-white'
                    : 'border-transparent text-zinc-300 hover:bg-white/[0.04] hover:text-zinc-100',
                )}
              >
                {expanded
                  ? <ChevronDown size={12} className="shrink-0 text-zinc-400" />
                  : <ChevronRight size={12} className="shrink-0 text-zinc-500" />}
                <Folder size={13} aria-hidden="true" className="shrink-0 text-zinc-400" />
                <strong className="min-w-0 flex-1 truncate font-medium">{title}</strong>
                {runMeta && !showRunBelow && (
                  runMeta.spinning ? (
                    <LoaderCircle
                      size={11}
                      aria-hidden="true"
                      className="shrink-0 animate-spin text-zinc-200"
                    />
                  ) : (
                    <span
                      aria-hidden="true"
                      className="h-1.5 w-1.5 shrink-0 rounded-full bg-amber-400"
                    />
                  )
                )}
                <small className="shrink-0 text-[10px] tabular-nums text-zinc-500">{shots.length}</small>
              </button>

              {expanded ? (
                <ul className="space-y-0.5 pl-3">
                  {runRow && (
                    <li role="status" aria-live="polite">
                      {runRow}
                    </li>
                  )}
                  {shots.map((shot) => {
                    const isCurrent = shot.id === selectedShot?.id
                    return (
                      <li key={shot.id}>
                        <button
                          type="button"
                          aria-current={isCurrent || undefined}
                          title={shot.title}
                          onClick={() => { void onShotChange(shot, id) }}
                          className={cn(
                            'flex w-full cursor-pointer items-center gap-1 rounded-lg px-2 py-1.5 text-left text-[11px] transition-colors',
                            isCurrent
                              ? 'bg-white/[0.12] font-medium text-white'
                              : 'text-zinc-400 hover:bg-white/[0.04] hover:text-zinc-100',
                          )}
                        >
                          <Film size={11} aria-hidden="true" className="shrink-0 opacity-70" />
                          {shot.shotNumber && (
                            <small className="shrink-0 font-mono text-[10px] text-zinc-500">{shot.shotNumber}</small>
                          )}
                          <span className="truncate">{shot.title || '未命名镜头'}</span>
                        </button>
                      </li>
                    )
                  })}
                  {shots.length === 0 && !chapterRun && (
                    <li className="px-2 py-1.5 text-[11px] text-zinc-500">本章暂无镜头</li>
                  )}
                </ul>
              ) : showRunBelow && runRow ? (
                <div role="status" aria-live="polite" className="pl-3">
                  {runRow}
                </div>
              ) : null}
            </div>
          )
        })}
      </div>

      <Button variant="secondary" size="sm" onClick={() => { void onCreate() }} disabled={saving} className="w-full shrink-0">
        <Plus size={14} />
        <span>新增镜头</span>
      </Button>
    </aside>
  )
}
