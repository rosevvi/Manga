import { useEffect, useState } from 'react'
import {
  Clock,
  Copy,
  Download,
  Film,
  Layers,
  Mic2,
  Play,
  Save,
  Sliders,
  Volume2,
  Wand2,
} from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { toast } from '@/stores/toastStore'
import type {
  DirectingAssetOption,
  SceneDurationBackCalcResponse,
  SceneView,
  TimelineMixConfig,
  TimelineTrackType,
  TimelineView,
  VoiceProfile,
} from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Badge } from '@/components/ui/badge'

interface SceneAudioAndTimelinePanelProps {
  scene: SceneView
  assets: DirectingAssetOption[]
  timelines: TimelineView[]
  saving: boolean
  onSaveVoiceProfile: (assetId: number, profile: VoiceProfile) => Promise<void>
  onSynthesizeDialogue: (dialogueId: number, payload: {
    pronunciationText?: string | null
    emotionStrength?: number | null
    uploadedAudioUrl?: string | null
  }) => Promise<void>
  onBackCalculateDurations: (apply: boolean) => Promise<SceneDurationBackCalcResponse | null>
  onBuildTimeline: (bgmMediaUrl?: string | null) => Promise<void>
  onSaveTimeline: (timeline: TimelineView, mixConfig: TimelineMixConfig) => Promise<void>
  onExportTimeline: (timelineId: number, mixConfig: TimelineMixConfig, scriptOnly: boolean) => Promise<void>
}

const TRACK_COLORS: Record<TimelineTrackType, string> = {
  VIDEO: 'bg-sky-500/25 border-sky-400/50 text-sky-100',
  DIALOGUE: 'bg-emerald-500/25 border-emerald-400/50 text-emerald-100',
  SFX: 'bg-amber-500/25 border-amber-400/50 text-amber-100',
  BGM: 'bg-violet-500/25 border-violet-400/50 text-violet-100',
  SUBTITLE: 'bg-zinc-500/25 border-zinc-400/50 text-zinc-100',
}

/**
 * P4 声音、对白干声反推时长、多轨精剪时间线与服务端 FFmpeg 自动导出工作台。
 */
