import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, History, ImagePlus, Palette } from 'lucide-react'
import { listProjectReferenceVisuals } from '@/api/projectAssetApi'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { studioApi, type StyleSample, type StyleSlot } from '@/api/studioApi'
import { getErrorMessage } from '@/lib/errors'
import { cn } from '@/lib/utils'
import { toast } from '@/stores/toastStore'
import type { ProjectOverviewAssetItem } from '@/types/project'
import { Button } from './ui/button'
import { Dialog, DialogTitle, DrawerContent } from './ui/dialog'
import { boardKey, useStudioStyleQuery, useStyleBoard } from './useImagePrompt'
import { confirmedSamples, slotFor, styleSlots } from './imageStyle'
import StyleCheck from './StyleCheck'
import StyleTrial from './StyleTrial'
import WorkspaceSelect from './WorkspaceSelect'

const slots = Object.keys(styleSlots) as StyleSlot[]
const guidance: Record<StyleSlot, string> = {
  CHARACTER: '核对面部、发丝与衣褶的线条，确认角色辨识度。',
  SCENE: '对照人物笔触，检查远近层次、材质细节与明暗过渡。',
  PROP: '检查物体边缘、纹饰和材质反光能否融入同一画面。',
  FUSION: '可选用已采纳的角色和场景作为参考，检查人物是否融入光照与环境。',
}

interface Props {
  token: string
  project: number | string
  ratio?: string | null
  assets: ProjectOverviewAssetItem[]
  close: () => void
  edit: () => void
}

