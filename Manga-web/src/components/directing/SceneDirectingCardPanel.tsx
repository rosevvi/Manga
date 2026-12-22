import { useEffect, useState } from 'react'
import { MapPin, MessageSquareText, Plus, Save, ShieldCheck, Sparkles, Trash2 } from 'lucide-react'
import type { DialogueItemPayload, SceneUpsertPayload } from '@/api/storyboardSceneApi'
import type {
  DirectingAssetOption,
  NarrativeRealityMode,
  QcBudgetPolicy,
  SceneView,
  SpatialSlot,
} from '@/types/storyboardScene'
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
  assets: DirectingAssetOption[]
  saving: boolean
  onSaveScene: (payload: SceneUpsertPayload) => Promise<void>
  onSaveDialogues: (dialogues: DialogueItemPayload[]) => Promise<void>
  onSaveBudgetPolicy: (policy: QcBudgetPolicy) => Promise<void>
  onSaveSceneSpatialSlots: (assetId: number, slots: SpatialSlot[]) => Promise<void>
}

/** 场次导演卡、场景槽位、跨镜独立对白时间线与质量熔断策略面板（修改标题或策略不触发下游标脏）。 */
export default function SceneDirectingCardPanel({
  scene,
  assets,
  saving,
  onSaveScene,
  onSaveDialogues,
  onSaveBudgetPolicy,
  onSaveSceneSpatialSlots,
}: SceneDirectingCardPanelProps) {
  const sceneAssets = assets.filter((a) => a.assetKind === 'SCENE')
  const characterAssets = assets.filter((a) => a.assetKind === 'CHARACTER')

  const [title, setTitle] = useState(scene.title)
  const [sceneAssetId, setSceneAssetId] = useState<string>(scene.sceneAssetId ? String(scene.sceneAssetId) : '')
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

  // 场景资产可站位槽位编辑
  const boundSceneAsset = sceneAssets.find((a) => String(a.assetId) === sceneAssetId) ?? null
  const [slots, setSlots] = useState<SpatialSlot[]>(boundSceneAsset?.spatialSlots ?? [])

  // P3 熔断与 VLM 准入策略（保存不触发下游标脏）
  const [maxTakesPerShot, setMaxTakesPerShot] = useState(scene.directingNotes?.qcBudgetPolicy?.maxTakesPerShot ?? 4)
  const [maxSceneCostCents, setMaxSceneCostCents] = useState(scene.directingNotes?.qcBudgetPolicy?.maxSceneCostCents ?? 5000)
  const [maxConsecutiveDefect, setMaxConsecutiveDefect] = useState(scene.directingNotes?.qcBudgetPolicy?.maxConsecutiveSameDefect ?? 2)
  const [vlmMinSamples, setVlmMinSamples] = useState(scene.directingNotes?.qcBudgetPolicy?.vlmMinSamplesPerDimension ?? 3)
  const [vlmMinAccuracy, setVlmMinAccuracy] = useState(scene.directingNotes?.qcBudgetPolicy?.vlmMinAccuracy ?? 0.8)

  useEffect(() => {
    setTitle(scene.title)
    setSceneAssetId(scene.sceneAssetId ? String(scene.sceneAssetId) : '')
    setRealityMode(scene.realityMode)
    setCoreConflict(scene.coreConflict ?? '')
    setPerspective(scene.perspective ?? '')
    setEmotionalArc(scene.emotionalArc ?? '')
    setLightingDirection(scene.lightingDirection ?? '')
    setSpatialAxis(scene.spatialAxis ?? '')
    setAllowedAdaptation(scene.directingNotes?.allowedAdaptation ?? '')
    setFocusPointsText((scene.directingNotes?.audienceFocusPoints ?? []).join('\n'))
    setExclusionsText((scene.directingNotes?.explicitExclusions ?? []).join('\n'))
    setMaxTakesPerShot(scene.directingNotes?.qcBudgetPolicy?.maxTakesPerShot ?? 4)
    setMaxSceneCostCents(scene.directingNotes?.qcBudgetPolicy?.maxSceneCostCents ?? 5000)
    setMaxConsecutiveDefect(scene.directingNotes?.qcBudgetPolicy?.maxConsecutiveSameDefect ?? 2)
    setVlmMinSamples(scene.directingNotes?.qcBudgetPolicy?.vlmMinSamplesPerDimension ?? 3)
    setVlmMinAccuracy(scene.directingNotes?.qcBudgetPolicy?.vlmMinAccuracy ?? 0.8)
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

  useEffect(() => {
    setSlots(boundSceneAsset?.spatialSlots ?? [])
  }, [boundSceneAsset?.assetId, boundSceneAsset?.spatialSlots])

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
      sceneAssetId: sceneAssetId ? Number(sceneAssetId) : null,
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
          <span className="text-[11px] text-zinc-400">绑定唯一场景资产（锁定空间布局、光源与首帧优先参考）</span>
          <select
            value={sceneAssetId}
            onChange={(e) => setSceneAssetId(e.target.value)}
            className="h-9 w-full rounded-lg border border-white/[0.1] bg-[#0c0c0e] px-2.5 text-xs text-zinc-100"
          >
            <option value="">未绑定场景资产</option>
            {sceneAssets.map((a) => (
              <option key={a.assetId} value={a.assetId}>
                {a.displayName}（{a.visuals.filter((v) => v.currentArtifactId).length} 张设定图）
              </option>
            ))}
          </select>
        </label>

        {boundSceneAsset && (
          <div className="space-y-2 rounded-lg border border-white/[0.06] bg-[#0d0d10] p-2.5">
            <div className="flex items-center justify-between gap-2">
              <span className="flex items-center gap-1 text-[11px] font-medium text-zinc-300">
                <MapPin size={12} className="text-emerald-300" />
                <span>场景可站位槽位（稳定停留锚点，不锁死移动镜头）</span>
              </span>
              <div className="flex gap-1">
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => setSlots((prev) => [...prev, { slotName: '', relativePosition: '', relativeHeight: '', defaultFacing: '' }])}
                >
                  <Plus size={12} />
                  <span>加槽位</span>
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={saving}
                  onClick={() => {
                    void onSaveSceneSpatialSlots(boundSceneAsset.assetId, slots.filter((s) => s.slotName.trim()))
                  }}
                >
                  <span>保存槽位</span>
                </Button>
              </div>
            </div>
            {slots.length === 0 ? (
              <p className="text-[11px] text-zinc-500">暂无槽位，可按“云海左偏低 / 对立面偏高半身位”添加常用站位参考。</p>
            ) : (
              <div className="space-y-1.5">
                {slots.map((slot, idx) => (
                  <div key={idx} className="grid grid-cols-[1fr_1fr_90px_auto] gap-1">
                    <Input
                      placeholder="槽位名"
                      value={slot.slotName}
                      onChange={(e) => setSlots((p) => p.map((x, i) => (i === idx ? { ...x, slotName: e.target.value } : x)))}
                    />
                    <Input
                      placeholder="相对位置"
                      value={slot.relativePosition ?? ''}
                      onChange={(e) => setSlots((p) => p.map((x, i) => (i === idx ? { ...x, relativePosition: e.target.value } : x)))}
                    />
                    <Input
                      placeholder="高度"
                      value={slot.relativeHeight ?? ''}
                      onChange={(e) => setSlots((p) => p.map((x, i) => (i === idx ? { ...x, relativeHeight: e.target.value } : x)))}
                    />
                    <Button variant="ghost" size="icon" onClick={() => setSlots((p) => p.filter((_, i) => i !== idx))}>
                      <Trash2 size={12} />
                    </Button>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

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
                <div className="grid grid-cols-2 items-center gap-1.5 sm:grid-cols-[120px_110px_80px_80px_auto]">
                  <select
                    value={dlg.speakerAssetId ? String(dlg.speakerAssetId) : ''}
                    onChange={(e) => {
                      const asset = characterAssets.find((a) => String(a.assetId) === e.target.value)
                      setDialogues((prev) =>
                        prev.map((it, i) => (i === idx
                          ? { ...it, speakerAssetId: asset?.assetId ?? null, speakerName: asset?.displayName ?? it.speakerName }
                          : it)),
                      )
                    }}
                    className="h-9 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
                  >
                    <option value="">{dlg.speakerName || '选择说话角色'}</option>
                    {characterAssets.map((c) => (
                      <option key={c.assetId} value={c.assetId}>{c.displayName}</option>
                    ))}
                  </select>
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

      {/* P3 重试次数、预算熔断与 VLM 自动预警门槛（管理态，修改不标脏） */}
      <section className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <ShieldCheck size={14} className="text-emerald-300" />
            <h3 className="text-xs font-semibold text-zinc-100">P3 熔断保护 &amp; VLM 准入门槛</h3>
          </div>
          <Button
            variant="secondary"
            size="sm"
            disabled={saving}
            onClick={() => {
              void onSaveBudgetPolicy({
                maxTakesPerShot,
                maxSceneCostCents,
                maxConsecutiveSameDefect: maxConsecutiveDefect,
                vlmMinSamplesPerDimension: vlmMinSamples,
                vlmMinAccuracy,
                vlmMaxFalseNegativeRate: 0.15,
              })
            }}
          >
            <Save size={12} />
            <span>保存策略</span>
          </Button>
        </div>
        <div className="grid grid-cols-2 gap-2 sm:grid-cols-5">
          <label className="space-y-1">
            <span className="text-[10px] text-zinc-400">单镜候选上限</span>
            <Input type="number" min={1} max={20} value={maxTakesPerShot} onChange={(e) => setMaxTakesPerShot(Number(e.target.value) || 4)} />
          </label>
          <label className="space-y-1">
            <span className="text-[10px] text-zinc-400">整场预算(分)</span>
            <Input type="number" min={100} step={100} value={maxSceneCostCents} onChange={(e) => setMaxSceneCostCents(Number(e.target.value) || 5000)} />
          </label>
          <label className="space-y-1">
            <span className="text-[10px] text-zinc-400">连续同缺陷熔断</span>
            <Input type="number" min={1} max={10} value={maxConsecutiveDefect} onChange={(e) => setMaxConsecutiveDefect(Number(e.target.value) || 2)} />
          </label>
          <label className="space-y-1">
            <span className="text-[10px] text-zinc-400">VLM 最小样本</span>
            <Input type="number" min={1} max={50} value={vlmMinSamples} onChange={(e) => setVlmMinSamples(Number(e.target.value) || 3)} />
          </label>
          <label className="space-y-1">
            <span className="text-[10px] text-zinc-400">VLM 准确率门槛</span>
            <Input type="number" min={0.5} max={1} step={0.05} value={vlmMinAccuracy} onChange={(e) => setVlmMinAccuracy(Number(e.target.value) || 0.8)} />
          </label>
        </div>
      </section>
    </div>
  )
}
