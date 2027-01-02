import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Frame, ImageIcon, LoaderCircle, Palette, Plus, RefreshCw, Save, Search, Trash2 } from 'lucide-react'
import { Tabs } from 'radix-ui'
import {
  deleteSystemArtStyle, getSystemArtStyles, saveSystemArtStyle,
  type ArtStyleInput, type ArtStylePreset,
} from '@/api/systemConfigApi'
import ImageInput from '@/components/ImageInput'
import MediaImage from '@/components/MediaImage'
import { useWorkspaceConfirm } from '@/components/WorkspaceConfirmDialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Switch } from '@/components/ui/switch'
import { Textarea } from '@/components/ui/textarea'
import { PROJECT_LIMITS } from '@/constants/project'
import { getErrorMessage } from '@/lib/errors'
import { queryKeys } from '@/lib/queryClient'
import { cn } from '@/lib/utils'
import { toast } from '@/stores/toastStore'
import AdminImageViews from './AdminImageViews'

const promptFields = [
  { key: 'imagePromptZh', label: '生图画风提示词', placeholder: '角色、场景和道具共用。描述媒介、线条、上色与写实程度，避免限定背景或机位。' },
  { key: 'sheetStylePromptZh', label: '白底设定图补充', placeholder: '记录白底设定图的表现细节，供手写提示词时参考。' },
  { key: 'negativePromptZh', label: '画风排除项', placeholder: '填写容易造成画风偏差的元素，例如过重描边、塑料光泽。' },
] as const

function toInput(preset?: ArtStylePreset): ArtStyleInput {
  return {
    name: preset?.name ?? '',
    description: preset?.description ?? '',
    referenceImagePath: preset?.referenceImagePath ?? '',
    imagePromptZh: preset?.imagePromptZh ?? '',
    sheetStylePromptZh: preset?.sheetStylePromptZh ?? '',
    negativePromptZh: preset?.negativePromptZh ?? '',
    sortOrder: preset?.sortOrder ?? 0,
    enabled: preset?.enabled ?? true,
  }
}

export default function AdminSystemConfig({ accessToken }: { accessToken: string }) {
  return (
    <Tabs.Root defaultValue="styles" className="mx-auto w-full max-w-[1320px] space-y-4 px-1 pb-10 text-[13px] animate-studio-fade">
      <header className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-[19px] font-semibold tracking-tight text-zinc-50">系统配置</h1>
        <Tabs.List aria-label="系统配置" className="flex gap-1 rounded-xl border border-white/[0.08] bg-[#111113] p-1">
          <Tabs.Trigger value="styles" asChild>
            <Button variant="ghost" size="sm" className="data-[state=active]:bg-white data-[state=active]:text-black">
              <Palette size={14} />画面媒介
            </Button>
          </Tabs.Trigger>
          <Tabs.Trigger value="views" asChild>
            <Button variant="ghost" size="sm" className="data-[state=active]:bg-white data-[state=active]:text-black">
              <Frame size={14} />图片视图模板
            </Button>
          </Tabs.Trigger>
        </Tabs.List>
      </header>
      <Tabs.Content value="styles" forceMount className="space-y-4 data-[state=inactive]:hidden">
        <ArtStyleSettings accessToken={accessToken} />
      </Tabs.Content>
      <Tabs.Content value="views">
        <AdminImageViews accessToken={accessToken} />
      </Tabs.Content>
    </Tabs.Root>
  )
}