export default function StyleBoardDrawer({ token, project, ratio, assets, close, edit }: Props) {
  const [slot, setSlot] = useState<StyleSlot>('CHARACTER')
  const [version, setVersion] = useState<number>()
  const [draft, setDraft] = useState<Partial<Record<StyleSlot, StyleSample>>>()
  const client = useQueryClient()
  const { data: art } = useStudioStyleQuery(token, project)
  const board = useStyleBoard(token, project)
  const library = useQuery({ queryKey: ['frame-library', project], queryFn: () => listProjectReferenceVisuals(token, project), staleTime: 0 })
  const editions = board.data?.editions ?? []
  const latest = editions[0]
  const history = editions.find(e => e.version === version)
  const selected = history?.samples ?? draft ?? confirmedSamples(board.data)
  const choices = (library.data ?? []).filter(v => v.artifactId && slotFor(v.assetKind, v.visualKind) === slot)
  const previews = { ...board.data?.previews }
  for (const option of library.data ?? []) if (option.artifactId) previews[option.artifactId] = option.previewUrl
  const current = selected[slot]
  const samples = Object.values(selected)
  const confirmed = !board.data?.changed && latest?.confirmed
  const stale = !history && library.data ? slots.filter(key => {
    const sample = selected[key]
    return sample && !library.data.some(v => v.visualId === sample.visualId && v.artifactId === sample.artifactId)
  }) : []
  const unchanged = confirmed && slots.every(key => selected[key]?.artifactId === latest.samples[key]?.artifactId)
  const confirm = useMutation({
    mutationFn: () => studioApi(token, project).confirmStyle(latest?.version ?? 0,
      Object.fromEntries(Object.entries(selected).map(([key, sample]) => [key, sample.artifactId]))),
    onSuccess: data => {
      client.setQueryData(boardKey(project), data)
      setDraft(undefined)
      toast.success('已确认项目画风 V' + data.editions[0].version)
    },
    onError: e => toast.error(getErrorMessage(e)),
  })
  function select(id: number | '') {
    const option = choices.find(v => v.artifactId === id)
    const next = { ...selected }
    if (option?.artifactId) next[slot] = { visualId: option.visualId, artifactId: option.artifactId,
      name: option.assetName + ' · ' + option.visualName }
    else delete next[slot]
    setDraft(next)
  }

  return <Dialog open onOpenChange={open => { if (!open) close() }}>
    <DrawerContent className="max-w-[780px] gap-0 p-0" closeLabel="关闭画风试制">
      <header className="flex items-center gap-3 border-b border-white/10 px-5 py-4 pr-14">
        <Palette size={18} className="text-amber-300" />
        <DialogTitle className="text-base font-semibold">画风试制与样板</DialogTitle>
        <span className="text-xs text-zinc-400">{samples.length} / {slots.length} 张</span>
      </header>
      <div className="min-h-0 flex-1 space-y-4 overflow-y-auto p-4 text-xs sm:p-5">
        {(board.error || library.error) && <p role="alert" className="text-amber-200">{getErrorMessage(board.error || library.error)}</p>}
        <div className="flex flex-wrap items-center gap-2">
          <History size={14} className="text-zinc-500" />
          <WorkspaceSelect<number | ''> className="min-w-0 flex-1" label="画风历史" value={version ?? ''}
            options={[{ value: '', label: '当前项目 · ' + (board.data?.changed ? '预设已变化' : latest ? 'V' + latest.version + (confirmed ? ' 已确认' : ' 待试制') : '待设置') },
              ...editions.map(e => ({ value: e.version, label: 'V' + e.version + ' · ' + (e.style?.name ?? '自定义') + (e.confirmed ? ' · 已确认' : ' · 未确认'),
                description: e.createdAt?.slice(0, 16).replace('T', ' ') }))]}
            onChange={v => setVersion(v || undefined)} />
          {!history && <Button type="button" size="sm" variant="secondary" onClick={edit}>编辑画风</Button>}
        </div>
        <p className="max-h-32 overflow-auto break-words rounded-lg border border-white/10 bg-black/20 p-3 leading-5 text-zinc-300">
          {(history ? history.header : art?.style) || '请先在项目设置中选择画面媒介或填写生图画风提示词。'}
        </p>
        <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          {slots.map(key => {
            const sample = selected[key]
            const url = sample && previews[sample.artifactId]
            return <button key={key} type="button" aria-pressed={slot === key} onClick={() => setSlot(key)}
              className={cn('min-w-0 overflow-hidden rounded-xl border bg-[#0c0c0f] text-left transition-colors',
                slot === key ? 'border-amber-300/60' : 'border-white/10 hover:border-white/30')}>
              <div className="grid aspect-[5/4] place-items-center overflow-hidden">
                {url ? <img className="h-full min-h-0 w-full object-contain" src={resolveMediaUrl(url)} alt={sample.name} />
                  : <ImagePlus size={22} className="text-zinc-600" />}
              </div>
              <div className="space-y-1 bg-white/[0.04] p-2.5">
                <div className="flex items-center justify-between font-medium">{styleSlots[key]}{url && <Check size={13} className="text-emerald-300" />}</div>
                <p className={cn('truncate text-[11px]', stale.includes(key) ? 'text-amber-200' : 'text-zinc-500')}>
                  {stale.includes(key) ? '需重选 · ' : ''}{sample?.name ?? '未选择'}
                </p>
              </div>
            </button>
          })}
        </div>
        <div className="space-y-3 rounded-xl border border-white/10 bg-white/[0.02] p-3.5">
          <div className="flex items-center justify-between">
            <h3 className="font-semibold text-zinc-100">{styleSlots[slot]}样板</h3>
            {current && previews[current.artifactId] && <a target="_blank" rel="noreferrer" className="text-zinc-300 hover:text-white"
              href={resolveMediaUrl(previews[current.artifactId])}>查看原图 ↗</a>}
          </div>
          <p className="leading-5 text-zinc-400">{guidance[slot]}</p>
          {!history && <>
            <WorkspaceSelect<number | ''> label="选择已采纳的图片" value={current?.artifactId ?? ''}
              disabled={confirm.isPending} onChange={select} placeholder={current?.name}
              options={[{ value: '', label: '不指定样板' }, ...choices.map(v => ({
                value: v.artifactId!, label: v.assetName + ' · ' + v.visualName,
              }))]} />
            {stale.includes(slot) && <p className="text-amber-200">这张图已不在当前采纳列表。请重新选择或取消指定。</p>}
          </>}
          {current && samples.length > 1 && <StyleCheck key={current.artifactId} token={token} project={project}
            preferred={slot} options={samples} previews={previews} artifactId={current.artifactId} readOnly={!!history} />}
        </div>
        {!history && <section className="space-y-2 rounded-xl border border-white/10 p-3.5">
          <h3 className="font-medium">试制{styleSlots[slot]}图</h3>
          <p className="leading-5 text-zinc-400">选择章节资产，上传或生成一张图。采纳后即可在上方选择为样板。</p>
          <StyleTrial key={slot} token={token} project={project} slot={slot} ratio={ratio} assets={assets} samples={selected}
            refresh={() => { void library.refetch() }} />
        </section>}
      </div>
      <footer className="flex flex-wrap items-center justify-between gap-3 border-t border-white/10 px-5 py-4">
        <p className="text-[11px] text-zinc-400">{history ? '历史版本仅供查看。' : stale.length
          ? '请重新选择或取消指定' + stale.map(key => styleSlots[key]).join('、') + '样板。'
          : '确认后推荐同类样板，不会自动发送图片或重新生成。'}</p>
        {history ? <Button size="sm" variant="secondary" onClick={() => setVersion(undefined)}>返回当前画风</Button>
          : <Button size="sm" disabled={!art?.style || !samples.length || !board.data || confirm.isPending || !!stale.length || unchanged}
            onClick={() => confirm.mutate()}>{confirm.isPending ? '正在保存…' : unchanged ? '已确认' : confirmed ? '确认为新版本' : '确认画风与样板'}</Button>}
      </footer>
    </DrawerContent>
  </Dialog>
}