export default function SceneAudioAndTimelinePanel({
  scene,
  assets,
  timelines,
  saving,
  onSaveVoiceProfile,
  onSynthesizeDialogue,
  onBackCalculateDurations,
  onBuildTimeline,
  onSaveTimeline,
  onExportTimeline,
}: SceneAudioAndTimelinePanelProps) {
  const [activeTab, setActiveTab] = useState<'voice' | 'timeline'>('voice')
  const characters = assets.filter((a) => a.assetKind === 'CHARACTER')
  const [selectedCharId, setSelectedCharId] = useState<number | null>(characters[0]?.assetId ?? null)
  const selectedChar = characters.find((c) => c.assetId === selectedCharId) ?? characters[0] ?? null

  const [voiceProvider, setVoiceProvider] = useState('OPENAI_TTS')
  const [voiceId, setVoiceId] = useState('alloy')
  const [voiceModel, setVoiceModel] = useState('tts-1')
  const [voiceSpeed, setVoiceSpeed] = useState(1.0)
  const [voiceEmotion, setVoiceEmotion] = useState(0.30)
  const [voiceStyleNote, setVoiceStyleNote] = useState('')

  const [pronDrafts, setPronDrafts] = useState<Record<number, string>>({})
  const [emotionDrafts, setEmotionDrafts] = useState<Record<number, number>>({})
  const [uploadAudioDrafts, setUploadAudioDrafts] = useState<Record<number, string>>({})
  const [backCalcResult, setBackCalcResult] = useState<SceneDurationBackCalcResponse | null>(null)

  const [bgmUrl, setBgmUrl] = useState('')
  const [activeTimelineId, setActiveTimelineId] = useState<number | null>(timelines[0]?.id ?? null)
  const activeTimeline = timelines.find((t) => t.id === activeTimelineId) ?? timelines[0] ?? null
  const [editableTimeline, setEditableTimeline] = useState<TimelineView | null>(activeTimeline)
  const [mixConfig, setMixConfig] = useState<TimelineMixConfig>({
    targetLufs: -16.0,
    truePeakDb: -1.5,
    loudnessRange: 11.0,
    bgmDuckingDb: -8.0,
    burnSubtitles: true,
    videoCrf: 18,
    audioBitrateKbps: 192,
  })

  useEffect(() => {
    if (!selectedChar) return
    const vp = selectedChar.voiceProfile
    setVoiceProvider(vp?.provider || 'OPENAI_TTS')
    setVoiceId(vp?.voiceId || 'alloy')
    setVoiceModel(vp?.model || 'tts-1')
    setVoiceSpeed(vp?.speed ?? 1.0)
    setVoiceEmotion(vp?.defaultEmotionStrength ?? 0.30)
    setVoiceStyleNote(vp?.styleNote || '')
  }, [selectedChar?.assetId, selectedChar?.voiceProfile])

  useEffect(() => {
    const nextPron: Record<number, string> = {}
    const nextEmo: Record<number, number> = {}
    for (const d of scene.dialogues) {
      nextPron[d.id] = d.pronunciationText ?? ''
      nextEmo[d.id] = d.emotionStrength ?? 0.30
    }
    setPronDrafts(nextPron)
    setEmotionDrafts(nextEmo)
    setBackCalcResult(null)
  }, [scene.id, scene.dialogues])

  useEffect(() => {
    setActiveTimelineId((prev) => (prev && timelines.some((t) => t.id === prev) ? prev : timelines[0]?.id ?? null))
  }, [timelines])

  useEffect(() => {
    setEditableTimeline(activeTimeline ? structuredClone(activeTimeline) : null)
    if (activeTimeline?.mixConfig) {
      setMixConfig({
        targetLufs: activeTimeline.mixConfig.targetLufs ?? -16.0,
        truePeakDb: activeTimeline.mixConfig.truePeakDb ?? -1.5,
        loudnessRange: activeTimeline.mixConfig.loudnessRange ?? 11.0,
        bgmDuckingDb: activeTimeline.mixConfig.bgmDuckingDb ?? -8.0,
        burnSubtitles: activeTimeline.mixConfig.burnSubtitles ?? true,
        videoCrf: activeTimeline.mixConfig.videoCrf ?? 18,
        audioBitrateKbps: activeTimeline.mixConfig.audioBitrateKbps ?? 192,
      })
    }
  }, [activeTimeline])

  const totalTimelineMs = Math.max(1000, editableTimeline?.totalDurationMs ?? 10000)

  const copyText = (text: string, label: string) => {
    void navigator.clipboard.writeText(text)
    toast.success(`已复制${label}`)
  }

  const downloadSrt = (srt: string, title: string) => {
    const blob = new Blob([srt], { type: 'text/plain;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `${title || 'subtitles'}.srt`
    a.click()
    URL.revokeObjectURL(url)
  }

  return (
    <section className="space-y-3 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-1.5">
          <Volume2 size={14} className="text-violet-300" />
          <h3 className="font-semibold text-zinc-100">P4 · 固定音色 TTS、时长反推、多轨精剪与 FFmpeg 成片</h3>
        </div>
        <div className="flex items-center gap-1 rounded-lg border border-white/[0.08] bg-[#0d0d10] p-0.5">
          <button
            type="button"
            onClick={() => setActiveTab('voice')}
            className={`cursor-pointer rounded-md px-2.5 py-1 text-[11px] font-medium ${activeTab === 'voice' ? 'bg-violet-500/25 text-violet-100' : 'text-zinc-400 hover:text-zinc-200'}`}
          >
            <Mic2 size={11} className="mr-1 inline" />
            音色与 TTS 干声 ({scene.dialogues.length})
          </button>
          <button
            type="button"
            onClick={() => setActiveTab('timeline')}
            className={`cursor-pointer rounded-md px-2.5 py-1 text-[11px] font-medium ${activeTab === 'timeline' ? 'bg-sky-500/25 text-sky-100' : 'text-zinc-400 hover:text-zinc-200'}`}
          >
            <Layers size={11} className="mr-1 inline" />
            多轨精剪与 FFmpeg 导出 ({timelines.length})
          </button>
        </div>
      </div>

      {activeTab === 'voice' ? (
        <div className="space-y-3">
          {/* 角色固定音色档案 */}
          <div className="space-y-2 rounded-lg border border-white/[0.06] bg-[#0e0e11] p-2.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-medium text-zinc-200">角色固定音色档案（锁定跨集音色与 0.1–0.5 情感范围）</span>
              <select
                value={selectedChar?.assetId ?? ''}
                onChange={(e) => setSelectedCharId(Number(e.target.value) || null)}
                className="h-7 rounded border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
              >
                {characters.length === 0 ? (
                  <option value="">暂无角色资产</option>
                ) : characters.map((c) => (
                  <option key={c.assetId} value={c.assetId}>{c.displayName}</option>
                ))}
              </select>
            </div>
            {selectedChar && (
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-6">
                <select
                  value={voiceProvider}
                  onChange={(e) => setVoiceProvider(e.target.value)}
                  className="h-8 rounded border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
                >
                  <option value="OPENAI_TTS">OpenAI /audio/speech</option>
                  <option value="MINIMAX_T2A">MiniMax /t2a_v2</option>
                </select>
                <Input placeholder="音色 ID (alloy / male-qn)" value={voiceId} onChange={(e) => setVoiceId(e.target.value)} className="h-8 text-xs" />
                <Input placeholder="模型 (tts-1 / speech-02-hd)" value={voiceModel} onChange={(e) => setVoiceModel(e.target.value)} className="h-8 text-xs" />
                <Input type="number" step={0.05} min={0.5} max={2.0} value={voiceSpeed} onChange={(e) => setVoiceSpeed(Number(e.target.value) || 1.0)} className="h-8 text-xs" title="语速" />
                <Input type="number" step={0.05} min={0.1} max={0.5} value={voiceEmotion} onChange={(e) => setVoiceEmotion(Number(e.target.value) || 0.3)} className="h-8 text-xs" title="情感强度 0.10-0.50" />
                <Button
                  size="sm"
                  disabled={saving}
                  onClick={() => {
                    void onSaveVoiceProfile(selectedChar.assetId, {
                      provider: voiceProvider,
                      voiceId,
                      model: voiceModel,
                      speed: voiceSpeed,
                      defaultEmotionStrength: voiceEmotion,
                      styleNote: voiceStyleNote || null,
                    })
                  }}
                >
                  <Save size={12} />
                  <span>保存音色</span>
                </Button>
              </div>
            )}
          </div>

          {/* 对白干声列表 + 实测时长反推镜头时长 */}
          <div className="space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-medium text-zinc-200">场次对白干声合成（先出干声测时长，再反推镜头剪辑/生成档位）</span>
              <Button
                variant="secondary"
                size="sm"
                disabled={saving || scene.dialogues.length === 0}
                onClick={async () => {
                  const res = await onBackCalculateDurations(true)
                  if (res) setBackCalcResult(res)
                }}
              >
                <Clock size={12} />
                <span>按干声实测时长反推镜头时长</span>
              </Button>
            </div>

            {backCalcResult && (
              <div className="space-y-1 rounded-lg border border-emerald-500/30 bg-emerald-500/[0.06] p-2 text-[11px] text-emerald-200">
                <div className="font-semibold">已反推并更新 {backCalcResult.updatedShotCount} 个镜头时长：</div>
                {backCalcResult.items.map((item) => (
                  <div key={item.shotId} className="text-zinc-200">
                    · {item.shotNumber}：{item.reason}（剪辑 {item.recommendedEditDurationMs ?? '-'}ms / 生成 {item.recommendedGenerationDurationMs ?? '-'}ms）
                  </div>
                ))}
              </div>
            )}

            {scene.dialogues.length === 0 ? (
              <p className="rounded-lg border border-dashed border-white/[0.08] p-4 text-center text-zinc-500">
                当前场次暂无独立对白，请先在右侧“场次导演卡 · 独立对白轨”中添加台词。
              </p>
            ) : (
              <div className="space-y-2">
                {scene.dialogues.map((dlg) => (
                  <div key={dlg.id} className="space-y-2 rounded-lg border border-white/[0.08] bg-[#0e0e11] p-2.5">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <Badge variant="secondary" className="text-[10px]">{dlg.speakerName || '旁白'}</Badge>
                        <span className="font-medium text-zinc-100">{dlg.spokenText}</span>
                        <Badge variant={dlg.ttsStatus === 'READY' ? 'success' : dlg.ttsStatus === 'FAILED' ? 'destructive' : 'secondary'} className="text-[10px]">
                          {dlg.ttsStatus || 'PENDING'}
                        </Badge>
                        {dlg.actualDurationMs != null && (
                          <Badge variant="secondary" className="font-mono text-[10px]">实测 {(dlg.actualDurationMs / 1000).toFixed(2)}s</Badge>
                        )}
                      </div>
                      <span className="font-mono text-[10px] text-zinc-400">
                        {dlg.startOffsetMs ?? 0}ms → {dlg.endOffsetMs ?? (dlg.startOffsetMs ?? 0) + (dlg.actualDurationMs ?? 0)}ms
                      </span>
                    </div>

                    <div className="grid grid-cols-1 gap-1.5 sm:grid-cols-[1.2fr_92px_1fr_auto]">
                      <Input
                        placeholder="多音字校准稿（如：重->虫、行->航）"
                        value={pronDrafts[dlg.id] ?? ''}
                        onChange={(e) => setPronDrafts((p) => ({ ...p, [dlg.id]: e.target.value }))}
                        className="h-7 text-[11px]"
                      />
                      <Input
                        type="number"
                        step={0.05}
                        min={0.1}
                        max={0.5}
                        value={emotionDrafts[dlg.id] ?? 0.30}
                        onChange={(e) => setEmotionDrafts((p) => ({ ...p, [dlg.id]: Number(e.target.value) || 0.3 }))}
                        className="h-7 text-[11px]"
                        title="情感强度 0.10-0.50"
                      />
                      <Input
                        placeholder="或直接绑定已上传干声 URL (/uploads/...)"
                        value={uploadAudioDrafts[dlg.id] ?? ''}
                        onChange={(e) => setUploadAudioDrafts((p) => ({ ...p, [dlg.id]: e.target.value }))}
                        className="h-7 text-[11px]"
                      />
                      <Button
                        size="sm"
                        disabled={saving}
                        onClick={() => {
                          void onSynthesizeDialogue(dlg.id, {
                            pronunciationText: pronDrafts[dlg.id]?.trim() || null,
                            emotionStrength: emotionDrafts[dlg.id] ?? 0.3,
                            uploadedAudioUrl: uploadAudioDrafts[dlg.id]?.trim() || null,
                          })
                        }}
                      >
                        <Wand2 size={11} />
                        <span>{uploadAudioDrafts[dlg.id]?.trim() ? '绑定测时' : '合成干声'}</span>
                      </Button>
                    </div>

                    {dlg.audioPreviewUrl && (
                      <audio controls src={resolveMediaUrl(dlg.audioPreviewUrl)} className="h-8 w-full" />
                    )}
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      ) : (
        /* 多轨精剪与 FFmpeg 导出工作台 */
        <div className="space-y-3">
          <div className="flex flex-wrap items-center gap-2 rounded-lg border border-sky-500/25 bg-sky-500/[0.05] p-2.5">
            <Input
              placeholder="可选：背景音乐 BGM 地址 (/uploads/...mp3，自动开启对白触发闪避)"
              value={bgmUrl}
              onChange={(e) => setBgmUrl(e.target.value)}
              className="h-8 min-w-[240px] flex-1 text-xs"
            />
            <Button size="sm" disabled={saving} onClick={() => { void onBuildTimeline(bgmUrl.trim() || null) }}>
              <Film size={12} />
              <span>从当前场次一键装配 5 轨时间线</span>
            </Button>
          </div>

          {timelines.length > 0 && (
            <div className="flex flex-wrap items-center gap-1.5">
              {timelines.map((tl) => (
                <button
                  key={tl.id}
                  type="button"
                  onClick={() => setActiveTimelineId(tl.id)}
                  className={`cursor-pointer rounded-lg border px-2.5 py-1 text-xs ${
                    activeTimeline?.id === tl.id
                      ? 'border-sky-400/60 bg-sky-500/15 text-sky-100'
                      : 'border-white/[0.08] bg-[#0d0d10] text-zinc-300'
                  }`}
                >
                  <span>{tl.title}</span>
                  <Badge variant="secondary" className="ml-1.5 text-[9px]">{tl.exportStatus}</Badge>
                </button>
              ))}
            </div>
          )}

          {editableTimeline ? (
            <div className="space-y-3">
              {/* 混音与压制参数条 */}
              <div className="grid grid-cols-2 gap-2 rounded-lg border border-white/[0.06] bg-[#0e0e11] p-2.5 sm:grid-cols-6">
                <label className="space-y-0.5">
                  <span className="flex items-center gap-1 text-[10px] text-zinc-400"><Sliders size={10} /> 目标响度 LUFS</span>
                  <Input
                    type="number"
                    step={0.5}
                    value={mixConfig.targetLufs ?? -16}
                    onChange={(e) => setMixConfig((m) => ({ ...m, targetLufs: Number(e.target.value) }))}
                    className="h-7 text-xs"
                  />
                </label>
                <label className="space-y-0.5">
                  <span className="text-[10px] text-zinc-400">BGM 闪避 (dB)</span>
                  <Input
                    type="number"
                    step={1}
                    value={mixConfig.bgmDuckingDb ?? -8}
                    onChange={(e) => setMixConfig((m) => ({ ...m, bgmDuckingDb: Number(e.target.value) }))}
                    className="h-7 text-xs"
                  />
                </label>
                <label className="space-y-0.5">
                  <span className="text-[10px] text-zinc-400">H.264 CRF</span>
                  <Input
                    type="number"
                    min={12}
                    max={30}
                    value={mixConfig.videoCrf ?? 18}
                    onChange={(e) => setMixConfig((m) => ({ ...m, videoCrf: Number(e.target.value) }))}
                    className="h-7 text-xs"
                  />
                </label>
                <label className="flex items-center gap-1.5 pt-3 text-[11px] text-zinc-200">
                  <input
                    type="checkbox"
                    checked={Boolean(mixConfig.burnSubtitles)}
                    onChange={(e) => setMixConfig((m) => ({ ...m, burnSubtitles: e.target.checked }))}
                  />
                  <span>压制中文字幕</span>
                </label>
                <Button variant="secondary" size="sm" className="self-end" disabled={saving} onClick={() => { void onSaveTimeline(editableTimeline, mixConfig) }}>
                  <Save size={12} />
                  <span>保存布局</span>
                </Button>
                <Button size="sm" className="self-end" disabled={saving} onClick={() => { void onExportTimeline(editableTimeline.id, mixConfig, false) }}>
                  <Play size={12} />
                  <span>{editableTimeline.serverFfmpegAvailable ? 'FFmpeg 导出 MP4' : '生成导出脚本+SRT'}</span>
                </Button>
              </div>

              {/* 可视化多轨时间线泳道（支持直接微调 J/L-Cut 入出点与增益） */}
              <div className="space-y-2 rounded-lg border border-white/[0.08] bg-[#0b0b0e] p-2.5">
                <div className="flex items-center justify-between text-[10px] text-zinc-400">
                  <span>总时长 {(totalTimelineMs / 1000).toFixed(2)}s · {editableTimeline.width}×{editableTimeline.height} @ {editableTimeline.fps}fps</span>
                  <span>{editableTimeline.serverFfmpegAvailable ? '服务端 FFmpeg 就绪（支持自动合成 MP4）' : '服务端未装 FFmpeg（自动输出一键执行脚本与 SRT）'}</span>
                </div>
                {editableTimeline.tracks.map((track, trackIdx) => (
                  <div key={track.id} className="space-y-1.5 rounded-md border border-white/[0.06] bg-[#121216] p-2">
                    <div className="flex flex-wrap items-center justify-between gap-2 text-[11px]">
                      <div className="flex items-center gap-2">
                        <Badge variant="secondary" className="font-mono text-[9px]">{track.trackType}</Badge>
                        <span className="font-medium text-zinc-200">{track.name}</span>
                        {track.trackType === 'BGM' && (
                          <label className="inline-flex items-center gap-1 text-[10px] text-violet-300">
                            <input
                              type="checkbox"
                              checked={track.duckingEnabled}
                              onChange={(e) => {
                                const next = structuredClone(editableTimeline)
                                next.tracks[trackIdx].duckingEnabled = e.target.checked
                                setEditableTimeline(next)
                              }}
                            />
                            <span>对白触发自动闪避</span>
                          </label>
                        )}
                      </div>
                      <label className="inline-flex items-center gap-1 text-[10px] text-zinc-400">
                        <input
                          type="checkbox"
                          checked={track.muted}
                          onChange={(e) => {
                            const next = structuredClone(editableTimeline)
                            next.tracks[trackIdx].muted = e.target.checked
                            setEditableTimeline(next)
                          }}
                        />
                        <span>静音</span>
                      </label>
                    </div>

                    {/* 泳道可视化时间条 */}
                    <div className="relative h-8 w-full overflow-hidden rounded bg-black/50">
                      {track.clips.map((clip) => {
                        const leftPct = Math.min(98, (clip.timelineStartMs / totalTimelineMs) * 100)
                        const widthPct = Math.max(3, ((clip.timelineEndMs - clip.timelineStartMs) / totalTimelineMs) * 100)
                        return (
                          <div
                            key={clip.id}
                            style={{ left: `${leftPct}%`, width: `${Math.min(100 - leftPct, widthPct)}%` }}
                            title={`${clip.textContent || clip.mediaUrl || '片段'} (${clip.timelineStartMs}ms - ${clip.timelineEndMs}ms)`}
                            className={`absolute top-1 bottom-1 flex items-center truncate rounded border px-1.5 text-[10px] ${TRACK_COLORS[track.trackType]}`}
                          >
                            {clip.textContent || `#${clip.sortOrder}`}
                          </div>
                        )
                      })}
                    </div>

                    {/* 片段精确毫秒与 J/L-Cut 偏移编辑 */}
                    {track.clips.length > 0 && (
                      <div className="grid grid-cols-1 gap-1 sm:grid-cols-2">
                        {track.clips.map((clip, clipIdx) => (
                          <div key={clip.id} className="flex items-center gap-1 rounded bg-black/30 px-1.5 py-1 text-[10px]">
                            <span className="max-w-[110px] truncate text-zinc-300" title={clip.textContent || ''}>
                              {clip.textContent || `片段#${clip.sortOrder}`}
                            </span>
                            <Input
                              type="number"
                              step={100}
                              min={0}
                              value={clip.timelineStartMs}
                              onChange={(e) => {
                                const next = structuredClone(editableTimeline)
                                next.tracks[trackIdx].clips[clipIdx].timelineStartMs = Math.max(0, Number(e.target.value) || 0)
                                setEditableTimeline(next)
                              }}
                              className="h-6 w-20 text-[10px]"
                              title="时间线入点(ms，支持 J/L-Cut 跨镜提前/延后)"
                            />
                            <span className="text-zinc-500">→</span>
                            <Input
                              type="number"
                              step={100}
                              min={100}
                              value={clip.timelineEndMs}
                              onChange={(e) => {
                                const next = structuredClone(editableTimeline)
                                next.tracks[trackIdx].clips[clipIdx].timelineEndMs = Math.max(100, Number(e.target.value) || 100)
                                setEditableTimeline(next)
                              }}
                              className="h-6 w-20 text-[10px]"
                              title="时间线出点(ms)"
                            />
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                ))}
              </div>

              {/* 导出结果区：真实 MP4 成片播放器 或 完整可复现 FFmpeg 命令 + SRT */}
              {editableTimeline.exportedPreviewUrl && (
                <div className="space-y-1.5 rounded-lg border border-emerald-500/35 bg-emerald-500/[0.06] p-2.5">
                  <div className="font-semibold text-emerald-200">✓ FFmpeg 成片已渲染完成</div>
                  <video src={resolveMediaUrl(editableTimeline.exportedPreviewUrl)} controls className="aspect-video w-full rounded bg-black" />
                </div>
              )}

              {editableTimeline.exportError && (
                <p className="rounded border border-amber-500/30 bg-amber-500/10 px-2.5 py-1.5 text-[11px] text-amber-200">
                  {editableTimeline.exportError}
                </p>
              )}

              {(editableTimeline.exportScript || editableTimeline.srtContent) && (
                <div className="grid grid-cols-1 gap-2 lg:grid-cols-2">
                  {editableTimeline.exportScript && (
                    <div className="space-y-1 rounded-lg border border-white/[0.08] bg-[#09090b] p-2">
                      <div className="flex items-center justify-between">
                        <span className="font-medium text-zinc-300">FFmpeg 多轨混音导出命令</span>
                        <Button variant="ghost" size="sm" onClick={() => copyText(editableTimeline.exportScript!, 'FFmpeg 命令')}>
                          <Copy size={11} />
                          <span>复制命令</span>
                        </Button>
                      </div>
                      <pre className="max-h-36 overflow-auto whitespace-pre-wrap rounded bg-black/50 p-2 font-mono text-[10px] text-sky-200">
                        {editableTimeline.exportScript}
                      </pre>
                    </div>
                  )}
                  {editableTimeline.srtContent && (
                    <div className="space-y-1 rounded-lg border border-white/[0.08] bg-[#09090b] p-2">
                      <div className="flex items-center justify-between">
                        <span className="font-medium text-zinc-300">SRT 中文字幕稿</span>
                        <Button variant="ghost" size="sm" onClick={() => downloadSrt(editableTimeline.srtContent!, editableTimeline.title)}>
                          <Download size={11} />
                          <span>下载 .srt</span>
                        </Button>
                      </div>
                      <pre className="max-h-36 overflow-auto whitespace-pre-wrap rounded bg-black/50 p-2 font-mono text-[10px] text-emerald-200">
                        {editableTimeline.srtContent}
                      </pre>
                    </div>
                  )}
                </div>
              )}
            </div>
          ) : (
            <p className="rounded-lg border border-dashed border-white/[0.08] p-4 text-center text-zinc-500">
              尚未建立时间线。点击上方“从当前场次一键装配 5 轨时间线”自动整合已采纳视频（优先口型版）、独立对白、音效、闪避 BGM 与 SRT 字幕。
            </p>
          )}
        </div>
      )}
    </section>
  )
}
