import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { BookOpen, Check, CircleAlert, Clapperboard, Film, LoaderCircle, PanelsTopLeft, RefreshCw } from 'lucide-react'
import { listChapterAssets } from '@/api/projectAssetApi'
import { storyboardApi, type BoardAsset, type BoardView } from '@/api/storyboardApi'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { getErrorMessage } from '@/lib/errors'
import { queryKeys } from '@/lib/queryClient'
import { cn } from '@/lib/utils'
import { toast } from '@/stores/toastStore'
import { Stage } from './ScreenplayProgress'
import ChapterList, { type ChapterItem } from './ChapterList'
import ScreenplayPanel from './ScreenplayPanel'
import StoryboardDetail from './StoryboardDetail'
import StoryboardDialog, { type BoardAction } from './StoryboardDialog'
import { boardEntries, boardRunning, directingEntries, type BoardEntry } from './storyboardState'
import WorkspaceSelect from './WorkspaceSelect'

interface LocationAsset {
  id: number
  assetKind: string
  fields: { displayName: string }
  variants?: { id: number; stateName: string }[]
}

function locationOptions(assets: LocationAsset[]): BoardAsset[] {
  return assets.filter(item => item.assetKind === 'SCENE').flatMap(item => {
    const asset: BoardAsset = { assetId: item.id, name: item.fields.displayName, kind: 'SCENE' }
    return item.variants?.length
      ? item.variants.map(variant => ({ ...asset, variantId: variant.id, stateName: variant.stateName }))
      : [asset]
  })
}

interface StoryboardWorkspaceProps {
  accessToken: string
  projectId: number | string
  chapterId: number
  chapters: ChapterItem[]
  onChapter: (id: number) => void
}

