import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { RotateCcw } from 'lucide-react'
import { screenplayApi, type ChapterProduction } from '@/api/screenplayApi'
import { getErrorMessage } from '@/lib/errors'
import ScreenplayPanel from './ScreenplayPanel'
import { Button } from './ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from './ui/dialog'

interface Props {
  api: ReturnType<typeof screenplayApi>
  chapterId: number
  state: ChapterProduction
  disabled: boolean
  busy: boolean
  onRestore: (id: number) => void
  onClose: () => void
}

export default function ScreenplayHistory({ api, chapterId, state, disabled, busy, onRestore, onClose }: Props) {
  const [selected, setSelected] = useState<number>()
  const editions = useQuery({
    queryKey: ['projects', 'script-editions', chapterId, state.editionNumber],
    queryFn: api.editions,
  })
  const previous = editions.data?.filter(item => !item.current) ?? []
  const edition = previous.find(item => item.id === selected) ?? previous[0]
  const script = useQuery({
    queryKey: ['projects', 'script-edition', chapterId, edition?.id],
    queryFn: () => api.edition(edition.id),
    enabled: Boolean(edition),
  })
  const failure = editions.isError ? editions : script.isError ? script : null
  const sameSource = edition?.sourceRevision === state.sourceRevision
  return (
    <Dialog open onOpenChange={open => { if (!open && !busy) onClose() }}>
      <DialogContent className="max-w-2xl" closeLabel="关闭">
        <DialogHeader>
          <DialogTitle>历史稿</DialogTitle>
          <DialogDescription>最新优化稿为 v{state.editionNumber}。恢复时会另存为新版本，已有稿件会保留。</DialogDescription>
        </DialogHeader>
        {edition && (
          <select aria-label="选择历史稿" value={edition.id} disabled={busy}
            className="h-9 w-full min-w-0 truncate rounded-lg border border-white/10 bg-[#19191d] px-2 text-xs"
            onChange={e => setSelected(Number(e.target.value))}>
            {previous.map(item => (
              <option key={item.id} value={item.id}>
                v{item.editionNumber} · {item.edited ? '手动编辑' : item.model || 'AI 编剧'} · {new Date(item.createdAt).toLocaleString()}
              </option>
            ))}
          </select>
        )}
        {failure ? (
          <Button variant="ghost" size="sm" onClick={() => void failure.refetch()}>{getErrorMessage(failure.error)} · 重新读取</Button>
        ) : script.data ? (
          <div className="min-h-0 space-y-3 overflow-y-auto overscroll-contain">
            <p className="whitespace-pre-wrap break-words text-xs leading-relaxed text-zinc-400">{script.data.synopsis}</p>
            <ScreenplayPanel script={script.data} />
          </div>
        ) : <p role="status" className="text-xs text-zinc-400">{editions.isLoading || edition ? '正在读取历史稿…' : '暂无历史稿'}</p>}
        <DialogFooter>
          {edition && !sameSource && <p className="mr-auto text-xs text-amber-200">对应的原文版本不同，仅可查看。</p>}
          <Button variant="secondary" disabled={busy} onClick={onClose}>关闭</Button>
          {state.canEdit && (
            <Button disabled={disabled || !sameSource || !script.data || !!failure || state.analysis.status !== 'COMPLETED'}
              onClick={() => onRestore(edition.id)}><RotateCcw size={13} />恢复此稿</Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
