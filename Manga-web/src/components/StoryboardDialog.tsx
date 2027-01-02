import { useState } from 'react'
import { Link2, LoaderCircle, Scissors } from 'lucide-react'
import type { BoardAsset, BoardBeat, BoardChange, BoardView, DirectorScript } from '@/api/storyboardApi'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'
import MediaImage from './MediaImage'
import WorkspaceSelect from './WorkspaceSelect'
import { boardEntries, directingEntries, directionGroups, directorConflict, editBeat, toggleImage, type Grouping } from './storyboardState'
import useUnsavedChanges, { useDiscardChangesConfirmation } from './useUnsavedChanges'

export type BoardAction =
  | { type: 'plan' }
  | { type: 'edit'; beat: BoardBeat }
  | { type: 'direct'; beatId?: string }
  | { type: 'script'; script: DirectorScript }

interface BoardDialogProps {
  board: BoardView
  action: BoardAction
  locations: BoardAsset[]
  busy: boolean
  error: string
  onSubmit: (change: BoardChange) => void
  onClose: () => void
}

const titles = { plan: '规划整章分镜', edit: '编辑分镜', direct: '导演制作', script: '编辑导演脚本' }
const groupLabels = { smart: '智能分组', manual: '手动合并', single: '逐段生成' }
const bulkModes: Grouping[] = ['smart', 'manual', 'single']
const focusModes: Grouping[] = ['single', 'manual']
const field = 'block space-y-1.5 text-xs text-zinc-400'

