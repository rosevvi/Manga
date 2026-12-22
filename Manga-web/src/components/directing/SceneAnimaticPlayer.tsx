import { useEffect, useMemo, useRef, useState } from 'react'
import { BarChart3, Pause, Play, RotateCcw, Volume2, VolumeX } from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import type { SceneExperimentSummaryResponse, SceneView, ShotDirectingView } from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'

interface SceneAnimaticPlayerProps {
  scene: SceneView
  selectedShot: ShotDirectingView | null
  experimentSummary: SceneExperimentSummaryResponse | null
  onSelectShot: (shotId: number) => void
}

/**
 * 单场动态分镜预演与单镜裁切播放器：
 * 支持一键静音检验“静音叙事可读性”、按每镜已采纳视频独立 trimStartMs/trimEndMs（或静态首帧）顺序播放、
 * 实时叠加场次跨镜对白时间线，并展示 P0 各实验组量化对比。
 */
export default function SceneAnimaticPlayer({
  scene,
  selectedShot,
  experimentSummary,
  onSelectShot,
}: SceneAnimaticPlayerProps) {
  const [muted, setMuted] = useState(true)
  const [playingScene, setPlayingScene] = useState(false)
  const [activeIndex, setActiveIndex] = useState(0)
  const [sceneElapsedMs, setSceneElapsedMs] = useState(0)
  const [showExperiments, setShowExperiments] = useState(false)
  const videoRef = useRef<HTMLVideoElement>(null)

  const timelineItems = useMemo(() => {
    let cursor = 0
    return scene.shots.map((shot) => {
      const adoptedTake = shot.takes.find((t) => t.id === shot.adoptedTakeId) ?? shot.takes[0] ?? null
      const adoptedFirst = shot.frames.find((f) => f.id === shot.adoptedFirstFrameId)
        ?? shot.frames.find((f) => f.frameRole === 'FIRST')
        ?? null
      const trimStartMs = adoptedTake?.trimStartMs ?? 0
      const trimEndMs = adoptedTake?.trimEndMs ?? null
      const durationMs = trimEndMs != null && trimEndMs > trimStartMs
        ? trimEndMs - trimStartMs
        : (shot.editDurationMs ?? Math.max(2000, (shot.durationSeconds || 4) * 1000))
      const startMs = cursor
      cursor += durationMs
      return {
        shot,
        adoptedTake,
        adoptedFirst,
        trimStartMs,
        trimEndMs,
        startMs,
        endMs: cursor,
        durationMs,
      }
    })
  }, [scene.shots])

  const totalDurationMs = timelineItems.length > 0 ? timelineItems[timelineItems.length - 1].endMs : 0

  useEffect(() => {
    if (!selectedShot) return
    const idx = timelineItems.findIndex((item) => item.shot.id === selectedShot.id)
    if (idx >= 0 && !playingScene) {
      setActiveIndex(idx)
      setSceneElapsedMs(timelineItems[idx].startMs)
    }
  }, [selectedShot?.id, timelineItems, playingScene])

  const activeItem = timelineItems[activeIndex] ?? timelineItems[0] ?? null

  /** 按当前镜头独立裁切入点/出点播放整场预演。 */
  useEffect(() => {
    if (!playingScene || !activeItem) return undefined
    const timer = window.setInterval(() => {
      setSceneElapsedMs((prev) => {
        const next = prev + 100
        if (next >= activeItem.endMs) {
          if (activeIndex + 1 < timelineItems.length) {
            const nextIdx = activeIndex + 1
            setActiveIndex(nextIdx)
            onSelectShot(timelineItems[nextIdx].shot.id)
            return timelineItems[nextIdx].startMs
          }
          setPlayingScene(false)
          return activeItem.endMs
        }
        return next
      })
    }, 100)
    return () => window.clearInterval(timer)
  }, [playingScene, activeItem, activeIndex, timelineItems, onSelectShot])

  /** 切换镜头时自动定位视频到该候选自己的 trimStartMs 入点。 */
  useEffect(() => {
    const el = videoRef.current
    if (!el || !activeItem?.adoptedTake?.previewUrl) return
    const targetSec = (activeItem.trimStartMs || 0) / 1000
    if (Math.abs(el.currentTime - targetSec) > 0.25) {
      try {
        el.currentTime = targetSec
      } catch {
        // 元数据尚未就绪时由 onLoadedMetadata 负责跳转
      }
    }
    if (playingScene) {
      void el.play().catch(() => undefined)
    } else {
      el.pause()
    }
  }, [activeItem?.shot.id, activeItem?.adoptedTake?.id, activeItem?.trimStartMs, playingScene])

  /** 根据当前场次播放位置匹配跨镜头对白字幕。 */
  const activeDialogues = useMemo(() => {
    return scene.dialogues.filter((d) => {
      if (d.startOffsetMs == null) return false
      const end = d.endOffsetMs ?? d.startOffsetMs + 3500
      return sceneElapsedMs >= d.startOffsetMs && sceneElapsedMs <= end
    })
  }, [scene.dialogues, sceneElapsedMs])

  const formatRate = (rate?: number | null) => (rate == null ? '—' : `${Math.round(rate * 100)}%`)

  return (
    <section className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <h3 className="text-xs font-semibold text-zinc-100">动态分镜预演 &amp; 静音叙事核查</h3>
          <Badge variant="secondary" className="font-mono text-[10px]">
            {(sceneElapsedMs / 1000).toFixed(1)}s / {(totalDurationMs / 1000).toFixed(1)}s
          </Badge>
          {muted && <Badge variant="warning" className="text-[10px]">静音审片模式</Badge>}
        </div>
        <div className="flex items-center gap-1.5">
          <Button
            variant="secondary"
            size="sm"
            onClick={() => setMuted((v) => !v)}
            title="建议第一遍静音观看，确认仅凭画面站位与动作即可读懂冲突"
          >
            {muted ? <VolumeX size={13} /> : <Volume2 size={13} />}
            <span>{muted ? '当前静音' : '带声播放'}</span>
          </Button>
          <Button
            variant="secondary"
            size="sm"
            disabled={timelineItems.length === 0}
            onClick={() => {
              setPlayingScene(false)
              setActiveIndex(0)
              setSceneElapsedMs(0)
              if (timelineItems[0]) onSelectShot(timelineItems[0].shot.id)
            }}
          >
            <RotateCcw size={13} />
          </Button>
          <Button
            size="sm"
            disabled={timelineItems.length === 0}
            onClick={() => setPlayingScene((v) => !v)}
          >
            {playingScene ? <Pause size={13} /> : <Play size={13} />}
            <span>{playingScene ? '暂停预演' : '整场预演'}</span>
          </Button>
          <Button variant="secondary" size="sm" onClick={() => setShowExperiments((v) => !v)}>
            <BarChart3 size={13} />
            <span>P0 对照报表</span>
          </Button>
        </div>
      </div>

      <div className="relative aspect-video w-full overflow-hidden rounded-lg border border-white/[0.08] bg-black">
        {activeItem?.adoptedTake?.previewUrl ? (
          <video
            ref={videoRef}
            key={`${activeItem.shot.id}-${activeItem.adoptedTake.id}`}
            src={resolveMediaUrl(activeItem.adoptedTake.previewUrl)}
            muted={muted}
            playsInline
            controls
            onLoadedMetadata={(event) => {
              const target = (activeItem.trimStartMs || 0) / 1000
              if (target > 0) event.currentTarget.currentTime = target
            }}
            onTimeUpdate={(event) => {
              if (activeItem.trimEndMs && event.currentTarget.currentTime * 1000 >= activeItem.trimEndMs) {
                event.currentTarget.pause()
              }
            }}
            className="h-full w-full object-contain"
          />
        ) : activeItem?.adoptedFirst?.previewUrl || activeItem?.shot.fallbackImagePreviewUrl ? (
          <img
            src={resolveMediaUrl(activeItem.adoptedFirst?.previewUrl ?? activeItem.shot.fallbackImagePreviewUrl ?? '')}
            alt={activeItem.shot.title}
            className="h-full w-full object-contain"
          />
        ) : (
          <div className="flex h-full flex-col items-center justify-center gap-1 text-xs text-zinc-500">
            <span>{activeItem ? `${activeItem.shot.shotNumber} · ${activeItem.shot.title}` : '请先在场次下添加镜头'}</span>
            {activeItem?.shot.purpose && <span className="text-[11px] text-zinc-400">叙事目的：{activeItem.shot.purpose}</span>}
          </div>
        )}

        {activeItem && (
          <div className="pointer-events-none absolute top-2 left-2 flex flex-wrap items-center gap-1.5">
            <Badge variant="secondary" className="bg-black/75 font-mono text-[10px]">
              {activeItem.shot.shotNumber} · {(activeItem.durationMs / 1000).toFixed(1)}s
            </Badge>
            {activeItem.adoptedTake?.stale && (
              <Badge variant="warning" className="text-[10px]">已采用视频待复核</Badge>
            )}
            {activeItem.shot.purpose && (
              <span className="rounded bg-black/75 px-2 py-0.5 text-[11px] text-zinc-200">
                {activeItem.shot.purpose}
              </span>
            )}
          </div>
        )}

        {!muted && activeDialogues.length > 0 && (
          <div className="pointer-events-none absolute right-3 bottom-3 left-3 flex flex-col items-center gap-1">
            {activeDialogues.map((d) => (
              <div key={d.id} className="rounded-md bg-black/80 px-3 py-1 text-center text-xs text-zinc-100">
                {d.speakerName ? `${d.speakerName}：` : ''}
                {d.spokenText}
              </div>
            ))}
          </div>
        )}
      </div>

      {/* 场次镜头时间轨条 */}
      {timelineItems.length > 0 && (
        <div className="flex gap-1 overflow-x-auto pb-1">
          {timelineItems.map((item, idx) => (
            <button
              key={item.shot.id}
              type="button"
              onClick={() => {
                setPlayingScene(false)
                setActiveIndex(idx)
                setSceneElapsedMs(item.startMs)
                onSelectShot(item.shot.id)
              }}
              className={`min-w-[116px] flex-1 cursor-pointer rounded-md border px-2 py-1.5 text-left text-[11px] transition-colors ${
                idx === activeIndex
                  ? 'border-sky-400/60 bg-sky-500/15 text-sky-100'
                  : 'border-white/[0.08] bg-[#0d0d10] text-zinc-400 hover:border-white/[0.2]'
              }`}
            >
              <div className="flex items-center justify-between font-mono text-[10px]">
                <span>{item.shot.shotNumber}</span>
                <span>{(item.durationMs / 1000).toFixed(1)}s</span>
              </div>
              <div className="truncate text-zinc-200">{item.shot.title}</div>
            </button>
          ))}
        </div>
      )}

      {/* P0 实验组横向量化对照表 */}
      {showExperiments && (
        <div className="space-y-2 rounded-lg border border-white/[0.08] bg-[#0d0d10] p-2.5 text-xs">
          <div className="font-medium text-zinc-200">P0 对照实验量化汇总（按实验组）</div>
          {!experimentSummary || experimentSummary.groups.length === 0 ? (
            <p className="text-[11px] text-zinc-500">本场暂无已登记的候选视频实验数据。</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-[11px]">
                <thead className="border-b border-white/[0.08] text-zinc-400">
                  <tr>
                    <th className="py-1 pr-3">实验组</th>
                    <th className="py-1 pr-3">候选数</th>
                    <th className="py-1 pr-3">静音可读率</th>
                    <th className="py-1 pr-3">动作完成率</th>
                    <th className="py-1 pr-3">候选采用率</th>
                    <th className="py-1 pr-3">总费用(元)</th>
                    <th className="py-1">元/采纳秒</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-white/[0.05] text-zinc-200">
                  {experimentSummary.groups.map((g) => (
                    <tr key={g.experimentGroup}>
                      <td className="py-1.5 pr-3 font-mono font-semibold">{g.experimentGroup}</td>
                      <td className="py-1.5 pr-3">{g.totalTakes} (采纳 {g.adoptedTakes})</td>
                      <td className="py-1.5 pr-3">{formatRate(g.silentReadableRate)}</td>
                      <td className="py-1.5 pr-3">{formatRate(g.actionCompletionRate)}</td>
                      <td className="py-1.5 pr-3">{formatRate(g.adoptionRate)}</td>
                      <td className="py-1.5 pr-3">{(g.totalCostCents / 100).toFixed(2)}</td>
                      <td className="py-1.5">
                        {g.costPerAdoptedSecondCents == null ? '—' : (g.costPerAdoptedSecondCents / 100).toFixed(2)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
    </section>
  )
}
