import { useState } from 'react'
import { BookOpen, Check, Clapperboard, Copy, Mountain, Pencil, Sparkles, UserRound } from 'lucide-react'
import type { BoardImage, BoardView } from '@/api/storyboardApi'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { toast } from '@/stores/toastStore'
import ImageLightboxDialog from './ImageLightboxDialog'
import MediaImage from './MediaImage'
import { blockKinds, sceneKinds } from './ScreenplayPanel'
import type { BoardAction } from './StoryboardDialog'
import type { BoardEntry } from './storyboardState'

const assetIcons = { SCENE: Mountain, CHARACTER: UserRound, PROP: Sparkles }
const panel = 'min-h-0 min-w-0 space-y-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-4 text-[13px] leading-relaxed [overflow-wrap:anywhere] text-zinc-200 lg:overflow-y-auto lg:overscroll-contain'
const caption = 'mb-1.5 text-xs font-medium text-zinc-400'

export default function StoryboardDetail({ entry, board, disabled, onOpen }: {
  entry: BoardEntry
  board: BoardView
  disabled: boolean
  onOpen: (action: BoardAction) => void
}) {
  const { scene, sceneIndex, beat, script } = entry
  const [preview, setPreview] = useState<BoardImage>()
  const ids = new Set(beat.blockIds)
  const locations = beat.assets.filter(item => item.kind === 'SCENE')
  const cast = beat.assets.filter(item => item.kind !== 'SCENE')
  const lines = board.source?.scenes.flatMap(item => item.content.filter(line => ids.has(line.id))) ?? []
  const copy = async () => {
    if (!script) return
    try {
      await navigator.clipboard.writeText(script.script)
      toast.success('已复制导演脚本')
    } catch { toast.error('无法写入剪贴板，请选中脚本手动复制。') }
  }
  return (
    <>
      <article aria-label="剧情段" className={panel}>
        <header className="space-y-2 border-b border-white/[0.08] pb-3">
          <div className="flex flex-wrap items-center gap-2 text-xs text-zinc-400">
            <span>第 {sceneIndex + 1} 场 · {scene.title}</span>
            <Badge>{sceneKinds[scene.realityMode]}</Badge>
            {scene.timeAndWeather}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-base font-semibold text-zinc-50">{beat.title}</h2>
            <Badge className="shrink-0 tabular-nums">{beat.durationSeconds} 秒</Badge>
            <Button size="sm" variant="secondary" className="ml-auto" disabled={disabled} onClick={() => onOpen({ type: 'edit', beat })}>
              <Pencil size={13} />编辑分镜
            </Button>
          </div>
          <p className="whitespace-pre-wrap leading-6">{beat.summary}</p>
        </header>
        <div><h3 className={caption}>叙事目的</h3>{beat.purpose}</div>
        {beat.carryOver && <div><h3 className={caption}>剧情衔接</h3>{beat.carryOver}</div>}
        {locations.length > 0 && (
          <div>
            <h3 className={caption}><Mountain size={13} className="mr-1.5 inline" />关联场景</h3>
            <p>{locations.map(item => [item.name, item.stateName].filter(Boolean).join(' · ')).join(' → ')}</p>
          </div>
        )}
        {cast.length > 0 && (
          <div>
            <h3 className={caption}>出场资产</h3>
            <div className="flex flex-wrap gap-1.5">
              {cast.map(asset => {
                const Icon = assetIcons[asset.kind]
                return (
                  <Badge key={asset.assetId + '-' + asset.variantId} className="gap-1.5 py-1 text-xs text-zinc-300">
                    <Icon size={12} className="shrink-0 text-zinc-400" />
                    {[asset.name, asset.stateName].filter(Boolean).join(' · ')}
                  </Badge>
                )
              })}
            </div>
          </div>
        )}
        {lines.length > 0 && (
          <section className="space-y-2.5 rounded-xl border border-white/[0.07] bg-[#0d0d10] p-3.5">
            <h3 className="flex items-center gap-1.5 text-xs font-medium text-zinc-400"><BookOpen size={13} />剧本片段</h3>
            {lines.map(line => line.type === 'ACTION'
              ? <p key={line.id} className="whitespace-pre-wrap">{line.text}</p>
              : <blockquote key={line.id} className="space-y-1 border-l-2 border-amber-300/25 pl-3">
                <p className="text-xs text-amber-200/90">
                  {[line.speaker, line.type !== 'DIALOGUE' && blockKinds[line.type], line.emotion].filter(Boolean).join(' · ')}
                </p>
                <p className="whitespace-pre-wrap">{line.text}</p>
              </blockquote>)}
          </section>
        )}
        <details className="space-y-3 border-t border-white/[0.07] pt-3 text-xs leading-relaxed">
          <summary className="cursor-pointer text-zinc-400 hover:text-zinc-100">本场冲突与章节概述</summary>
          {scene.coreConflict && <div><h3 className={caption}>核心冲突</h3>{scene.coreConflict}</div>}
          {scene.emotionalArc && <div><h3 className={caption}>情绪推进</h3>{scene.emotionalArc}</div>}
          {scene.exclusions.length > 0 && <div><h3 className={caption}>本场排除</h3>{scene.exclusions.join('、')}</div>}
          {board.plan?.chapterSummary && <div><h3 className={caption}>章节概述</h3>{board.plan.chapterSummary}</div>}
        </details>
      </article>
      <article aria-label="导演脚本" className={panel}>
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-white/[0.08] pb-3">
          <h2 className="flex items-center gap-2 text-sm font-semibold text-zinc-50">
            <Clapperboard size={16} />导演脚本
            {script && <Check size={14} className="text-emerald-300" />}
          </h2>
          <div className="flex flex-wrap items-center gap-1">
            {script && (
              <>
                <Button size="sm" variant="ghost" onClick={() => void copy()}><Copy size={13} />复制</Button>
                <Button size="sm" variant="ghost" disabled={disabled} onClick={() => onOpen({ type: 'script', script })}><Pencil size={13} />编辑脚本</Button>
              </>
            )}
            <Button size="sm" variant={script ? 'secondary' : 'default'} disabled={disabled}
              onClick={() => onOpen({ type: 'direct', beatId: beat.id })}>
              {script ? (script.beatIds.length > 1 ? '重做本组' : '重做本段') : '导演本段'}
            </Button>
          </div>
        </div>
        {script ? (
          <>
            {script.beatIds.length > 1 && (
              <div className="rounded-lg border border-emerald-300/15 bg-emerald-400/[0.04] px-3 py-2 text-xs leading-5">
                <p className="font-medium text-emerald-300">合并脚本 · {script.beatIds.length} 段 · {script.durationSeconds} 秒</p>
                <p className="text-zinc-400">{board.plan?.scenes.flatMap(part => part.beats.filter(item => script.beatIds.includes(item.id))
                    .map(item => part.title + ' · ' + item.title)).join(' → ')}</p>
              </div>
            )}
            {script.artifactIds.length > 0 && (
              <div className="flex flex-wrap gap-2">
                {script.artifactIds.map((id, index) => {
                  const image = board.images.find(item => item.artifactId === id)
                  return (
                    <button type="button" key={id} disabled={!image} onClick={() => setPreview(image)}
                      className="flex max-w-full cursor-pointer items-center gap-2 rounded-lg border border-white/[0.08] bg-white/[0.025] p-1.5 pr-2.5 text-left hover:border-white/30 disabled:cursor-default">
                      {image && <MediaImage src={image.url} className="size-12 shrink-0 rounded-md object-contain" />}
                      <span className="min-w-0 text-[11px] text-zinc-400">
                        <span className="block font-medium text-zinc-200">@图片{index + 1}</span>
                        {image?.name ?? (board.stale ? '旧稿参考图' : '参考图已更换')}
                      </span>
                    </button>
                  )
                })}
              </div>
            )}
            <p className="whitespace-pre-wrap leading-6">{script.script}</p>
            <div className="rounded-xl border border-white/[0.07] bg-[#0d0d10] p-3.5">
              <h3 className={caption}>结束状态</h3>
              <p className="whitespace-pre-wrap">{script.endState}</p>
            </div>
          </>
        ) : (
          <p className="text-xs leading-relaxed text-zinc-400">
            {board.currentBeatId === beat.id && board.directing?.status === 'RUNNING'
              ? '正在编排本段镜头、表演和声画时序…'
              : '点击「导演本段」可单独制作或合并相邻段，支持跨场。每条视频脚本共用时间轴和参考图，可编辑并复制到视频平台。'}
          </p>
        )}
      </article>
      {preview && <ImageLightboxDialog src={preview.url} title={preview.name} onClose={() => setPreview(undefined)} />}
    </>
  )
}