/** 使用弹窗打开时的制作版本，保留失败时的手动输入。 */
export default function StoryboardDialog({ board, action, locations, busy, error, onSubmit, onClose }: BoardDialogProps) {
  const [feedback, setFeedback] = useState('')
  const [beat, setBeat] = useState(action.type === 'edit' ? action.beat : undefined)
  const [script, setScript] = useState(action.type === 'script' ? action.script : undefined)
  const [maxSeconds, setMaxSeconds] = useState('')
  const [limit, setLimit] = useState('')
  const [dirty, setDirty] = useState(false)
  const entries = boardEntries(board)
  const focus = action.type === 'direct' && action.beatId ? entries.find(item => item.beat.id === action.beatId) : undefined
  const focusIndex = focus ? entries.indexOf(focus) : -1
  const previousGroup = focus?.script?.beatIds ?? []
  const [mode, setMode] = useState<Grouping>(!focus ? 'smart' : previousGroup.length > 1 ? 'manual' : 'single')
  const [manualCuts, setManualCuts] = useState(new Set<string>())
  const [start, setStart] = useState(() => {
    if (previousGroup.length > 1) return entries.findIndex(item => item.beat.id === previousGroup[0])
    return Math.max(0, Math.min(focusIndex, entries.length - 2))
  })
  const [end, setEnd] = useState(() => start + Math.max(1, previousGroup.length - 1))
  const targets = action.type !== 'direct' ? [] : focus && mode === 'manual'
    ? entries.slice(start, end + 1)
    : directingEntries(entries, action.beatId)
  const [references, setReferences] = useState<Record<string, number[]>>(() =>
    Object.fromEntries(entries.map(item => [item.beat.id, item.script?.artifactIds ?? []])),
  )
  const durationLimit = maxSeconds ? Number(maxSeconds) : undefined
  const referenceLimit = limit ? Number(limit) : undefined
  const groups = directionGroups(targets, mode, board.images, references, durationLimit, referenceLimit, manualCuts)
  const changeGrouping = (next: Grouping, toggleId?: string) => {
    if (!focus && next === 'manual') {
      const cuts = new Set(groups.slice(1).map(group => group.first.beat.id))
      if (toggleId) {
        if (cuts.has(toggleId)) cuts.delete(toggleId)
        else cuts.add(toggleId)
      }
      setManualCuts(cuts)
    }
    setMode(next)
    setDirty(true)
  }
  const conflict = focus && mode === 'manual' && targets.length === 1
    ? '请至少选择两个连续分镜，或切换为单独生成。'
    : directorConflict(groups, durationLimit, referenceLimit)
  const selectedCount = groups.reduce((n, group) => n + group.artifactIds.length, 0)
  const totalSeconds = targets.reduce((n, item) => n + item.beat.durationSeconds, 0)
  const options = entries.map(({ beat, sceneIndex, index }, value) => ({
    label: `${sceneIndex + 1}-${index + 1} · ${beat.title} · ${beat.durationSeconds}s`, value,
  }))
  const confirmDiscard = useDiscardChangesConfirmation()
  useUnsavedChanges(dirty)
  const close = async () => {
    if (!busy && (!dirty || await confirmDiscard())) onClose()
  }
  const submit = () => {
    if (conflict) return
    const expectedVersion = board.version
    const note = feedback.trim() || undefined
    if (action.type === 'plan') onSubmit({ action: 'plan', expectedVersion, feedback: note })
    if (action.type === 'direct') onSubmit({ action: 'direct', expectedVersion,
      maxSeconds: durationLimit, referenceLimit, feedback: note,
      groups: groups.map(({ beatIds, artifactIds }) => ({ beatIds, artifactIds })) })
    if (script) onSubmit({ action: 'script', expectedVersion, script })
    if (beat && board.plan) onSubmit({ action: 'edit', expectedVersion, plan: editBeat(board.plan, beat) })
  }
  const hint = {
    plan: board.plan ? '重新分镜成功后将替换本章全部分镜和导演脚本。' : 'AI 根据剧情重新拆场、估算时长，并推荐适合连拍的相邻段。',
    edit: '可调整本段画面和关联场景。保存改动后，本段所在的完整脚本和后续脚本需重新导演。',
    direct: focus ? '可单独制作当前段，或选择连续分镜跨场合拍。'
      : mode === 'smart' ? '按 AI 连拍建议分组，超出单条上限时自动拆分。可在下方调整。'
        : mode === 'manual' ? '点击「并入上一条」或「在此拆分」调整分组，允许跨场连拍。'
          : '每段生成一条脚本。需要合拍时，可将相邻段并入上一条。',
    script: '保留镜头时间段与参考图编号。结束状态发生变化时，之后的脚本需重新导演。',
  }
  return (
    <Dialog open onOpenChange={open => { if (!open) void close() }}>
      <DialogContent closeLabel="关闭" className={cn('max-h-[calc(100dvh-2rem)] max-w-xl grid-cols-1 grid-rows-[auto_minmax(0,1fr)] p-4 [overflow-wrap:anywhere] sm:p-6', (script || targets.length) && 'max-w-2xl')}>
        <DialogHeader>
          <DialogTitle>{titles[action.type]}</DialogTitle>
          <DialogDescription className={cn(board.plan && action.type === 'plan' && 'text-amber-200')}>
            {hint[action.type]}
          </DialogDescription>
        </DialogHeader>
        <form className="flex min-h-0 min-w-0 flex-col gap-3" onSubmit={event => { event.preventDefault(); submit() }}
          onChange={() => setDirty(true)}>
          <div className="min-h-0 min-w-0 overflow-y-auto overscroll-contain pr-1">
            <fieldset disabled={busy} className="min-w-0 space-y-3">
              {action.type === 'direct' && (
                <>
                  {(focus ? entries : targets).length > 1 && (
                    <div role="group" aria-label="生成方式" className="flex gap-1 rounded-lg border border-white/10 bg-black/30 p-1">
                      {(focus ? focusModes : bulkModes).map(value => (
                        <Button key={value} size="sm" className="min-w-0 flex-1 px-1" aria-pressed={mode === value}
                          variant={mode === value ? 'default' : 'ghost'} onClick={() => changeGrouping(value)}>
                          {focus && value === 'single' ? '单独生成' : groupLabels[value]}
                        </Button>
                      ))}
                    </div>
                  )}
                  {focus && mode === 'manual' && (
                    <div className="grid grid-cols-2 gap-3">
                      <div className={field}>
                        <span>从哪一段开始</span>
                        <WorkspaceSelect label="合并起点" value={start} options={options.slice(0, focusIndex + 1)}
                          onChange={value => { setStart(value); setDirty(true) }} />
                      </div>
                      <div className={field}>
                        <span>到哪一段结束</span>
                        <WorkspaceSelect label="合并终点" value={end} options={options.slice(focusIndex)}
                          onChange={value => { setEnd(value); setDirty(true) }} />
                      </div>
                    </div>
                  )}
                  {targets.some(item => item.script) ? (
                    <p className="text-xs leading-5 text-amber-200">成功后将替换选中段所在的完整脚本。改变分组或结束状态后，后续脚本需重新制作。</p>
                  ) : focus && entries.slice(entries.indexOf(focus) + 1).some(item => item.script) && (
                    <p className="text-xs leading-5 text-amber-200">补齐本段后，后续单独制作的脚本将清除，需按新的结束状态重新制作。</p>
                  )}
                  <div className="grid grid-cols-2 gap-3">
                    <label className={field}>
                      <span>单条时长上限（秒）</span>
                      <Input type="number" min={1} placeholder="不限" value={maxSeconds} onChange={e => setMaxSeconds(e.target.value)} />
                    </label>
                    <label className={field}>
                      <span>单条参考图上限（张）</span>
                      <Input type="number" min={0} placeholder="不限" value={limit} onChange={e => setLimit(e.target.value)} />
                    </label>
                  </div>
                  <div className="flex flex-wrap items-baseline justify-between gap-2 text-xs">
                    <p className="text-zinc-400">每条脚本按点选顺序从 @图片1 编号，未选图的资产用文字描述。</p>
                    {selectedCount > 0 && <Button variant="ghost" size="sm" onClick={() => {
                      setReferences({})
                      setDirty(true)
                    }}>清空选图</Button>}
                  </div>
                  {groups.map(({ first, beats, beatIds, sceneLabel, durationSeconds, options: images, artifactIds: selected }, index) => {
                    return (
                      <section key={first.beat.id} className="rounded-xl border border-white/[0.08] bg-white/[0.02] p-3 text-xs">
                        <div className="flex flex-wrap items-center gap-2">
                          <strong className="font-medium text-zinc-100">第 {index + 1} 条 · {durationSeconds} 秒</strong>
                          <span className="text-zinc-400">{sceneLabel}</span>
                          <span className="ml-auto text-zinc-400">{selected.length ? '已选 ' + selected.length + ' 张' : '纯文字'}</span>
                        </div>
                        <div className="mt-2 divide-y divide-white/[0.06] leading-5 text-zinc-300">
                          {beats.map((item, n) => (
                            <div key={item.id} className="flex items-center justify-between gap-2 py-1">
                              <div>
                                {item.title} <span className="ml-1 tabular-nums text-zinc-500">{item.durationSeconds}s</span>
                                {item.carryOver && <p className="text-[11px] text-zinc-400">{item.carryOver}</p>}
                              </div>
                              {!focus && (index > 0 || n > 0) && (
                                <Button size="sm" variant="ghost" className="h-7 shrink-0 px-2 text-xs"
                                  onClick={() => changeGrouping('manual', item.id)}>
                                  {n > 0 ? <><Scissors size={12} />在此拆分</> : <><Link2 size={12} />并入上一条</>}
                                </Button>
                              )}
                            </div>
                          ))}
                        </div>
                        {images.length > 0 && (
                          <div className="mt-2.5 grid grid-cols-2 gap-2 sm:grid-cols-4">
                            {images.map(image => {
                              const n = selected.indexOf(image.artifactId)
                              return (
                                <button type="button" key={image.artifactId} aria-pressed={n >= 0} aria-label={image.name}
                                  disabled={n < 0 && referenceLimit != null && selected.length >= referenceLimit}
                                  className={cn('relative min-w-0 cursor-pointer overflow-hidden rounded-lg border bg-black/30 disabled:cursor-not-allowed disabled:opacity-50',
                                    n >= 0 ? 'border-white text-white' : 'border-white/10 text-zinc-400 hover:border-white/50')}
                                  onClick={() => {
                                    const next = toggleImage(selected, image.artifactId)
                                    setReferences({ ...references, ...Object.fromEntries(beatIds.map(id => [id, next])) })
                                    setDirty(true)
                                  }}>
                                  <MediaImage src={image.url} className="aspect-[4/3] h-auto object-contain" />
                                  <span title={image.name} className="block truncate px-1.5 py-1.5">{image.name}</span>
                                  {n >= 0 && <span className="absolute top-1 left-1 rounded bg-white px-1.5 py-0.5 text-[11px] text-black">@图片{n + 1}</span>}
                                </button>
                              )
                            })}
                          </div>
                        )}
                      </section>
                    )
                  })}
                </>
              )}
              {(action.type === 'plan' || action.type === 'direct') && (
                <label className={field}>
                  <span>{action.type === 'plan' ? '分镜要求' : '导演要求'}（可选）</span>
                  <Textarea rows={3} value={feedback} onChange={e => setFeedback(e.target.value)}
                    placeholder={action.type === 'plan' ? '例如，保留完整对话，把两人对峙和转身离开分为两段。' : '例如，开场放慢节奏，用脚步声和停顿表现紧张感。'} />
                </label>
              )}
              {beat && (
                <>
                  <div className="grid grid-cols-[1fr_7rem] gap-3">
                    <label className={field}>
                      <span>剧情段标题</span>
                      <Input required value={beat.title} onChange={e => setBeat({ ...beat, title: e.target.value })} />
                    </label>
                    <label className={field}>
                      <span>时长（秒）</span>
                      <Input type="number" required min={1} value={beat.durationSeconds || ''}
                        onChange={e => setBeat({ ...beat, durationSeconds: Number(e.target.value) })} />
                    </label>
                  </div>
                  {locations.length > 0 && (
                    <div className={field}>
                      <span>关联场景 · 可多选，按出现顺序点选</span>
                      <div className="flex flex-wrap gap-1.5">
                        {locations.map(location => {
                          const current = beat.assets.find(item => item.assetId === location.assetId && (item.variantId ?? null) === (location.variantId ?? null))
                          return (
                            <Button size="sm" key={location.assetId + '-' + location.variantId} aria-pressed={!!current}
                              className="h-auto max-w-full py-1.5 text-left whitespace-normal"
                              variant={current ? 'default' : 'secondary'} onClick={() => {
                                const assets = current ? beat.assets.filter(item => item !== current) : [...beat.assets, location]
                                setBeat({ ...beat, assets })
                                setDirty(true)
                              }}>
                              {[location.name, location.stateName].filter(Boolean).join(' · ')}
                            </Button>
                          )
                        })}
                      </div>
                    </div>
                  )}
                  {([['summary', '剧情摘要'], ['purpose', '叙事目的'], ['carryOver', '剧情衔接']] as const).map(([key, label]) => (
                    <label key={key} className={field}>
                      <span>{label}</span>
                      <Textarea required={key !== 'carryOver'} value={beat[key] ?? ''} onChange={e => setBeat({ ...beat, [key]: e.target.value })} />
                    </label>
                  ))}
                </>
              )}
              {script && (
                <>
                  <label className={field}>
                    <span>脚本正文 · {script.durationSeconds} 秒 · {script.artifactIds.length} 张参考图</span>
                    <Textarea required rows={14} value={script.script} onChange={e => setScript({ ...script, script: e.target.value })} />
                  </label>
                  <label className={field}>
                    <span>结束状态</span>
                    <Textarea required value={script.endState} onChange={e => setScript({ ...script, endState: e.target.value })} />
                  </label>
                </>
              )}
            </fieldset>
          </div>
          {(conflict || error) && <p role="alert" className="break-words text-xs text-red-300">{conflict || error}</p>}
          {action.type === 'direct' && (
            <div className="flex shrink-0 flex-wrap items-center justify-between gap-1 border-t border-white/[0.08] pt-3 text-xs tabular-nums">
              <span className="text-zinc-400">{targets.length} 段 · 共 {totalSeconds} 秒</span>
              <strong className="font-medium text-emerald-300">将生成 {groups.length} 条导演脚本</strong>
            </div>
          )}
          <DialogFooter className="shrink-0">
            <Button variant="secondary" disabled={busy} onClick={() => void close()}>取消</Button>
            <Button type="submit" disabled={busy || !!conflict || (!!(script || beat) && !dirty)}>
              {busy && <LoaderCircle size={14} className="animate-spin" />}
              {action.type === 'direct' ? '生成导演脚本' : action.type === 'plan' ? '确认分镜' : beat ? '保存分镜' : '保存脚本'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