export default function StoryboardWorkspace({ accessToken, projectId, chapterId, chapters, onChapter }: StoryboardWorkspaceProps) {
  const client = useQueryClient()
  const api = storyboardApi(accessToken, projectId, chapterId)
  const key = ['projects', 'storyboard', String(projectId), chapterId]
  const [beatId, setBeatId] = useState<string>()
  const [dialog, setDialog] = useState<{ board: BoardView; action: BoardAction }>()
  const query = useQuery({
    queryKey: key,
    queryFn: ({ signal }) => api.get(signal),
    refetchOnMount: 'always',
    refetchInterval: ({ state: { data, status } }) => {
      if (!data || status === 'error') return false
      return boardRunning(data) ? 2500 : false
    },
  })
  const locations = useQuery({
    queryKey: queryKeys.projects.chapterAssets(projectId, chapterId),
    queryFn: () => listChapterAssets(accessToken, projectId, chapterId),
    enabled: dialog?.action.type === 'edit',
    select: locationOptions,
  })
  const change = useMutation({
    mutationFn: api.update,
    onMutate: () => client.cancelQueries({ queryKey: key }),
    onSuccess: (result, request) => {
      client.setQueryData(key, result)
      void client.invalidateQueries({ queryKey: ['projects', 'assistant'] })
      void client.invalidateQueries({ queryKey: queryKeys.projects.overview(projectId) })
      if (request.action === 'plan') setBeatId(undefined)
      if (request.action === 'direct') setBeatId(request.groups.length === 1 ? request.groups[0].beatIds[0] : undefined)
      if (request.action === 'edit') toast.success('已保存分镜')
      if (request.action === 'script') toast.success('已保存导演脚本')
      setDialog(undefined)
    },
    onError: () => { void query.refetch() },
  })
  const board = query.data
  const entries = board ? boardEntries(board) : []
  const remaining = directingEntries(entries)
  const selected = entries.find(entry => entry.beat.id === (beatId ?? board?.currentBeatId)) ?? entries[0]
  const running = board && boardRunning(board)
  const disabled = !board?.editable || !board.ready || running || query.isError || change.isPending
  const current = entries.find(entry => entry.beat.id === board?.currentBeatId)
  const planningLabel = board?.planning?.status === 'FAILED' ? '重试分镜' : board?.plan ? '重新分镜' : '开始分镜'
  const open = (action: BoardAction) => {
    change.reset()
    if (board) setDialog({ board, action })
  }
  const planButton = (
    <Button size="sm" variant={board?.plan ? 'secondary' : 'default'} className="shrink-0 lg:w-full"
      disabled={disabled} onClick={() => open({ type: 'plan' })}>
      {board?.planning?.status === 'RUNNING' ? <LoaderCircle size={14} className="animate-spin" /> : <PanelsTopLeft size={14} />}
      {planningLabel}
    </Button>
  )
  const index = board?.plan && selected &&
    <BoardIndex entries={entries} selected={selected} board={board} onSelect={setBeatId} />
  return (
    <section aria-label="分镜工作台" className="grid min-h-0 min-w-0 flex-1 grid-cols-1 gap-3 lg:grid-cols-[188px_minmax(0,1fr)] lg:grid-rows-[minmax(0,1fr)] xl:grid-cols-[208px_minmax(0,1fr)]">
      <aside aria-label="分镜章节" className="flex min-h-0 min-w-0 flex-col gap-2 rounded-2xl border border-white/[0.08] bg-[#111113] p-2.5 lg:overflow-hidden">
        <div className={cn('hidden min-h-0 flex-col gap-2 lg:flex', selected && 'max-h-[36%]')}>
          <ChapterList chapters={chapters} selectedChapterId={chapterId} onSelect={item => onChapter(item.id)} />
        </div>
        <div className="flex shrink-0 items-center gap-2">
          <WorkspaceSelect value={chapterId} label="分镜章节" onChange={onChapter}
            options={chapters.map(item => ({ label: item.title, value: item.id, icon: BookOpen }))}
            className="min-w-0 flex-1 lg:hidden" />
          {planButton}
        </div>
        {index}
      </aside>
      <div className="flex min-h-0 min-w-0 flex-col gap-3">
        <header className="shrink-0 space-y-3 rounded-xl border border-white/[0.08] bg-[#111113] px-3.5 py-3">
          <div className="flex flex-wrap items-center gap-2.5">
            <h2 className="max-w-full truncate text-sm font-semibold text-zinc-100">{chapters.find(item => item.id === chapterId)?.title}</h2>
            {board?.productionMode && (
              <Badge>{board.productionMode === 'ORIGINAL' ? '按原文制作' : '优化剧本 v' + board.editionNumber}</Badge>
            )}
            {board?.plan && (
              <span className="text-xs tabular-nums text-zinc-400">
                {board.plan.scenes.length} 场 · {entries.length} 段 · {entries.reduce((n, { beat }) => n + beat.durationSeconds, 0)} 秒
                {board.scripts.length > 0 && ' · ' + board.scripts.length + ' 条脚本'}
              </span>
            )}
            <div className="flex min-w-0 max-w-full flex-wrap items-center gap-3.5 sm:ml-auto">
              {board?.planning && <Stage title="剧本分镜" stage={board.planning} />}
              {board?.directing && <Stage title={board.total ? `演出导演 · ${board.completed}/${board.total} 条` : '演出导演'} stage={board.directing} />}
              {entries.length > 0 && remaining.length > 0 && (
                <Button size="sm" disabled={disabled || board?.stale} onClick={() => open({ type: 'direct' })}>
                  <Clapperboard size={14} />
                  {board?.directing || entries.length !== remaining.length ? '继续导演' : '整章导演'} · {remaining.length} 段
                </Button>
              )}
            </div>
          </div>
          {query.isError && (
            <div role="alert" className="flex items-center gap-2 text-xs text-red-300">
              {getErrorMessage(query.error)}
              <Button variant="secondary" size="sm" onClick={() => void query.refetch()}><RefreshCw size={13} />重新加载</Button>
            </div>
          )}
          {!running && board?.planning?.error && <p role="alert" className="break-words text-xs text-red-300">分镜失败 · {board.planning.error}</p>}
          {!running && board?.directing?.error && <p role="alert" className="break-words text-xs text-red-300">
            {current ? '《' + current.beat.title + '》' : '导演失败 · '}{board.directing.error}
          </p>}
          {board?.stale && <p className="text-xs text-amber-200">制作稿已变更。下方保留旧分镜和当时的台词，重新分镜后可继续制作。</p>}
          {board && !board.ready && <p className="text-xs text-amber-200">本章制作稿尚未就绪。请在剧本页完成优化或选择按原文制作。</p>}
          {board && !board.editable && board.ready && !running && <p className="text-xs text-zinc-400">当前分镜仅供查看。</p>}
        </header>

        {query.isPending && <LoaderCircle aria-label="读取分镜" size={20} className="mx-auto my-16 animate-spin text-zinc-400" />}
        {board && !board.plan && (
          <div className="min-h-0 flex-1 rounded-2xl border border-white/[0.08] bg-[#111113] p-5 lg:overflow-y-auto">
            <div className="mx-auto max-w-3xl space-y-4">
              <div className="flex items-center gap-2 text-sm font-semibold text-zinc-100">
                <Film size={16} />{running ? '正在按场次规划剧情段…' : '分镜规划'}
              </div>
              <p className="text-xs leading-relaxed text-zinc-400">
                按动作、对白和停顿安排每段时长。分镜完成后，可按 AI 建议分组、手动跨场合拍或逐段生成导演脚本。
              </p>
              {board.source && <ScreenplayPanel script={board.source} />}
            </div>
          </div>
        )}
        {board?.plan && selected && (
          <div className="grid min-h-0 min-w-0 flex-1 grid-cols-1 gap-3 lg:grid-cols-2 lg:grid-rows-[minmax(0,1fr)]">
            <StoryboardDetail key={selected.beat.id} entry={selected} board={board}
              disabled={disabled || board.stale} onOpen={open} />
          </div>
        )}
      </div>
      {dialog && <StoryboardDialog {...dialog} locations={locations.data ?? []} busy={change.isPending}
        error={change.error ? getErrorMessage(change.error) : ''}
        onSubmit={change.mutate} onClose={() => setDialog(undefined)} />}
    </section>
  )
}

