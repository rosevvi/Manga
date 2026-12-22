import { useEffect, useMemo, useRef, useState } from 'react'
import {
  AlertTriangle,
  BarChart3,
  CheckCircle2,
  EyeOff,
  GitCompareArrows,
  Pause,
  Play,
  RotateCcw,
  StepBack,
  StepForward,
  Volume2,
  VolumeX,
} from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import type {
  AnimaticReviewRecord,
  SceneExperimentSummaryResponse,
  SceneLineageReportResponse,
  SceneView,
  ShotDirectingView,
} from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Input } from '@/components/ui/input'

interface SceneAnimaticPlayerProps {
  scene: SceneView
  selectedShot: ShotDirectingView | null
  experimentSummary: SceneExperimentSummaryResponse | null
  lineageReport: SceneLineageReportResponse | null
  saving: boolean
  onSelectShot: (shotId: number) => void
  onSaveAnimaticReview: (review: AnimaticReviewRecord) => Promise<void>
  onAcknowledgeStale: (frameIds: number[], takeIds: number[]) => Promise<void>
}

/**
 * S2.5 动态分镜预演、三遍标准化审片与上游血缘影响面面板：
 * 1) 第一遍静音盲看（可一键遮挡镜头目的与字幕，真正验证静音叙事可读性）；
 * 2) 第二遍双轨时间线（镜头块 + 跨镜对白条上下对齐，支持点击定位、0.5x 慢放与 ±200ms 步进）；
 * 3) 第三遍逐切点对比（上一镜尾帧 vs 当前镜首帧 + 人物物理状态跳变 Diff）；
 * 4) 展示版本血缘受影响待复核项，支持一键确认保留旧版。
 */
