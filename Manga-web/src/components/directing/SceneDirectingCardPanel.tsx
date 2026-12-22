import { useEffect, useState } from 'react'
import { MessageSquareText, Plus, Save, Sparkles, Trash2 } from 'lucide-react'
import type { DialogueItemPayload, SceneUpsertPayload } from '@/api/storyboardSceneApi'
import type { NarrativeRealityMode, SceneView } from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Badge } from '@/components/ui/badge'

const REALITY_OPTIONS: Array<{ value: NarrativeRealityMode; label: string }> = [
  { value: 'PHYSICAL', label: '实景当下 (PHYSICAL)' },
  { value: 'FLASHBACK', label: '回忆闪回 (FLASHBACK)' },
  { value: 'INNER_SPACE', label: '识海/意识空间 (INNER_SPACE)' },
  { value: 'HALLUCINATION', label: '幻觉梦境 (HALLUCINATION)' },
  { value: 'VOICEOVER_MONTAGE', label: '画外音蒙太奇 (MONTAGE)' },
]

interface SceneDirectingCardPanelProps {
  scene: SceneView
  saving: boolean
  onSaveScene: (payload: SceneUpsertPayload) => Promise<void>
  onSaveDialogues: (dialogues: DialogueItemPayload[]) => Promise<void>
}