function BoardIndex({ entries, board, selected, onSelect }: {
  entries: BoardEntry[]; board: BoardView; selected: BoardEntry; onSelect: (id: string) => void
}) {
  const done = entries.filter(item => item.script).length
  return (
    <>
      <WorkspaceSelect label="选择剧情段" className="lg:hidden" value={selected.beat.id} onChange={onSelect}
        options={entries.map(({ scene, beat, script }) => ({
          label: `${scene.title} · ${beat.title} · ${beat.durationSeconds}s`, value: beat.id, icon: script ? Check : Film,
        }))} />
      <nav aria-label="分镜目录" className="mt-1 hidden min-h-0 flex-1 space-y-2 overflow-y-auto overscroll-contain border-t border-white/[0.08] pt-3 [overflow-wrap:anywhere] lg:block">
        <header className="flex items-center justify-between gap-2 border-b border-white/[0.08] px-1 pb-2.5">
          <h2 className="text-xs font-medium text-zinc-200">分镜目录</h2>
          <small className="text-[11px] tabular-nums text-zinc-400">已覆盖 {done}/{entries.length} 段</small>
        </header>
        {entries.map(({ beat, scene, sceneIndex, index, script }) => {
          const active = selected.beat.id === beat.id
          return (
            <div key={beat.id}>
              {!index && <h3 className="px-1 pt-2 pb-2.5 text-xs font-medium text-zinc-400">第 {sceneIndex + 1} 场 · {scene.title}</h3>}
              <button type="button" aria-current={active || undefined} onClick={() => onSelect(beat.id)}
                className={cn('flex w-full cursor-pointer items-center gap-2 rounded-lg border px-2 py-2 text-left text-xs',
                  active ? 'border-white/[0.18] bg-white/[0.09] text-white' : 'border-transparent text-zinc-300 hover:bg-white/[0.04]')}>
                {board.currentBeatId === beat.id && boardRunning(board) ? <LoaderCircle size={12} className="shrink-0 animate-spin text-amber-200" />
                  : board.currentBeatId === beat.id && board.directing?.status === 'FAILED'
                    ? <CircleAlert size={12} aria-label="本段制作失败" className="shrink-0 text-red-300" />
                  : script ? <Check size={12} className="shrink-0 text-emerald-300" />
                    : <span className="text-[11px] tabular-nums text-zinc-500">{String(index + 1).padStart(2, '0')}</span>}
                <span className="flex-1 break-words">{beat.title}
                  {script && script.beatIds.length > 1 && <small className="block pt-0.5 text-[10px] text-zinc-400">合并 · {script.beatIds.indexOf(beat.id) + 1}/{script.beatIds.length}</small>}
                </span>
                <span className="text-[11px] tabular-nums text-zinc-400">{beat.durationSeconds}s</span>
              </button>
            </div>
          )
        })}
      </nav>
    </>
  )
}
