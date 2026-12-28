import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { LoaderCircle, Pencil, Plus, RefreshCw, Trash2 } from 'lucide-react'
import {
  deleteSystemImageView, getSystemImageViews, saveSystemImageView,
  type ImageViewInput, type ImageViewPreset,
} from '@/api/systemConfigApi'
import { imageViewKinds } from '@/components/scriptChapterAssetImages'
import { useWorkspaceConfirm } from '@/components/WorkspaceConfirmDialog'
import WorkspaceSelect from '@/components/WorkspaceSelect'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Switch } from '@/components/ui/switch'
import { Textarea } from '@/components/ui/textarea'
import { getErrorMessage } from '@/lib/errors'
import { cn } from '@/lib/utils'
import { toast } from '@/stores/toastStore'

type Draft = ImageViewInput & { id?: number }

export default function AdminImageViews({ accessToken }: { accessToken: string }) {
  const client = useQueryClient()
  const confirm = useWorkspaceConfirm()
  const [kind, setKind] = useState('')
  const [draft, setDraft] = useState<Draft>()
  const queryKey = ['admin-image-views', accessToken]
  const query = useQuery({ queryKey, queryFn: () => getSystemImageViews(accessToken) })
  const items = query.data ?? []
  const visible = items.filter(item => !kind || item.visualKind === kind)
  const mutation = useMutation({
    mutationFn: async (action: Draft | number) => {
      if (typeof action === 'number') {
        await deleteSystemImageView(accessToken, action)
        return
      }
      const { id, ...input } = action
      return saveSystemImageView(accessToken, id, input)
    },
    onSuccess: async result => {
      await client.invalidateQueries({ queryKey })
      void client.invalidateQueries({ queryKey: ['image-view-presets'] })
      if (result && kind) setKind(result.visualKind)
      setDraft(undefined)
      toast.success(result ? '视图模板已保存' : '视图模板已删除')
    },
    onError: error => toast.error(getErrorMessage(error)),
  })
  const busy = mutation.isPending
  const remove = async (item: ImageViewPreset) => {
    if (await confirm({
      title: '删除视图模板？', message: '将永久删除「' + item.name + '」。已保存的图片提示词保持不变。',
      confirmLabel: '删除', danger: true,
    })) mutation.mutate(item.id)
  }
  return (
    <div className="space-y-4">
      <header className="flex flex-wrap items-center justify-between gap-3 border-b border-white/[0.08] pb-3">
        <p className="text-xs text-zinc-400">新建图片时，默认填入该类型排序最靠前的已启用模板。已保存的提示词保持不变。</p>
        <div className="flex flex-wrap items-center gap-2">
          <WorkspaceSelect label="筛选图片类型" value={kind} className="w-44"
            options={[{ value: '', label: '全部图片类型' }, ...imageViewKinds]} onChange={setKind} />
          <Button size="sm" variant="secondary" disabled={busy || query.isFetching} onClick={() => void query.refetch()}>
            <RefreshCw size={14} className={cn(query.isFetching && 'animate-spin')} />刷新
          </Button>
          <Button size="sm" disabled={busy || !query.data} onClick={() => setDraft({
            name: '', visualKind: kind || imageViewKinds[0].value, prompt: '', enabled: true,
            sortOrder: (visible.at(-1)?.sortOrder ?? 0) + 10,
          })}><Plus size={14} />新增模板</Button>
        </div>
      </header>
      {query.isError && <p role="alert" className="text-xs text-red-300">{getErrorMessage(query.error)}</p>}
      {query.isPending && <LoaderCircle className="mx-auto mt-12 animate-spin text-zinc-400" />}
      {query.data && !visible.length && <p className="py-12 text-center text-xs text-zinc-400">点击「新增模板」开始配置。</p>}
      <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-3">
        {visible.map(item => (
          <article key={item.id} className="flex min-w-0 flex-col gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
            <div className="flex items-center justify-between gap-3">
              <h2 title={item.name} className="truncate text-sm font-medium text-zinc-100">{item.name}</h2>
              <span className={cn('shrink-0 text-[11px]', item.enabled ? 'text-emerald-300' : 'text-zinc-500')}>
                {item.enabled ? '已启用' : '已停用'}
              </span>
            </div>
            <p className="line-clamp-4 whitespace-pre-wrap break-words text-xs leading-relaxed text-zinc-400">{item.prompt}</p>
            <div className="mt-auto flex items-center justify-between gap-1 border-t border-white/[0.08] pt-2">
              <span className="text-[11px] text-zinc-400">
                {imageViewKinds.find(type => type.value === item.visualKind)?.label} · 排序 {item.sortOrder}
              </span>
              <div className="flex gap-1">
                <Button size="icon" variant="ghost" aria-label={'编辑' + item.name} disabled={busy} onClick={() => setDraft(item)}><Pencil size={14} /></Button>
                <Button size="icon" variant="ghost" aria-label={'删除' + item.name} disabled={busy} onClick={() => void remove(item)}><Trash2 size={14} /></Button>
              </div>
            </div>
          </article>
        ))}
      </div>
      {draft && (
        <Dialog open onOpenChange={open => { if (!open && !busy) setDraft(undefined) }}>
          <DialogContent closeLabel="关闭" className="max-w-xl">
            <DialogTitle>{draft.id ? '编辑视图模板' : '新增视图模板'}</DialogTitle>
            <DialogDescription>用中文描述视角、构图和背景。项目画风与具体资产设定会在生图编辑器中单独展示。</DialogDescription>
            <form onSubmit={event => { event.preventDefault(); mutation.mutate(draft) }}>
              <fieldset disabled={busy} className="space-y-4">
                <div className="grid grid-cols-[minmax(0,1fr)_96px] gap-3">
                  <Label className="grid gap-2 text-xs">模板名称
                    <Input required value={draft.name} maxLength={60} onChange={e => setDraft({ ...draft, name: e.target.value })} />
                  </Label>
                  <Label className="grid gap-2 text-xs">排序
                    <Input required type="number" min={0} value={draft.sortOrder} onChange={e => setDraft({ ...draft, sortOrder: Number(e.target.value) })} />
                  </Label>
                </div>
                <div className="space-y-2">
                  <Label className="text-xs">图片类型</Label>
                  <WorkspaceSelect label="图片类型" options={imageViewKinds} value={draft.visualKind}
                    onChange={visualKind => setDraft({ ...draft, visualKind })} />
                </div>
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <Label htmlFor="view-prompt" className="text-xs">视图与构图</Label>
                    <span className="text-[11px] tabular-nums text-zinc-500">{draft.prompt.length}/2000</span>
                  </div>
                  <Textarea required id="view-prompt" maxLength={2000} rows={7} className="resize-y leading-relaxed"
                    value={draft.prompt} onChange={e => setDraft({ ...draft, prompt: e.target.value })} />
                </div>
                <div className="flex items-center justify-between">
                  <Label className="flex items-center gap-2 text-xs">
                    <Switch checked={draft.enabled} onCheckedChange={enabled => setDraft({ ...draft, enabled })} />允许项目选用
                  </Label>
                  <Button size="sm" type="submit" disabled={busy || !draft.name.trim() || !draft.prompt.trim()}>
                    {busy && <LoaderCircle size={14} className="animate-spin" />}保存模板
                  </Button>
                </div>
              </fieldset>
            </form>
          </DialogContent>
        </Dialog>
      )}
    </div>
  )
}