/** 场次导演卡与跨镜独立对白时间线编辑面板：修改标题不标脏，实质改动自动标脏受影响下游。 */
export default function SceneDirectingCardPanel({
  scene,
  saving,
  onSaveScene,
  onSaveDialogues,
}: SceneDirectingCardPanelProps) {
  const [title, setTitle] = useState(scene.title)
  const [realityMode, setRealityMode] = useState<NarrativeRealityMode>(scene.realityMode)
  const [coreConflict, setCoreConflict] = useState(scene.coreConflict ?? '')
  const [perspective, setPerspective] = useState(scene.perspective ?? '')
  const [emotionalArc, setEmotionalArc] = useState(scene.emotionalArc ?? '')
  const [lightingDirection, setLightingDirection] = useState(scene.lightingDirection ?? '')
  const [spatialAxis, setSpatialAxis] = useState(scene.spatialAxis ?? '')
  const [allowedAdaptation, setAllowedAdaptation] = useState(scene.directingNotes?.allowedAdaptation ?? '')
  const [focusPointsText, setFocusPointsText] = useState((scene.directingNotes?.audienceFocusPoints ?? []).join('\n'))
  const [exclusionsText, setExclusionsText] = useState((scene.directingNotes?.explicitExclusions ?? []).join('\n'))
  const [dialogues, setDialogues] = useState<DialogueItemPayload[]>([])

  useEffect(() => {
    setTitle(scene.title)
    setRealityMode(scene.realityMode)
    setCoreConflict(scene.coreConflict ?? '')
    setPerspective(scene.perspective ?? '')
    setEmotionalArc(scene.emotionalArc ?? '')
    setLightingDirection(scene.lightingDirection ?? '')
    setSpatialAxis(scene.spatialAxis ?? '')
    setAllowedAdaptation(scene.directingNotes?.allowedAdaptation ?? '')
    setFocusPointsText((scene.directingNotes?.audienceFocusPoints ?? []).join('\n'))
    setExclusionsText((scene.directingNotes?.explicitExclusions ?? []).join('\n'))
    setDialogues(
      scene.dialogues.map((d) => ({
        id: d.id,
        scriptDialogueId: d.scriptDialogueId,
        speakerAssetId: d.speakerAssetId,
        speakerName: d.speakerName ?? '',
        dialogueType: d.dialogueType || 'DIALOGUE',
        spokenText: d.spokenText,
        deliveryTone: d.deliveryTone ?? '',
        startOffsetMs: d.startOffsetMs ?? 0,
        endOffsetMs: d.endOffsetMs ?? undefined,
      })),
    )
  }, [scene])

  /** 提交场次导演卡与连续性圣经。 */
  const handleSaveCard = async () => {
    const parseLines = (raw: string) =>
      raw
        .split('\n')
        .map((line) => line.trim())
        .filter(Boolean)
    await onSaveScene({
      chapterId: scene.chapterId,
      scriptSceneId: scene.scriptSceneId,
      sceneAssetId: scene.sceneAssetId,
      title: title.trim() || scene.title,
      sceneCode: scene.sceneCode,
      realityMode,
      coreConflict,
      perspective,
      emotionalArc,
      lightingDirection,
      spatialAxis,
      directingNotes: {
        allowedAdaptation: allowedAdaptation.trim() || null,
        audienceFocusPoints: parseLines(focusPointsText),
        explicitExclusions: parseLines(exclusionsText),
        characterInitialStates: scene.directingNotes?.characterInitialStates ?? [],
      },
    })
  }

  /** 新增一条场次独立对白。 */
  const addDialogue = () => {
    const lastEnd = dialogues.length > 0 ? (dialogues[dialogues.length - 1].endOffsetMs ?? 0) : 0
    setDialogues((prev) => [
      ...prev,
      {
        speakerName: '',
        dialogueType: 'DIALOGUE',
        spokenText: '',
        deliveryTone: '',
        startOffsetMs: lastEnd,
        endOffsetMs: lastEnd + 3000,
      },
    ])
  }

  return (
    <div className="space-y-4">
      <section className="space-y-3 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <Sparkles size={14} className="text-amber-300" />
            <h3 className="text-xs font-semibold text-zinc-100">场次导演卡 &amp; 连续性圣经</h3>
            <Badge variant="secondary" className="font-mono text-[10px]">v{scene.contentVersion}</Badge>
          </div>
          <Button size="sm" disabled={saving} onClick={() => { void handleSaveCard() }}>
            <Save size={13} />
            <span>保存场次</span>
          </Button>
        </div>

        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          <label className="space-y-1">
            <span className="text-[11px] text-zinc-400">场次展示标题（仅展示，改名不标脏）</span>
            <Input value={title} onChange={(e) => setTitle(e.target.value)} maxLength={120} />
          </label>
          <label className="space-y-1">
            <span className="text-[11px] text-zinc-400">叙事时空（realityMode）</span>
            <select
              value={realityMode}
              onChange={(e) => setRealityMode(e.target.value as NarrativeRealityMode)}
              className="h-9 w-full rounded-lg border border-white/[0.1] bg-[#0c0c0e] px-2.5 text-xs text-zinc-100"
            >
              {REALITY_OPTIONS.map((opt) => (
                <option key={opt.value} value={opt.value}>{opt.label}</option>
              ))}
            </select>
          </label>
        </div>

        <label className="block space-y-1">
          <span className="text-[11px] text-zinc-400">核心冲突（静音观看时必须能读出的压力与动机）</span>
          <Input
            placeholder="例：女修要求交出功法，李江群要保住功法与修为"
            value={coreConflict}
            onChange={(e) => setCoreConflict(e.target.value)}
            maxLength={500}
          />
        </label>

        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          <label className="space-y-1">
            <span className="text-[11px] text-zinc-400">视角与空间基调</span>
            <Input
              placeholder="例：第三人称，黄昏云海上方，两人凌空相隔十米"
              value={perspective}
              onChange={(e) => setPerspective(e.target.value)}
              maxLength={200}
            />
          </label>
          <label className="space-y-1">
            <span className="text-[11px] text-zinc-400">情绪推进弧线</span>
            <Input
              placeholder="例：戒备 → 命令 → 威胁升级 → 决定抵抗"
              value={emotionalArc}
              onChange={(e) => setEmotionalArc(e.target.value)}
              maxLength={300}
            />
          </label>
        </div>

        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          <label className="space-y-1">
            <span className="text-[11px] text-zinc-400">本场唯一时间与主光源方向</span>
            <Input
              placeholder="例：黄昏斜阳从画右上方低角度打入"
              value={lightingDirection}
              onChange={(e) => setLightingDirection(e.target.value)}
              maxLength={200}
            />
          </label>
          <label className="space-y-1">
            <span className="text-[11px] text-zinc-400">180° 轴线与相对站位/高度</span>
            <Input
              placeholder="例：男主居画左偏低，女修居画右偏高，机位保持同侧"
              value={spatialAxis}
              onChange={(e) => setSpatialAxis(e.target.value)}
              maxLength={400}
            />
          </label>
        </div>

        <label className="block space-y-1">
          <span className="text-[11px] text-zinc-400">允许改编边界</span>
          <Input
            placeholder="例：严格忠实原台词；允许补全持剑与眼神回应微动作"
            value={allowedAdaptation}
            onChange={(e) => setAllowedAdaptation(e.target.value)}
          />
        </label>

        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          <label className="space-y-1">
            <span className="text-[11px] text-zinc-400">观众必须注意的关键事件（每行一条）</span>
            <Textarea
              rows={3}
              placeholder={'说到“交出”时看女修伸手\n说到“废去修为”时看李江群握剑'}
              value={focusPointsText}
              onChange={(e) => setFocusPointsText(e.target.value)}
            />
          </label>
          <label className="space-y-1">
            <span className="text-[11px] text-zinc-400">本场明确排除项（每行一条）</span>
            <Textarea
              rows={3}
              placeholder={'无依据的神魂显形\n背后俯身靠近\n符文遮脸与闪白转场'}
              value={exclusionsText}
              onChange={(e) => setExclusionsText(e.target.value)}
            />
          </label>
        </div>
      </section>

      <section className="space-y-3 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <MessageSquareText size={14} className="text-sky-300" />
            <h3 className="text-xs font-semibold text-zinc-100">场次独立对白轨（支持一句台词跨多镜）</h3>
          </div>
          <div className="flex items-center gap-1.5">
            <Button variant="secondary" size="sm" onClick={addDialogue}>
              <Plus size={13} />
              <span>加台词</span>
            </Button>
            <Button
              size="sm"
              disabled={saving}
              onClick={() => { void onSaveDialogues(dialogues.filter((d) => d.spokenText.trim())) }}
            >
              <Save size={13} />
              <span>保存对白轨</span>
            </Button>
          </div>
        </div>

        {dialogues.length === 0 ? (
          <p className="rounded-lg border border-dashed border-white/[0.08] px-3 py-4 text-center text-xs text-zinc-500">
            本场尚无独立对白。添加后可在不同镜头中通过“触发对白 + 说话者是否入画”自然实现跨镜对白。
          </p>
        ) : (
          <div className="space-y-2">
            {dialogues.map((dlg, idx) => (
              <div key={dlg.id ?? `new-${idx}`} className="space-y-2 rounded-lg border border-white/[0.08] bg-[#0d0d10] p-2.5">
                <div className="grid grid-cols-[110px_110px_90px_90px_auto] items-center gap-1.5">
                  <Input
                    placeholder="说话人"
                    value={dlg.speakerName ?? ''}
                    onChange={(e) => setDialogues((prev) => prev.map((it, i) => (i === idx ? { ...it, speakerName: e.target.value } : it)))}
                  />
                  <Input
                    placeholder="语气副文本"
                    value={dlg.deliveryTone ?? ''}
                    onChange={(e) => setDialogues((prev) => prev.map((it, i) => (i === idx ? { ...it, deliveryTone: e.target.value } : it)))}
                  />
                  <Input
                    type="number"
                    min={0}
                    placeholder="起(ms)"
                    title="场次起始偏移(ms)"
                    value={dlg.startOffsetMs ?? 0}
                    onChange={(e) => setDialogues((prev) => prev.map((it, i) => (i === idx ? { ...it, startOffsetMs: Number(e.target.value) || 0 } : it)))}
                  />
                  <Input
                    type="number"
                    min={0}
                    placeholder="止(ms)"
                    title="场次结束偏移(ms)"
                    value={dlg.endOffsetMs ?? ''}
                    onChange={(e) => setDialogues((prev) => prev.map((it, i) => (i === idx ? { ...it, endOffsetMs: e.target.value ? Number(e.target.value) : undefined } : it)))}
                  />
                  <Button
                    variant="ghost"
                    size="icon"
                    aria-label="删除台词"
                    onClick={() => setDialogues((prev) => prev.filter((_, i) => i !== idx))}
                  >
                    <Trash2 size={13} />
                  </Button>
                </div>
                <Textarea
                  rows={2}
                  placeholder="输入原台词或旁白文本"
                  value={dlg.spokenText}
                  onChange={(e) => setDialogues((prev) => prev.map((it, i) => (i === idx ? { ...it, spokenText: e.target.value } : it)))}
                />
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  )
}
