import { useState } from 'react'
import { LoaderCircle } from 'lucide-react'
import type { BoardBeat, BoardChange, BoardView, DirectorScript } from '@/api/storyboardApi'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'
import MediaImage from './MediaImage'
import { beatImages, boardEntries, directingEntries, directorConflict, editBeat, toggleImage } from './storyboardState'
import useUnsavedChanges, { useDiscardChangesConfirmation } from './useUnsavedChanges'

export type BoardAction =
  | { type: 'plan' }
  | { type: 'edit'; beat: BoardBeat }
  | { type: 'direct'; beatId?: string }
  | { type: 'script'; script: DirectorScript }

interface BoardDialogProps {
  board: BoardView
  action: BoardAction
  busy: boolean
  error: string
  onSubmit: (change: BoardChange) => void
  onClose: () => void
}

const titles = { plan: '规划整章分镜', edit: '编辑分镜', direct: '导演制作', script: '编辑导演脚本' }
const field = 'block space-y-1.5 text-xs text-zinc-400'

/** 使用弹窗打开时的制作版本，保留失败时的手动输入。 */
export default function StoryboardDialog({ board, action, busy, error, onSubmit, onClose }: BoardDialogProps) {
  const [feedback, setFeedback] = useState('')
  const [beat, setBeat] = useState(action.type === 'edit' ? action.beat : undefined)
  const [script, setScript] = useState(action.type === 'script' ? action.script : undefined)
  const [maxSeconds, setMaxSeconds] = useState('')
  const [limit, setLimit] = useState('')
  const [dirty, setDirty] = useState(false)
  const entries = boardEntries(board)
  const targets = action.type === 'direct' ? directingEntries(entries, action.beatId) : []
  const [references, setReferences] = useState<Record<string, number[]>>(() =>
    Object.fromEntries(targets.map(({ beat, script }) => {
      const images = beatImages(beat, board.images)
      return [beat.id, script?.artifactIds.filter(id => images.some(item => item.artifactId === id)) ?? []]
    })),
  )
  const durationLimit = maxSeconds ? Number(maxSeconds) : undefined
  const referenceLimit = limit ? Number(limit) : undefined
  const conflict = directorConflict(targets.map(item => item.beat), references, durationLimit, referenceLimit)
  const selectedCount = Object.values(references).flat().length
  const confirmDiscard = useDiscardChangesConfirmation()
  useUnsavedChanges(dirty)
  const close = async () => {
    if (!busy && (!dirty || await confirmDiscard())) onClose()
  }
  const submit = () => {
    const expectedVersion = board.version
    const note = feedback.trim() || undefined
    if (action.type === 'plan') onSubmit({ action: 'plan', expectedVersion, feedback: note })
    if (action.type === 'direct') onSubmit({ action: 'direct', expectedVersion, beatId: action.beatId,
      maxSeconds: durationLimit, referenceLimit, references, feedback: note })
    if (script) onSubmit({ action: 'script', expectedVersion, script })
    if (beat && board.plan) onSubmit({ action: 'edit', expectedVersion, plan: editBeat(board.plan, beat) })
  }
  const hint = {
    plan: board.plan ? '重新分镜成功后将替换本章全部分镜和导演脚本。' : '按当前制作稿规划场次和剧情段。检查完成后可手动启动导演。',
    edit: '保留本段剧本片段与出场资产。修改后，本段及之后的脚本需重新导演。',
    direct: action.type === 'direct' && action.beatId
      ? '只制作本段。补上空白段或结束状态发生变化时，之后的脚本需重新导演。'
      : `从「${targets[0]?.beat.title}」起连续制作 ${targets.length} 段。按顺序承接上一段的结束状态。`,
    script: '保留镜头时间段与参考图编号。结束状态发生变化时，之后的脚本需重新导演。',
  }
  return (
    <Dialog open onOpenChange={open => { if (!open) void close() }}>
      <DialogContent closeLabel="关闭" className={cn('max-w-xl grid-cols-1 p-4 [overflow-wrap:anywhere] sm:p-6', (script || targets.length) && 'max-w-2xl')}>
        <DialogHeader>
          <DialogTitle>{titles[action.type]}</DialogTitle>
          <DialogDescription className={cn(board.plan && action.type === 'plan' && 'text-amber-200')}>
            {hint[action.type]}
          </DialogDescription>
        </DialogHeader>
        <form className="flex min-h-0 min-w-0 flex-col gap-3" onSubmit={event => { event.preventDefault(); submit() }}
          onChange={() => setDirty(true)}>
          <fieldset disabled={busy} className="min-h-0 min-w-0 space-y-3 overflow-y-auto overscroll-contain pr-1">
            {action.type === 'direct' && (
              <>
                {!action.beatId && targets.some(item => item.script) && (
                  <p className="text-xs text-amber-200">本次会重新制作并替换后续已单独生成的脚本。</p>
                )}
                <div className="grid grid-cols-2 gap-3">
                  <label className={field}>
                    <span>每段时长上限（秒）</span>
                    <Input type="number" min={1} placeholder="不限" value={maxSeconds} onChange={e => setMaxSeconds(e.target.value)} />
                  </label>
                  <label className={field}>
                    <span>每段参考图上限（张）</span>
                    <Input type="number" min={0} placeholder="不限" value={limit} onChange={e => setLimit(e.target.value)} />
                  </label>
                </div>
                <div className="flex flex-wrap items-baseline justify-between gap-2 text-xs">
                  <p className="text-zinc-400">每段按点选顺序从 @图片1 编号，未选图的资产用文字描述。</p>
                  {selectedCount > 0 && <Button variant="ghost" size="sm" onClick={() => {
                    setReferences(Object.fromEntries(targets.map(({ beat }) => [beat.id, []])))
                    setDirty(true)
                  }}>清空选图</Button>}
                </div>
                {targets.map(({ beat: item }) => {
                  const images = beatImages(item, board.images)
                  const selected = references[item.id]
                  return (
                    <section key={item.id} className="rounded-xl border border-white/[0.08] bg-white/[0.02] p-3 text-xs">
                      <div className="flex flex-wrap items-center gap-2">
                        <strong className="font-medium text-zinc-100">{item.title}</strong>
                        <span className="text-zinc-400">{item.durationSeconds} 秒</span>
                        <span className="ml-auto text-zinc-400">{selected.length ? '已选 ' + selected.length + ' 张' : '纯文字'}</span>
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
                                  setReferences({ ...references, [item.id]: toggleImage(selected, image.artifactId) })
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
          {(conflict || error) && <p role="alert" className="break-words text-xs text-red-300">{conflict || error}</p>}
          <DialogFooter>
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
