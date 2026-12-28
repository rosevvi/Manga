import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { LoaderCircle, Pencil } from 'lucide-react'
import { getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import type { AssetVariant, ChapterAssetView } from './scriptChapterAssetImages'
import WorkspaceSelect from './WorkspaceSelect'
import { Button } from './ui/button'
import { Dialog, DialogContent, DialogDescription, DialogTitle } from './ui/dialog'
import { Label } from './ui/label'
import { Textarea } from './ui/textarea'

interface Props {
  asset: ChapterAssetView
  variantId: number
  onSelect: (id: number) => void
  onSave: (variant: AssetVariant) => Promise<void>
}

const evidenceSources = { SOURCE: '原文', AI: 'AI 编剧', USER: '手动编辑' }

export default function AssetVariantDetails({ asset, variantId, onSelect, onSave }: Props) {
  const [expanded, setExpanded] = useState(false)
  const [draft, setDraft] = useState<AssetVariant>()
  const variant = asset.variants.find(item => item.id === variantId)!
  const occurrences = asset.occurrences.filter(item => item.variantId === variantId)
  const clues = [...new Set([variant.clue, ...asset.sourceClues].filter(Boolean))]
  const long = variant.description.length > 140 || variant.description.split('\n').length > 5
  return (
    <section className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#141418] p-3" aria-label="视觉设定">
      <header className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex min-w-0 items-center gap-2">
          <h3 className="shrink-0 font-semibold text-zinc-100">视觉设定</h3>
          <WorkspaceSelect label="设定形态" value={variantId} className="max-w-36"
            disabled={asset.variants.length < 2} onChange={onSelect}
            options={asset.variants.map(item => ({ value: item.id, label: item.stateName }))} />
        </div>
        <Button size="sm" variant="outline" onClick={() => setDraft(variant)}>
          <Pencil size={12} />编辑视觉设定
        </Button>
      </header>
      {variant.edited && <p className="text-[11px] text-emerald-300">已手动修改</p>}
      <p className={'whitespace-pre-wrap break-words text-xs leading-relaxed text-zinc-300' + (long && !expanded ? ' line-clamp-5' : '')}>
        {variant.description || '尚未填写外观描述。'}
      </p>
      {long && <Button size="sm" variant="ghost" className="h-6 px-1 text-[11px]" aria-expanded={expanded}
        onClick={() => setExpanded(!expanded)}>{expanded ? '收起设定' : '展开设定'}</Button>}
      {variant.anchors.length > 0 && <div className="flex flex-wrap gap-1.5" aria-label="识别特征">
        {variant.anchors.map((anchor, index) => <span key={index}
          className="max-w-full break-words rounded-md bg-white/[0.06] px-2 py-1 text-[11px] text-zinc-300">{anchor}</span>)}
      </div>}
      {(variant.relation || variant.actions) && <dl className="space-y-1 text-xs leading-relaxed">
        {variant.relation && <div className="flex gap-2">
          <dt className="shrink-0 text-zinc-500">关系</dt><dd className="whitespace-pre-wrap break-words text-zinc-300">{variant.relation}</dd>
        </div>}
        {variant.actions && <div className="flex gap-2">
          <dt className="shrink-0 text-zinc-500">行为限制</dt><dd className="whitespace-pre-wrap break-words text-zinc-300">{variant.actions}</dd>
        </div>}
      </dl>}
      {(occurrences.length > 0 || clues.length > 0) && (
        <details className="space-y-2 border-t border-white/[0.08] pt-2 text-xs leading-relaxed text-zinc-400">
          <summary className="cursor-pointer hover:text-zinc-200">识别依据 · 本章出现 {occurrences.length} 处</summary>
          {clues.length > 0 && <p className="break-words">{clues.join(' · ')}</p>}
          {occurrences.map((item, index) => (
            <blockquote key={index} className="whitespace-pre-wrap break-words border-l-2 border-white/15 pl-2 text-zinc-300">
              <span className="mr-2 text-[11px] text-zinc-500">{evidenceSources[item.origin]}</span>{item.quote}
            </blockquote>
          ))}
        </details>
      )}
      {draft && <VariantEditor assetName={asset.name} variant={draft} onSave={onSave} onClose={() => setDraft(undefined)} />}
    </section>
  )
}

function VariantEditor({ assetName, variant, onSave, onClose }: {
  assetName: string
  variant: AssetVariant
  onSave: Props['onSave']
  onClose: () => void
}) {
  const [description, setDescription] = useState(variant.description)
  const [anchorText, setAnchorText] = useState(variant.anchors.join('\n'))
  const [relation, setRelation] = useState(variant.relation)
  const [actions, setActions] = useState(variant.actions)
  const anchors = anchorText.split('\n').map(line => line.trim()).filter(Boolean)
  const invalidAnchors = anchors.length > 12 || anchors.some(anchor => anchor.length > 500)
  const save = useMutation({
    mutationFn: () => onSave({ ...variant, description, anchors, relation, actions }),
    onSuccess: () => { toast.success('视觉设定已保存'); onClose() },
  })
  return (
    <Dialog open onOpenChange={open => { if (!open && !save.isPending) onClose() }}>
      <DialogContent className="max-w-2xl" closeLabel="关闭">
        <DialogTitle>{assetName} · {variant.stateName}</DialogTitle>
        <DialogDescription>修改将同步到项目内使用此形态的章节。已有图片和提示词保持不变。</DialogDescription>
        <form onSubmit={e => { e.preventDefault(); save.mutate() }}>
          <fieldset disabled={save.isPending} className="space-y-4">
            <Label className="grid gap-2 text-xs">外观描述
              <Textarea rows={8} required maxLength={12000} className="leading-relaxed" value={description}
                onChange={e => setDescription(e.target.value)} placeholder="完整写出当前形态的外观、结构和材质。" />
            </Label>
            <Label className="grid gap-2 text-xs">识别特征
              <Textarea rows={3} value={anchorText} onChange={e => setAnchorText(e.target.value)}
                placeholder="每行一项，例如左袖口的两道靛蓝补线" />
            </Label>
            {invalidAnchors && <p role="alert" className="text-xs text-amber-200">最多填写 12 项识别特征，每项不超过 500 字。</p>}
            <div className="grid gap-3 sm:grid-cols-2">
              <Label className="grid gap-2 text-xs">关系
                <Textarea rows={3} value={relation} maxLength={2000} onChange={e => setRelation(e.target.value)}
                  placeholder="本体、投影、持有者或方位关系" />
              </Label>
              <Label className="grid gap-2 text-xs">行为限制
                <Textarea rows={3} value={actions} maxLength={2000} onChange={e => setActions(e.target.value)}
                  placeholder="当前形态允许或无法做到的动作" />
              </Label>
            </div>
            {save.error && <p role="alert" className="text-xs text-red-300">{getErrorMessage(save.error)}</p>}
            <div className="flex justify-end gap-2">
              <Button size="sm" variant="secondary" onClick={onClose}>取消</Button>
              <Button size="sm" type="submit" disabled={save.isPending || invalidAnchors || !description.trim()}>
                {save.isPending && <LoaderCircle size={14} className="animate-spin" />}保存设定
              </Button>
            </div>
          </fieldset>
        </form>
      </DialogContent>
    </Dialog>
  )
}
