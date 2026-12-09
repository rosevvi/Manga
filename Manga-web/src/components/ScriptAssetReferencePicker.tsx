import { useState } from 'react'
import { Check } from 'lucide-react'
import ChapterAssetImage from './ChapterAssetImage'
import { CHAPTER_IMAGE_LIMITS, type ChapterImageGroup } from './scriptChapterAssetImages'
import {
  Dialog,
  DialogDescription,
  DialogTitle,
  DrawerContent,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

interface ScriptAssetReferencePickerProps {
  assetName: string
  groups: ChapterImageGroup[]
  selectedIds: number[]
  onClose: () => void
  onConfirm: (selectedIds: number[]) => void
}

/** 在当前资产的图片分组中多选参考图，确认后回写详情抽屉。 */
export default function ScriptAssetReferencePicker({
  assetName,
  groups,
  selectedIds,
  onClose,
  onConfirm,
}: ScriptAssetReferencePickerProps) {
  const [selection, setSelection] = useState<Set<number>>(() => new Set(selectedIds))

  const toggle = (id: number) => setSelection((previous) => {
    const next = new Set(previous)
    if (next.has(id)) next.delete(id)
    else next.add(id)
    return next
  })

  return (
    <Dialog open onOpenChange={(open) => { if (!open) onClose() }}>
      <DrawerContent
        closeLabel="关闭参考图选择"
        overlayClassName="z-[130]"
        className="z-[135] max-w-[500px] p-0"
      >
        <header className="shrink-0 border-b border-white/[0.08] px-5 py-3.5 pr-12">
          <DialogTitle className="text-[15px] font-semibold text-zinc-50">选择参考图</DialogTitle>
          <DialogDescription className="mt-0.5 text-xs">{assetName}</DialogDescription>
        </header>

        <div className="min-h-0 flex-1 space-y-4 overflow-y-auto px-5 py-4">
          {groups.length ? groups.map((group) => (
            <section key={group.id} className="space-y-2">
              <h3 className="text-xs font-semibold text-zinc-300">{group.title}</h3>
              <div className="grid grid-cols-3 gap-2.5">
                {group.images.map((image) => {
                  const active = selection.has(image.id)
                  const disabled = !active && selection.size >= CHAPTER_IMAGE_LIMITS.references
                  return (
                    <button
                      key={image.id}
                      type="button"
                      aria-pressed={active}
                      disabled={disabled}
                      onClick={() => toggle(image.id)}
                      className={cn(
                        'flex cursor-pointer flex-col gap-1.5 rounded-xl border p-1.5 text-left transition-all disabled:cursor-not-allowed disabled:opacity-45',
                        active
                          ? 'border-white/60 bg-white/[0.08]'
                          : 'border-white/[0.08] bg-[#16161a] hover:border-white/[0.2]',
                      )}
                    >
                      <span className="relative grid aspect-square w-full place-items-center overflow-hidden rounded-lg bg-[#0d0d10]">
                        <ChapterAssetImage preview={image.preview} />
                        {active && (
                          <span className="absolute right-1.5 top-1.5 inline-flex h-5 w-5 items-center justify-center rounded-full bg-white text-zinc-950 shadow">
                            <Check size={11} aria-hidden="true" />
                          </span>
                        )}
                      </span>
                      <span className="truncate text-[11px] text-zinc-200">{image.label}</span>
                    </button>
                  )
                })}
              </div>
            </section>
          )) : (
            <p className="py-6 text-center text-xs text-zinc-500">当前对象暂无可选的其他图片。</p>
          )}
        </div>

        <footer className="flex shrink-0 items-center justify-end gap-2 border-t border-white/[0.08] bg-[#111113] px-5 py-3.5">
          <small className="mr-auto text-xs text-zinc-400">已选 {selection.size} 张</small>
          <Button variant="secondary" size="sm" onClick={onClose}>取消</Button>
          <Button size="sm" onClick={() => { onConfirm([...selection]); onClose() }}>确认选择</Button>
        </footer>
      </DrawerContent>
    </Dialog>
  )
}
