import { useState } from 'react'
import { Image as ImageIcon } from 'lucide-react'
import { adoptShotAssetImage, getShotAssetImage, listChapterAssets } from '@/api/projectAssetApi'
import ChapterAssetImage from './ChapterAssetImage'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

interface StoryboardAssetImageProps {
  accessToken: string
  projectId: number | string
  shot: any
  onAdopted: () => void | Promise<void>
}

/** 从镜头所属章节选择资产图并保存为参考图（shadcn Dialog）。 */
export default function StoryboardAssetImage({
  accessToken,
  projectId,
  shot,
  onAdopted,
}: StoryboardAssetImageProps) {
  const [open, setOpen] = useState(false)
  const [chooser, setChooser] = useState<{ context: any; assets: any[] } | null>(null)
  const [selected, setSelected] = useState<any>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const read = async () => {
    setChooser(null); setSelected(null); setError('')
    try {
      const [items, context] = await Promise.all([
        listChapterAssets(accessToken, projectId, shot.chapterId),
        getShotAssetImage(accessToken, projectId, shot.id),
      ])
      setChooser({
        context,
        assets: items
          .map((item: any) => ({ ...item, visuals: item.visuals.filter((visual: any) => visual.previewUrl) }))
          .filter((item: any) => item.visuals.length),
      })
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    }
  }

  const close = () => {
    if (!busy) setOpen(false)
  }

  const adopt = async () => {
    if (!selected || !chooser) return
    setBusy(true); setError('')
    try {
      await adoptShotAssetImage(accessToken, projectId, shot.id, {
        visualId: selected.id,
        artifactId: selected.currentArtifactId,
        expectedProjectRevision: chooser.context.projectRevision,
      })
      setOpen(false)
      void onAdopted()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="border-t border-white/[0.07] pt-3.5">
      <Button
        variant="secondary"
        size="sm"
        disabled={!shot.chapterId}
        title="从镜头所属章节选择资产图"
        onClick={() => { setOpen(true); void read() }}
      >
        <ImageIcon size={14} />
        <span>选择资产参考图</span>
      </Button>

      <Dialog open={open} onOpenChange={(next) => { if (!next) close() }}>
        <DialogContent closeLabel="关闭资产参考图选择" className="max-w-[560px] p-6">
          <DialogHeader className="border-b border-white/[0.08] pb-3">
            <DialogTitle>选择资产参考图</DialogTitle>
            <DialogDescription>{shot.title}</DialogDescription>
          </DialogHeader>

          <div className="max-h-[55vh] space-y-4 overflow-y-auto py-1">
            {chooser?.assets.map((item) => (
              <section key={item.id} className="space-y-2">
                <h3 className="text-xs font-semibold text-zinc-300">{item.fields.displayName}</h3>
                <div className="grid grid-cols-3 gap-2.5 sm:grid-cols-4">
                  {item.visuals.map((visual: any) => {
                    const active = selected?.id === visual.id
                    return (
                      <button
                        key={visual.id}
                        type="button"
                        aria-pressed={active}
                        onClick={() => setSelected(visual)}
                        className={cn(
                          'flex cursor-pointer flex-col gap-1.5 rounded-xl border p-1.5 text-left transition-all',
                          active
                            ? 'border-white/60 bg-white/[0.08]'
                            : 'border-white/[0.08] bg-[#16161a] hover:border-white/[0.2]',
                        )}
                      >
                        <span className="relative grid aspect-square w-full place-items-center overflow-hidden rounded-lg bg-[#0b0b0d]">
                          <ChapterAssetImage preview={{ src: visual.previewUrl }} />
                        </span>
                        <span className="truncate text-[11px] text-zinc-200">{visual.displayName}</span>
                      </button>
                    )
                  })}
                </div>
              </section>
            ))}

            {!error && !chooser?.assets.length && (
              <p className="py-6 text-center text-xs text-zinc-500">
                {chooser ? '本章暂无已生成的资产图' : '正在读取章节资产…'}
              </p>
            )}
            {error && (
              <p role="alert" className="flex items-center justify-between gap-2 rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
                <span>{error}</span>
                <Button variant="secondary" size="sm" onClick={() => { void read() }}>重新读取</Button>
              </p>
            )}
          </div>

          <DialogFooter className="border-t border-white/[0.08] pt-3.5">
            <Button variant="secondary" disabled={busy} onClick={close}>取消</Button>
            <Button disabled={busy || !selected} onClick={() => { void adopt() }}>用作镜头参考图</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