function ArtStyleSettings({ accessToken }: { accessToken: string }) {
  const client = useQueryClient()
  const confirm = useWorkspaceConfirm()
  const [search, setSearch] = useState('')
  const [selected, setSelected] = useState<string>()
  const [draft, setDraft] = useState<ArtStyleInput>()
  const [uploading, setUploading] = useState(false)
  const queryKey = ['admin-art-styles', accessToken]
  const query = useQuery({ queryKey, queryFn: () => getSystemArtStyles(accessToken), staleTime: 0 })
  const items = query.data ?? []
  const creating = selected === ''
  const current = creating ? undefined : items.find(item => item.key === selected) ?? items[0]
  const form = draft ?? toInput(current)
  const filtered = items.filter(item => (item.name + ' ' + (item.description ?? '')).toLowerCase().includes(search.trim().toLowerCase()))
  const update = (patch: Partial<ArtStyleInput>) => setDraft(previous => ({ ...(previous ?? toInput(current)), ...patch }))

  const mutation = useMutation({
    mutationFn: async (action: 'save' | 'delete') => {
      if (action === 'delete' && current) {
        await deleteSystemArtStyle(accessToken, current.key)
        return null
      }
      return saveSystemArtStyle(accessToken, current?.key, form)
    },
    onSuccess: async result => {
      await client.invalidateQueries({ queryKey })
      void client.invalidateQueries({ queryKey: ['art-style-presets'] })
      void client.invalidateQueries({ queryKey: ['studio-style'] })
      void client.invalidateQueries({ queryKey: ['style-board'] })
      void client.invalidateQueries({ queryKey: queryKeys.projects.all })
      setSelected(result?.key)
      setDraft(undefined)
      setSearch('')
      toast.success(result ? '画面媒介已保存' : '画面媒介已删除')
    },
    onError: error => toast.error(getErrorMessage(error)),
  })
  const busy = uploading || mutation.isPending
  const canDiscard = () => !draft || confirm({
    title: '放弃未保存的修改？', message: '当前画面媒介的修改尚未保存。', confirmLabel: '放弃修改',
  })

  const select = async (key: string) => {
    if (key === current?.key || !await canDiscard()) return
    setSelected(key)
    setDraft(key ? undefined : { ...toInput(), sortOrder: (items.at(-1)?.sortOrder ?? 0) + 10 })
  }

  const remove = async () => {
    if (!current || !await confirm({
      title: '删除画面媒介？', message: '将永久删除「' + current.name + '」。已有项目使用时只能停用。',
      confirmLabel: '删除', danger: true,
    })) return
    mutation.mutate('delete')
  }

  return (
    <>
      <header className="flex flex-wrap items-center justify-between gap-3 border-b border-white/[0.08] pb-3">
        <p className="text-xs text-zinc-400">已启用 {items.filter(item => item.enabled).length} / {items.length} · 所有项目共用，资产生图时可锁定项目画风。</p>
        <div className="flex gap-2">
          <Button size="sm" variant="secondary" disabled={busy || query.isFetching}
            onClick={async () => {
              if (!await canDiscard()) return
              setDraft(undefined)
              if (creating) setSelected(undefined)
              void query.refetch()
            }}>
            <RefreshCw size={14} className={cn(query.isFetching && 'animate-spin')} />刷新
          </Button>
          <Button size="sm" disabled={busy || creating || !query.data} onClick={() => void select('')}>
            <Plus size={14} />新增媒介
          </Button>
        </div>
      </header>

      {query.isError && <p role="alert" className="text-xs text-red-300">{getErrorMessage(query.error)}</p>}
      {query.isPending && <LoaderCircle className="mx-auto mt-12 animate-spin text-zinc-400" />}
      {query.data && <div className="grid grid-cols-1 gap-5 lg:grid-cols-[272px_minmax(0,1fr)]">
        <aside className="flex max-h-64 min-w-0 flex-col gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-3 lg:sticky lg:top-0 lg:max-h-[calc(100vh-225px)] lg:self-start">
          <div className="relative">
            <Search size={13} className="absolute top-1/2 left-2.5 -translate-y-1/2 text-zinc-500" />
            <Input aria-label="搜索画面媒介" placeholder="搜索名称或描述" value={search}
              onChange={e => setSearch(e.target.value)} className="h-8 bg-[#16161a] pl-8 text-xs" />
          </div>
          <div className="min-h-0 space-y-1 overflow-y-auto">
            {creating && <div className="truncate rounded-xl border border-white/15 bg-white/[0.08] p-3 text-xs">
              {form.name || '新画面媒介'} <span className="ml-1 text-amber-300">未保存</span>
            </div>}
            {filtered.map(item => (
              <button key={item.key} type="button" disabled={busy} aria-pressed={current?.key === item.key}
                onClick={() => void select(item.key)}
                className="flex w-full cursor-pointer items-center gap-3 rounded-xl border border-transparent p-2 text-left hover:bg-white/[0.04] aria-pressed:border-white/[0.18] aria-pressed:bg-white/[0.09]">
                <span className="grid h-10 w-14 shrink-0 place-items-center overflow-hidden rounded-lg bg-zinc-900">
                  <MediaImage src={item.previewUrl || item.referenceImagePath} className="size-full object-cover"
                    fallback={<ImageIcon size={16} className="text-zinc-600" />} />
                </span>
                <span className="min-w-0 flex-1">
                  <strong className="block truncate text-xs font-medium text-zinc-100" title={item.name}>{item.name}</strong>
                  <span className="mt-1 flex items-center gap-1.5 text-[11px] text-zinc-400">
                    <span className={cn('size-1.5 rounded-full', item.enabled ? 'bg-emerald-400' : 'bg-zinc-600')} />
                    {item.enabled ? '已启用' : '已停用'} · 排序 {item.sortOrder}
                  </span>
                </span>
              </button>
            ))}
            {!filtered.length && <p className="py-5 text-center text-xs text-zinc-500">{search ? '没有匹配的媒介' : '暂无画面媒介'}</p>}
          </div>
        </aside>
        {(current || creating) ? (
          <form className="min-w-0 space-y-4" onSubmit={e => { e.preventDefault(); if (!busy && draft) mutation.mutate('save') }}>
            <div className="sticky top-0 z-10 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] px-5 py-4">
              <h3 className="min-w-0 truncate text-sm font-medium text-zinc-100">
                {current?.name ?? '新增画面媒介'}
                {draft && <span className="ml-2 text-[11px] text-amber-300">未保存</span>}
              </h3>
              <div className="flex items-center gap-2">
                {current && <Button variant="ghost" size="sm" className="text-red-300" disabled={busy} onClick={() => void remove()}>
                  <Trash2 size={14} />删除
                </Button>}
                {draft && <Button variant="secondary" size="sm" disabled={busy}
                  onClick={() => { setDraft(undefined); if (creating) setSelected(undefined) }}>取消</Button>}
                <Button size="sm" type="submit" disabled={busy || !draft || !form.name.trim() || !form.imagePromptZh.trim()}>
                  {busy ? <LoaderCircle size={14} className="animate-spin" /> : <Save size={14} />}保存配置
                </Button>
              </div>
            </div>
            <fieldset disabled={mutation.isPending} className="min-w-0 space-y-5 rounded-2xl border border-white/[0.08] bg-[#111113] p-5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h4 className="font-medium text-zinc-100">基础信息</h4>
                <Label className="flex items-center gap-2 text-xs">
                  允许项目选用
                  <Switch aria-label="允许项目选用" checked={form.enabled} onCheckedChange={enabled => update({ enabled })} />
                </Label>
              </div>
              {!form.enabled && <p className="text-xs text-amber-200">停用后，已选择此媒介的项目仍可继续使用。</p>}
              <div className="grid gap-4 xl:grid-cols-[minmax(0,1fr)_270px]">
                <div className="space-y-3">
                  <div className="grid grid-cols-[minmax(0,1fr)_96px] gap-3">
                    <div className="space-y-1.5">
                      <Label htmlFor="style-name" className="text-xs">媒介名称</Label>
                      <Input required id="style-name" placeholder="例如，2D 剪纸" value={form.name}
                        maxLength={PROJECT_LIMITS.artStyle} onChange={e => update({ name: e.target.value })} />
                    </div>
                    <div className="space-y-1.5">
                      <Label htmlFor="style-order" className="text-xs">排序</Label>
                      <Input id="style-order" type="number" min={0} title="数值越小，显示越靠前" required value={form.sortOrder}
                        onChange={e => update({ sortOrder: Number(e.target.value) })} />
                    </div>
                  </div>
                  <div className="space-y-1.5">
                    <Label htmlFor="style-description" className="text-xs">媒介描述</Label>
                    <Textarea id="style-description" value={form.description} rows={3} maxLength={PROJECT_LIMITS.artStyleDescription}
                      placeholder="介绍视觉特点，方便用户在项目设置中选择。" onChange={e => update({ description: e.target.value })} />
                  </div>
                </div>
                <ImageInput key={current?.key ?? 'create'} accessToken={accessToken} compact label={<span className="text-xs">示例图（可选，仅预览）</span>}
                  value={form.referenceImagePath ?? ''} uploadSubDir="art-style-references" maxLength={PROJECT_LIMITS.artStyleImageUrl}
                  previewUrl={form.referenceImagePath === current?.referenceImagePath ? current?.previewUrl : undefined}
                  onUploadingChange={setUploading} onChange={referenceImagePath => update({ referenceImagePath })} />
              </div>
              <div className="space-y-1 border-t border-white/[0.08] pt-4">
                <h4 className="font-medium text-zinc-100">画面风格设置</h4>
                <p className="text-xs leading-relaxed text-zinc-400">项目可单独覆盖画面指导。生图时按编辑器原文提交，示例图仅供预览。</p>
              </div>
              {promptFields.map(field => (
                <div className="space-y-1.5" key={field.key}>
                  <div className="flex items-center justify-between gap-2">
                    <Label htmlFor={field.key} className="text-xs">{field.label}</Label>
                    <span className="text-[11px] tabular-nums text-zinc-500">{form[field.key]?.length ?? 0}/{PROJECT_LIMITS.artStyleImagePrompt}</span>
                  </div>
                  <Textarea id={field.key} required={field.key === 'imagePromptZh'} value={form[field.key]} rows={3}
                    className="min-h-16 resize-y text-xs leading-relaxed" maxLength={PROJECT_LIMITS.artStyleImagePrompt}
                    placeholder={field.placeholder} onChange={e => update({ [field.key]: e.target.value })} />
                </div>
              ))}
            </fieldset>
          </form>
        ) : <p className="py-12 text-center text-xs text-zinc-400">点击「新增媒介」开始配置。</p>}
      </div>}
    </>
  )
}