export default function SceneAnimaticPlayer({
  scene,
  selectedShot,
  experimentSummary,
  lineageReport,
  saving,
  onSelectShot,
  onSaveAnimaticReview,
  onAcknowledgeStale,
}: SceneAnimaticPlayerProps) {
  const [muted, setMuted] = useState(true)
  const [blindMode, setBlindMode] = useState(false)
  const [playbackRate, setPlaybackRate] = useState<0.5 | 1>(1)
  const [playingScene, setPlayingScene] = useState(false)
  const [activeIndex, setActiveIndex] = useState(0)
  const [sceneElapsedMs, setSceneElapsedMs] = useState(0)
  const [showExperiments, setShowExperiments] = useState(false)
  const [showCutInspector, setShowCutInspector] = useState(false)
  const [showLineage, setShowLineage] = useState(false)
  const videoRef = useRef<HTMLVideoElement>(null)

  // S2.5 三遍审片打卡状态
  const [silentPass, setSilentPass] = useState(Boolean(scene.directingNotes?.animaticReview?.silentPass))
  const [audioSyncPass, setAudioSyncPass] = useState(Boolean(scene.directingNotes?.animaticReview?.audioSyncPass))
  const [cutPointPass, setCutPointPass] = useState(Boolean(scene.directingNotes?.animaticReview?.cutPointPass))
  const [silentRetellNote, setSilentRetellNote] = useState(scene.directingNotes?.animaticReview?.silentRetellNote ?? '')

  useEffect(() => {
    setSilentPass(Boolean(scene.directingNotes?.animaticReview?.silentPass))
    setAudioSyncPass(Boolean(scene.directingNotes?.animaticReview?.audioSyncPass))
    setCutPointPass(Boolean(scene.directingNotes?.animaticReview?.cutPointPass))
    setSilentRetellNote(scene.directingNotes?.animaticReview?.silentRetellNote ?? '')
  }, [scene.id, scene.directingNotes?.animaticReview])

  const timelineItems = useMemo(() => {
    let cursor = 0
    return scene.shots.map((shot) => {
      const adoptedTake = shot.takes.find((t) => t.id === shot.adoptedTakeId) ?? shot.takes[0] ?? null
      const adoptedFirst = shot.frames.find((f) => f.id === shot.adoptedFirstFrameId)
        ?? shot.frames.find((f) => f.frameRole === 'FIRST')
        ?? null
      const adoptedLast = shot.frames.find((f) => f.id === shot.adoptedLastFrameId)
        ?? shot.frames.find((f) => f.frameRole === 'LAST')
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
        adoptedLast,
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
  const prevItem = activeIndex > 0 ? timelineItems[activeIndex - 1] : null

  /** 按播放倍率与当前镜头独立裁切区间顺序推进预演时钟。 */
  useEffect(() => {
    if (!playingScene || !activeItem) return undefined
    const stepMs = Math.round(100 * playbackRate)
    const timer = window.setInterval(() => {
      setSceneElapsedMs((prev) => {
        const next = prev + stepMs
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
  }, [playingScene, playbackRate, activeItem, activeIndex, timelineItems, onSelectShot])

  /** 同步视频播放器倍速与入点。 */
  useEffect(() => {
    const el = videoRef.current
    if (!el || !activeItem?.adoptedTake?.previewUrl) return
    el.playbackRate = playbackRate
    const targetSec = (activeItem.trimStartMs || 0) / 1000
    if (Math.abs(el.currentTime - targetSec) > 0.25) {
      try {
        el.currentTime = targetSec
      } catch {
        // 等待元数据就绪
      }
    }
    if (playingScene) {
      void el.play().catch(() => undefined)
    } else {
      el.pause()
    }
  }, [activeItem?.shot.id, activeItem?.adoptedTake?.id, activeItem?.trimStartMs, playingScene, playbackRate])

  /** 逐帧微调（±200ms）。 */
  const stepVideo = (deltaMs: number) => {
    setPlayingScene(false)
    const el = videoRef.current
    if (el) {
      el.pause()
      el.currentTime = Math.max(0, el.currentTime + deltaMs / 1000)
    }
    setSceneElapsedMs((prev) => Math.max(0, Math.min(totalDurationMs, prev + deltaMs)))
  }

  /** 根据当前场次播放位置匹配跨镜头对白字幕。 */
  const activeDialogues = useMemo(() => {
    return scene.dialogues.filter((d) => {
      if (d.startOffsetMs == null) return false
      const end = d.endOffsetMs ?? d.startOffsetMs + 3500
      return sceneElapsedMs >= d.startOffsetMs && sceneElapsedMs <= end
    })
  }, [scene.dialogues, sceneElapsedMs])

  /** 计算相邻两镜之间同一角色的物理状态差异（供第三遍逐切点检查）。 */
  const cutStateDiffs = useMemo(() => {
    if (!prevItem || !activeItem) return []
    const prevChars = prevItem.shot.continuityState?.characterStates ?? []
    const currChars = activeItem.shot.continuityState?.characterStates ?? []
    const diffs: Array<{ character: string; field: string; before: string; after: string; risky: boolean }> = []
    for (const curr of currChars) {
      const prev = prevChars.find((p) => (curr.assetId != null && p.assetId === curr.assetId)
        || (curr.assetName && p.assetName === curr.assetName))
      if (!prev) continue
      const name = curr.assetName || `角色#${curr.assetId}`
      if ((prev.holdingHand || '') !== (curr.holdingHand || '')) {
        diffs.push({ character: name, field: '持物手', before: prev.holdingHand || '未填', after: curr.holdingHand || '未填', risky: true })
      }
      if ((prev.visualId ?? null) !== (curr.visualId ?? null)) {
        diffs.push({ character: name, field: '造型版本', before: `#${prev.visualId ?? '默认'}`, after: `#${curr.visualId ?? '默认'}`, risky: true })
      }
      if ((prev.propState || '') !== (curr.propState || '')) {
        diffs.push({ character: name, field: '道具状态', before: prev.propState || '无', after: curr.propState || '无', risky: false })
      }
      if ((prev.facing || '') !== (curr.facing || '')) {
        diffs.push({ character: name, field: '朝向', before: prev.facing || '未填', after: curr.facing || '未填', risky: false })
      }
    }
    return diffs
  }, [prevItem, activeItem])

  const staleCount = (lineageReport?.staleFrameCount ?? 0) + (lineageReport?.staleTakeCount ?? 0)
  const formatRate = (rate?: number | null) => (rate == null ? '—' : `${Math.round(rate * 100)}%`)

  return (
    <section className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          <h3 className="text-xs font-semibold text-zinc-100">S2.5 动态分镜预演 &amp; 三遍审片</h3>
          <Badge variant="secondary" className="font-mono text-[10px]">
            {(sceneElapsedMs / 1000).toFixed(1)}s / {(totalDurationMs / 1000).toFixed(1)}s
          </Badge>
          {muted && <Badge variant="warning" className="text-[10px]">静音模式</Badge>}
          {silentPass && audioSyncPass && cutPointPass && (
            <Badge variant="success" className="text-[10px]">三遍预演已过审</Badge>
          )}
          {staleCount > 0 && (
            <button
              type="button"
              onClick={() => setShowLineage((v) => !v)}
              className="inline-flex cursor-pointer items-center gap-1 rounded-full border border-amber-500/40 bg-amber-500/15 px-2 py-0.5 text-[10px] text-amber-200 hover:bg-amber-500/25"
            >
              <AlertTriangle size={11} />
              <span>待复核 {staleCount} 项</span>
            </button>
          )}
        </div>
        <div className="flex flex-wrap items-center gap-1.5">
          <Button
            variant={blindMode ? 'default' : 'secondary'}
            size="sm"
            onClick={() => {
              setBlindMode((v) => !v)
              if (!blindMode) setMuted(true)
            }}
            title="盲看模式隐藏镜头目的和字幕，客观检验静音是否读懂剧情"
          >
            <EyeOff size={13} />
            <span>{blindMode ? '退出盲看' : '盲看检验'}</span>
          </Button>
          <Button variant="secondary" size="sm" onClick={() => setMuted((v) => !v)}>
            {muted ? <VolumeX size={13} /> : <Volume2 size={13} />}
            <span>{muted ? '静音' : '带声'}</span>
          </Button>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => setPlaybackRate((r) => (r === 1 ? 0.5 : 1))}
            title="切换 0.5x 慢放排查动作起止点"
          >
            <span>{playbackRate}x</span>
          </Button>
          <Button variant="secondary" size="sm" onClick={() => stepVideo(-200)} title="后退 200ms">
            <StepBack size={13} />
          </Button>
          <Button variant="secondary" size="sm" onClick={() => stepVideo(200)} title="前进 200ms">
            <StepForward size={13} />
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
          <Button size="sm" disabled={timelineItems.length === 0} onClick={() => setPlayingScene((v) => !v)}>
            {playingScene ? <Pause size={13} /> : <Play size={13} />}
            <span>{playingScene ? '暂停' : '整场预演'}</span>
          </Button>
          <Button
            variant={showCutInspector ? 'default' : 'secondary'}
            size="sm"
            onClick={() => setShowCutInspector((v) => !v)}
          >
            <GitCompareArrows size={13} />
            <span>切点对比</span>
          </Button>
          <Button variant="secondary" size="sm" onClick={() => setShowExperiments((v) => !v)}>
            <BarChart3 size={13} />
            <span>P0 报表</span>
          </Button>
        </div>
      </div>

      {/* 主视频 / 首帧画布 */}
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
              event.currentTarget.playbackRate = playbackRate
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
            {!blindMode && activeItem?.shot.purpose && (
              <span className="text-[11px] text-zinc-400">叙事目的：{activeItem.shot.purpose}</span>
            )}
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
            {!blindMode && activeItem.shot.purpose && (
              <span className="rounded bg-black/75 px-2 py-0.5 text-[11px] text-zinc-200">
                {activeItem.shot.purpose}
              </span>
            )}
          </div>
        )}

        {!muted && !blindMode && activeDialogues.length > 0 && (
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

      {/* 双轨可视化时间线：上轨镜头剪辑块 + 下轨跨镜独立对白条 */}
      {timelineItems.length > 0 && totalDurationMs > 0 && (
        <div className="space-y-1.5 rounded-lg border border-white/[0.06] bg-[#0d0d10] p-2">
          <div className="flex gap-1 overflow-x-auto">
            {timelineItems.map((item, idx) => (
              <button
                key={item.shot.id}
                type="button"
                style={{ flexGrow: Math.max(1, item.durationMs) }}
                onClick={() => {
                  setPlayingScene(false)
                  setActiveIndex(idx)
                  setSceneElapsedMs(item.startMs)
                  onSelectShot(item.shot.id)
                }}
                className={`min-w-[96px] cursor-pointer rounded-md border px-2 py-1 text-left text-[11px] transition-colors ${
                  idx === activeIndex
                    ? 'border-sky-400/60 bg-sky-500/15 text-sky-100'
                    : 'border-white/[0.08] bg-[#141417] text-zinc-400 hover:border-white/[0.2]'
                }`}
              >
                <div className="flex items-center justify-between gap-1 font-mono text-[10px]">
                  <span>{item.shot.shotNumber}</span>
                  <span>{(item.durationMs / 1000).toFixed(1)}s</span>
                </div>
                <div className="truncate text-[10px]">{item.shot.title}</div>
              </button>
            ))}
          </div>

          {scene.dialogues.length > 0 && (
            <div className="relative h-7 w-full overflow-hidden rounded border border-white/[0.06] bg-[#09090b]">
              {scene.dialogues.map((dlg) => {
                const start = Math.max(0, dlg.startOffsetMs ?? 0)
                const end = Math.min(totalDurationMs, dlg.endOffsetMs ?? start + 3000)
                const leftPct = (start / totalDurationMs) * 100
                const widthPct = Math.max(6, ((Math.max(end, start + 400) - start) / totalDurationMs) * 100)
                return (
                  <button
                    key={dlg.id}
                    type="button"
                    style={{ left: `${leftPct}%`, width: `${Math.min(100 - leftPct, widthPct)}%` }}
                    onClick={() => {
                      setPlayingScene(false)
                      setSceneElapsedMs(start)
                      const hitIdx = timelineItems.findIndex((it) => start >= it.startMs && start < it.endMs)
                      if (hitIdx >= 0) {
                        setActiveIndex(hitIdx)
                        onSelectShot(timelineItems[hitIdx].shot.id)
                      }
                    }}
                    title={`${dlg.speakerName || '旁白'} (${start}–${end}ms)：${dlg.spokenText}`}
                    className="absolute top-1 bottom-1 cursor-pointer truncate rounded bg-emerald-500/25 px-1.5 text-left text-[10px] text-emerald-100 hover:bg-emerald-500/40"
                  >
                    {dlg.speakerName ? `${dlg.speakerName}：` : ''}{dlg.spokenText}
                  </button>
                )
              })}
            </div>
          )}
        </div>
      )}

      {/* 第三遍：逐切点连续性对比器（上一镜尾帧 vs 当前镜首帧 + 物理状态 Diff） */}
      {showCutInspector && activeItem && (
        <div className="space-y-2 rounded-lg border border-sky-500/25 bg-[#0d0d10] p-2.5 text-xs">
          <div className="flex items-center justify-between">
            <span className="font-medium text-sky-200">
              逐切点连续性检查：{prevItem ? `${prevItem.shot.shotNumber} 末态 → ${activeItem.shot.shotNumber} 起势` : `${activeItem.shot.shotNumber}（首镜无前序切点）`}
            </span>
          </div>
          {prevItem && (
            <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
              <div className="space-y-1 rounded border border-white/[0.06] bg-[#141417] p-2">
                <div className="text-[10px] text-zinc-400">上一镜 {prevItem.shot.shotNumber} 结束态 / 尾帧</div>
                {(prevItem.adoptedLast?.previewUrl || prevItem.adoptedFirst?.previewUrl) ? (
                  <img
                    src={resolveMediaUrl(prevItem.adoptedLast?.previewUrl ?? prevItem.adoptedFirst?.previewUrl ?? '')}
                    alt="prev"
                    className="aspect-video w-full rounded object-cover"
                  />
                ) : (
                  <div className="flex aspect-video items-center justify-center rounded border border-dashed border-white/[0.08] text-[10px] text-zinc-500">
                    暂无尾帧/首帧预览
                  </div>
                )}
                <p className="text-[11px] text-zinc-300">{prevItem.shot.endState || '未填写结束态'}</p>
              </div>
              <div className="space-y-1 rounded border border-white/[0.06] bg-[#141417] p-2">
                <div className="text-[10px] text-zinc-400">当前镜 {activeItem.shot.shotNumber} 起始态 / 首帧</div>
                {activeItem.adoptedFirst?.previewUrl ? (
                  <img
                    src={resolveMediaUrl(activeItem.adoptedFirst.previewUrl)}
                    alt="curr"
                    className="aspect-video w-full rounded object-cover"
                  />
                ) : (
                  <div className="flex aspect-video items-center justify-center rounded border border-dashed border-white/[0.08] text-[10px] text-zinc-500">
                    暂无首帧预览
                  </div>
                )}
                <p className="text-[11px] text-zinc-300">{activeItem.shot.startState || '未填写起始态'}</p>
              </div>
            </div>
          )}
          {cutStateDiffs.length > 0 && (
            <div className="space-y-1">
              {cutStateDiffs.map((d, idx) => (
                <div
                  key={idx}
                  className={`rounded px-2 py-1 text-[11px] ${d.risky ? 'bg-amber-500/15 text-amber-200' : 'bg-white/[0.04] text-zinc-300'}`}
                >
                  {d.risky ? '⚠ ' : '· '}
                  <strong>{d.character}</strong> {d.field}：{d.before} → {d.after}
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {/* S2.5 三遍标准化审片门禁打卡条 */}
      <div className="flex flex-wrap items-center gap-2 rounded-lg border border-white/[0.06] bg-[#0e0e11] px-2.5 py-2 text-[11px]">
        <label className="inline-flex items-center gap-1 text-zinc-200">
          <input type="checkbox" checked={silentPass} onChange={(e) => setSilentPass(e.target.checked)} />
          <span>1.静音复述过</span>
        </label>
        <label className="inline-flex items-center gap-1 text-zinc-200">
          <input type="checkbox" checked={audioSyncPass} onChange={(e) => setAudioSyncPass(e.target.checked)} />
          <span>2.带声跨镜落点过</span>
        </label>
        <label className="inline-flex items-center gap-1 text-zinc-200">
          <input type="checkbox" checked={cutPointPass} onChange={(e) => setCutPointPass(e.target.checked)} />
          <span>3.切点轴线道具过</span>
        </label>
        <Input
          className="h-7 min-w-[180px] flex-1 text-[11px]"
          placeholder="静音盲看复述结论（例：能看懂女修索要功法，男主扣紧剑柄拒绝）"
          value={silentRetellNote}
          onChange={(e) => setSilentRetellNote(e.target.value)}
        />
        <Button
          variant="secondary"
          size="sm"
          disabled={saving}
          onClick={() => {
            void onSaveAnimaticReview({
              silentPass,
              audioSyncPass,
              cutPointPass,
              silentRetellNote: silentRetellNote.trim() || null,
            })
          }}
        >
          <CheckCircle2 size={12} />
          <span>保存预演审片</span>
        </Button>
      </div>

      {/* 上游血缘影响面面板 */}
      {showLineage && lineageReport && (
        <div className="space-y-2 rounded-lg border border-amber-500/30 bg-amber-500/[0.07] p-2.5 text-xs">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span className="font-medium text-amber-200">
              版本血缘影响面：待复核关键帧 {lineageReport.staleFrameCount} / 候选视频 {lineageReport.staleTakeCount}（含已采纳 {lineageReport.staleAdoptedCount}）
            </span>
            {lineageReport.staleItems.length > 0 && (
              <Button
                variant="secondary"
                size="sm"
                disabled={saving}
                onClick={() => {
                  const frameIds = lineageReport.staleItems.filter((i) => i.targetType === 'FRAME').map((i) => i.targetId)
                  const takeIds = lineageReport.staleItems.filter((i) => i.targetType === 'TAKE').map((i) => i.targetId)
                  void onAcknowledgeStale(frameIds, takeIds)
                }}
              >
                <span>全部确认保留旧版（清除待复核）</span>
              </Button>
            )}
          </div>
          {lineageReport.staleItems.length === 0 ? (
            <p className="text-[11px] text-zinc-400">当前场次所有关键帧与候选视频均与最新上游版本同步。</p>
          ) : (
            <div className="space-y-1">
              {lineageReport.staleItems.map((item) => (
                <div
                  key={`${item.targetType}-${item.targetId}`}
                  className="flex flex-wrap items-center justify-between gap-2 rounded bg-black/40 px-2 py-1.5 text-[11px]"
                >
                  <div className="space-y-0.5">
                    <div className="flex items-center gap-1.5">
                      <Badge variant="secondary" className="font-mono text-[10px]">{item.shotNumber}</Badge>
                      <span className="text-zinc-100">{item.label}</span>
                      {item.adopted && <Badge variant="success" className="text-[10px]">当前已采纳·仍可播放</Badge>}
                    </div>
                    <p className="text-amber-200/90">{item.staleReason}</p>
                  </div>
                  <div className="flex gap-1">
                    <Button variant="ghost" size="sm" onClick={() => onSelectShot(item.shotId)}>跳转镜头</Button>
                    <Button
                      variant="secondary"
                      size="sm"
                      disabled={saving}
                      onClick={() => {
                        void onAcknowledgeStale(
                          item.targetType === 'FRAME' ? [item.targetId] : [],
                          item.targetType === 'TAKE' ? [item.targetId] : [],
                        )
                      }}
                    >
                      确认保留
                    </Button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {/* P0 实验组量化对比面板 */}
      {showExperiments && (
        <div className="rounded-lg border border-white/[0.08] bg-[#0d0d10] p-2.5 text-xs">
          <div className="mb-2 flex items-center justify-between">
            <span className="font-medium text-zinc-200">P0 A–E 对照实验 5 项硬指标汇总</span>
            <span className="text-[11px] text-zinc-500">静音可读率 · 关键动作完成率 · 候选采用率 · 每秒成本</span>
          </div>
          {!experimentSummary || experimentSummary.groups.length === 0 ? (
            <p className="py-2 text-center text-[11px] text-zinc-500">暂无带实验组标签的候选视频。</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-[11px]">
                <thead className="border-b border-white/[0.08] text-zinc-400">
                  <tr>
                    <th className="py-1 pr-2">实验组</th>
                    <th className="py-1 pr-2">候选/已评/采纳</th>
                    <th className="py-1 pr-2">静音可读率</th>
                    <th className="py-1 pr-2">动作完成率</th>
                    <th className="py-1 pr-2">采用率</th>
                    <th className="py-1">每秒成本(分)</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-white/[0.05] text-zinc-200">
                  {experimentSummary.groups.map((g) => (
                    <tr key={g.experimentGroup}>
                      <td className="py-1.5 pr-2 font-mono font-medium">{g.experimentGroup}</td>
                      <td className="py-1.5 pr-2">{g.totalTakes} / {g.evaluatedTakes} / {g.adoptedTakes}</td>
                      <td className="py-1.5 pr-2">{formatRate(g.silentReadableRate)}</td>
                      <td className="py-1.5 pr-2">{formatRate(g.actionCompletionRate)}</td>
                      <td className="py-1.5 pr-2">{formatRate(g.adoptionRate)}</td>
                      <td className="py-1.5">{g.costPerAdoptedSecondCents != null ? g.costPerAdoptedSecondCents.toFixed(1) : '—'}</td>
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
