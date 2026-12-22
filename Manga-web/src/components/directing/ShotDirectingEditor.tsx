import { useEffect, useState } from 'react'
import { AlertTriangle, CheckSquare, Layers, Plus, Save, ShieldAlert, Trash2, WandSparkles } from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import type { ShotDirectingPayload } from '@/api/storyboardSceneApi'
import type {
  CharacterShotState,
  DialogueView,
  DirectingAssetOption,
  MotionDifficulty,
  ShotDirectingView,
  ShotDriveMode,
  ShotPromptCompileResponse,
  ShotReferencePlanResponse,
  ShotRequiredEvent,
  SpatialSlot,
} from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Badge } from '@/components/ui/badge'

const DRIVE_MODE_OPTIONS: Array<{ value: ShotDriveMode; label: string }> = [
  { value: 'I2V', label: '首帧驱动 (I2V · 主力)' },
  { value: 'FLF2V', label: '首尾帧闭环 (FLF2V)' },
  { value: 'MOTION_REF', label: '动作参考 (MOTION_REF)' },
  { value: 'MULTI_REF', label: '多图参考 (MULTI_REF)' },
  { value: 'TEXT', label: '纯文生 (TEXT)' },
]

const DIFFICULTY_OPTIONS: MotionDifficulty[] = ['L1', 'L2', 'L3', 'L4', 'L5']

interface ShotDirectingEditorProps {
  shot: ShotDirectingView
  dialogues: DialogueView[]
  assets: DirectingAssetOption[]
  sceneSpatialSlots: SpatialSlot[]
  saving: boolean
  compiledPrompt: ShotPromptCompileResponse | null
  referencePlan: ShotReferencePlanResponse | null
  compiling: boolean
  onSaveShot: (payload: ShotDirectingPayload) => Promise<void>
  onCompile: (target: 'FIRST_FRAME' | 'LAST_FRAME' | 'VIDEO', nativeAudio: boolean) => Promise<void>
  onInspectReferencePlan: (target: 'FIRST_FRAME' | 'LAST_FRAME' | 'VIDEO') => Promise<void>
}

/** 单镜 V2 行动意图、起止三态、角色多态衣橱绑定、关键验收事件与参考图优先级门禁编辑器。 */
export default function ShotDirectingEditor({
  shot,
  dialogues,
  assets,
  sceneSpatialSlots,
  saving,
  compiledPrompt,
  referencePlan,
  compiling,
  onSaveShot,
  onCompile,
  onInspectReferencePlan,
}: ShotDirectingEditorProps) {
  const characterAssets = assets.filter((a) => a.assetKind === 'CHARACTER')
  const propAssets = assets.filter((a) => a.assetKind === 'PROP')

  const [purpose, setPurpose] = useState(shot.purpose ?? '')
  const [shotType, setShotType] = useState(shot.shotType ?? '')
  const [cameraMovement, setCameraMovement] = useState(shot.cameraMovement ?? '')
  const [driveMode, setDriveMode] = useState<ShotDriveMode>(shot.driveMode)
  const [motionDifficulty, setMotionDifficulty] = useState<MotionDifficulty>(shot.motionDifficulty)
  const [editDurationMs, setEditDurationMs] = useState(shot.editDurationMs ?? (shot.durationSeconds || 4) * 1000)
  const [generationDurationMs, setGenerationDurationMs] = useState(shot.generationDurationMs ?? 4000)
  const [startState, setStartState] = useState(shot.startState ?? '')
  const [coreChange, setCoreChange] = useState(shot.coreChange ?? '')
  const [endState, setEndState] = useState(shot.endState ?? '')
  const [carryOver, setCarryOver] = useState(shot.continuityState?.carryOverFromPrev ?? '')
  const [depthOfField, setDepthOfField] = useState(shot.continuityState?.depthOfField ?? '')
  const [mustShowText, setMustShowText] = useState((shot.continuityState?.mustShow ?? []).join('、'))
  const [constraintsText, setConstraintsText] = useState((shot.continuityState?.constraints ?? []).join('\n'))
  const [soundEffect, setSoundEffect] = useState(shot.soundEffect ?? '')
  const [triggerDialogueId, setTriggerDialogueId] = useState<string>(
    shot.continuityState?.trigger?.dialogueId ? String(shot.continuityState.trigger.dialogueId) : '',
  )
  const [triggerCue, setTriggerCue] = useState(shot.continuityState?.trigger?.cueText ?? '')
  const [triggerOffsetMs, setTriggerOffsetMs] = useState<string>(
    shot.continuityState?.trigger?.cueOffsetMs != null ? String(shot.continuityState.trigger.cueOffsetMs) : '',
  )
  const [speakerVisible, setSpeakerVisible] = useState<boolean>(
    shot.continuityState?.trigger?.speakerVisible ?? true,
  )
  const [characterStates, setCharacterStates] = useState<CharacterShotState[]>(
    shot.continuityState?.characterStates ?? [],
  )
  const [requiredEvents, setRequiredEvents] = useState<ShotRequiredEvent[]>(
    shot.continuityState?.requiredEvents ?? [],
  )
  const [nativeAudio, setNativeAudio] = useState(true)

  useEffect(() => {
    setPurpose(shot.purpose ?? '')
    setShotType(shot.shotType ?? '')
    setCameraMovement(shot.cameraMovement ?? '')
    setDriveMode(shot.driveMode)
    setMotionDifficulty(shot.motionDifficulty)
    setEditDurationMs(shot.editDurationMs ?? (shot.durationSeconds || 4) * 1000)
    setGenerationDurationMs(shot.generationDurationMs ?? 4000)
    setStartState(shot.startState ?? '')
    setCoreChange(shot.coreChange ?? '')
    setEndState(shot.endState ?? '')
    setCarryOver(shot.continuityState?.carryOverFromPrev ?? '')
    setDepthOfField(shot.continuityState?.depthOfField ?? '')
    setMustShowText((shot.continuityState?.mustShow ?? []).join('、'))
    setConstraintsText((shot.continuityState?.constraints ?? []).join('\n'))
    setSoundEffect(shot.soundEffect ?? '')
    setTriggerDialogueId(shot.continuityState?.trigger?.dialogueId ? String(shot.continuityState.trigger.dialogueId) : '')
    setTriggerCue(shot.continuityState?.trigger?.cueText ?? '')
    setTriggerOffsetMs(shot.continuityState?.trigger?.cueOffsetMs != null ? String(shot.continuityState.trigger.cueOffsetMs) : '')
    setSpeakerVisible(shot.continuityState?.trigger?.speakerVisible ?? true)
    setCharacterStates(shot.continuityState?.characterStates ?? [])
    setRequiredEvents(shot.continuityState?.requiredEvents ?? [])
  }, [shot])

  /** 保存单镜导演契约（仅实质语义变更递增版本并精准标脏）。 */
  const handleSave = async () => {
    const selectedDialogue = dialogues.find((d) => String(d.id) === triggerDialogueId)
    const mustShow = mustShowText.split(/[、,，\n]/).map((s) => s.trim()).filter(Boolean)
    const constraints = constraintsText.split('\n').map((s) => s.trim()).filter(Boolean)
    await onSaveShot({
      sceneId: shot.sceneId,
      purpose,
      shotType,
      cameraMovement,
      driveMode,
      motionDifficulty,
      durationSeconds: Math.max(1, Math.round(editDurationMs / 1000)),
      editDurationMs,
      generationDurationMs,
      startState,
      coreChange,
      endState,
      soundEffect,
      continuityState: {
        characterStates,
        trigger: triggerDialogueId || triggerCue.trim() || triggerOffsetMs
          ? {
            dialogueId: selectedDialogue?.id ?? null,
            speakerAssetId: selectedDialogue?.speakerAssetId ?? null,
            speakerName: selectedDialogue?.speakerName ?? null,
            cueText: triggerCue.trim() || null,
            cueOffsetMs: triggerOffsetMs ? Number(triggerOffsetMs) : null,
            speakerVisible,
          }
          : null,
        mustShow,
        depthOfField: depthOfField.trim() || null,
        constraints,
        requiredEvents: requiredEvents.filter((ev) => ev.event.trim()),
        carryOverFromPrev: carryOver.trim() || null,
      },
    })
  }

  /** 新增一条跨镜角色状态记录。 */
  const addCharacterState = () => {
    setCharacterStates((prev) => [
      ...prev,
      {
        assetId: null,
        assetName: '',
        visualId: null,
        relativePosition: '',
        relativeHeight: '',
        posture: '',
        facing: '',
        holdingHand: '',
        propAssetId: null,
        propName: '',
        propState: '',
        expression: '',
      },
    ])
  }

  /** 新增一条结构化必检关键事件（供 P3 人工门禁一票否决与加密抽帧规划使用）。 */
  const addRequiredEvent = () => {
    setRequiredEvents((prev) => [
      ...prev,
      {
        event: '',
        startMs: 500,
        endMs: Math.min(editDurationMs, 2200),
        hardGate: true,
      },
    ])
  }

  return (
    <div className="space-y-3.5 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Badge variant="secondary" className="font-mono text-[10px]">{shot.shotNumber}</Badge>
          <h3 className="text-xs font-semibold text-zinc-100">{shot.title}</h3>
          <Badge variant="secondary" className="text-[10px]">语义 v{shot.contentVersion}</Badge>
        </div>
        <Button size="sm" disabled={saving} onClick={() => { void handleSave() }}>
          <Save size={13} />
          <span>保存导演规格</span>
        </Button>
      </div>

      {shot.validationIssues.length > 0 && (
        <div className="space-y-1.5 rounded-lg border border-amber-500/30 bg-amber-500/10 p-2.5 text-xs text-amber-200">
          {shot.validationIssues.map((issue, idx) => (
            <div key={`${issue.code}-${idx}`} className="flex items-start gap-1.5">
              <AlertTriangle size={13} className="mt-0.5 shrink-0" />
              <span>
                <strong className="mr-1">[{issue.severity}]</strong>
                {issue.message}
              </span>
            </div>
          ))}
        </div>
      )}

      <label className="block space-y-1">
        <span className="text-[11px] text-zinc-400">镜头叙事目的（静音观看时观众应看懂什么）</span>
        <Input
          placeholder="例：让观众看出李江群听见“废去修为”后决定抵抗"
          value={purpose}
          onChange={(e) => setPurpose(e.target.value)}
        />
      </label>

      <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">驱动模式</span>
          <select
            value={driveMode}
            onChange={(e) => setDriveMode(e.target.value as ShotDriveMode)}
            className="h-9 w-full rounded-lg border border-white/[0.1] bg-[#0c0c0e] px-2 text-xs text-zinc-100"
          >
            {DRIVE_MODE_OPTIONS.map((opt) => (
              <option key={opt.value} value={opt.value}>{opt.label}</option>
            ))}
          </select>
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">动作难度</span>
          <select
            value={motionDifficulty}
            onChange={(e) => setMotionDifficulty(e.target.value as MotionDifficulty)}
            className="h-9 w-full rounded-lg border border-white/[0.1] bg-[#0c0c0e] px-2 text-xs text-zinc-100"
          >
            {DIFFICULTY_OPTIONS.map((lvl) => (
              <option key={lvl} value={lvl}>{lvl}</option>
            ))}
          </select>
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">剪辑目标时长 (ms)</span>
          <Input
            type="number"
            min={500}
            step={100}
            value={editDurationMs}
            onChange={(e) => setEditDurationMs(Number(e.target.value) || 2500)}
          />
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">模型生成时长 (ms)</span>
          <Input
            type="number"
            min={1000}
            step={1000}
            value={generationDurationMs}
            onChange={(e) => setGenerationDurationMs(Number(e.target.value) || 4000)}
          />
        </label>
      </div>

      <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">景别与机位</span>
          <Input placeholder="例：侧面中近景 / 越肩中景" value={shotType} onChange={(e) => setShotType(e.target.value)} />
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">单一主导运镜</span>
          <Input placeholder="例：固定机位 / 缓推" value={cameraMovement} onChange={(e) => setCameraMovement(e.target.value)} />
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">景深与焦平面</span>
          <Input placeholder="例：T2.8 浅景深聚焦说话者" value={depthOfField} onChange={(e) => setDepthOfField(e.target.value)} />
        </label>
      </div>

      <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">起始状态（留足动作余量）</span>
          <Textarea rows={2} value={startState} onChange={(e) => setStartState(e.target.value)} />
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">核心变化（本镜唯一主动作）</span>
          <Textarea rows={2} value={coreChange} onChange={(e) => setCoreChange(e.target.value)} />
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">结束状态（留给下一镜衔接）</span>
          <Textarea rows={2} value={endState} onChange={(e) => setEndState(e.target.value)} />
        </label>
      </div>

      <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">承接上一镜锚点（防分镜断裂与漂移）</span>
          <Input value={carryOver} onChange={(e) => setCarryOver(e.target.value)} placeholder="例：承接上一镜女修伸手命令停住" />
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">构图必露元素 mustShow（顿号分隔）</span>
          <Input value={mustShowText} onChange={(e) => setMustShowText(e.target.value)} placeholder="例：眼睛、右手、剑柄" />
        </label>
      </div>

      <div className="grid grid-cols-1 gap-2 rounded-lg border border-white/[0.06] bg-[#0e0e11] p-2.5 sm:grid-cols-4">
        <label className="space-y-1 sm:col-span-2">
          <span className="text-[11px] text-zinc-400">触发动作的场次对白（支持跨镜）</span>
          <select
            value={triggerDialogueId}
            onChange={(e) => setTriggerDialogueId(e.target.value)}
            className="h-9 w-full rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
          >
            <option value="">不绑定对白触发</option>
            {dialogues.map((d) => (
              <option key={d.id} value={d.id}>
                [{d.speakerName || '旁白'}] {d.spokenText.slice(0, 26)}
              </option>
            ))}
          </select>
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">触发关键词 / 偏移(ms)</span>
          <div className="flex gap-1">
            <Input placeholder="如:废去" value={triggerCue} onChange={(e) => setTriggerCue(e.target.value)} />
            <Input
              type="number"
              min={0}
              placeholder="ms"
              className="w-20"
              value={triggerOffsetMs}
              onChange={(e) => setTriggerOffsetMs(e.target.value)}
            />
          </div>
        </label>
        <label className="flex items-end pb-1.5 text-xs text-zinc-300">
          <input
            type="checkbox"
            checked={speakerVisible}
            onChange={(e) => setSpeakerVisible(e.target.checked)}
            className="mr-2"
          />
          <span>说话者画内可见</span>
        </label>
      </div>

      {/* P2 跨镜人物物理状态 + 资产多态衣橱与场景槽位绑定 */}
      <div className="space-y-2">
        <div className="flex items-center justify-between">
          <span className="text-[11px] font-medium text-zinc-300">跨镜人物物理状态（绑定角色资产、多态衣橱、道具与站位）</span>
          <Button variant="secondary" size="sm" onClick={addCharacterState}>
            <Plus size={12} />
            <span>添加角色状态</span>
          </Button>
        </div>
        {characterStates.map((cs, idx) => {
          const charAsset = characterAssets.find((a) => a.assetId === cs.assetId)
          return (
            <div key={idx} className="space-y-1.5 rounded-lg border border-white/[0.07] bg-[#0d0d10] p-2.5">
              <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-5">
                <select
                  value={cs.assetId ? String(cs.assetId) : ''}
                  onChange={(e) => {
                    const picked = characterAssets.find((a) => String(a.assetId) === e.target.value)
                    setCharacterStates((p) => p.map((x, i) => (i === idx
                      ? {
                        ...x,
                        assetId: picked?.assetId ?? null,
                        assetName: picked?.displayName ?? x.assetName,
                        visualId: picked?.primaryVisualId ?? null,
                      }
                      : x)))
                  }}
                  className="h-9 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
                >
                  <option value="">{cs.assetName || '选择角色资产'}</option>
                  {characterAssets.map((a) => (
                    <option key={a.assetId} value={a.assetId}>{a.displayName}</option>
                  ))}
                </select>
                <select
                  value={cs.visualId ? String(cs.visualId) : ''}
                  disabled={!charAsset}
                  onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx
                    ? { ...x, visualId: e.target.value ? Number(e.target.value) : null } : x)))}
                  className="h-9 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100 disabled:opacity-50"
                >
                  <option value="">默认造型基准图</option>
                  {(charAsset?.visuals ?? []).map((v) => (
                    <option key={v.visualId} value={v.visualId}>
                      {v.displayName}{v.variantTag ? ` [${v.variantTag}]` : ''}
                    </option>
                  ))}
                </select>
                <select
                  value={cs.propAssetId ? String(cs.propAssetId) : ''}
                  onChange={(e) => {
                    const prop = propAssets.find((a) => String(a.assetId) === e.target.value)
                    setCharacterStates((p) => p.map((x, i) => (i === idx
                      ? { ...x, propAssetId: prop?.assetId ?? null, propName: prop?.displayName ?? x.propName } : x)))
                  }}
                  className="h-9 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
                >
                  <option value="">{cs.propName || '选择关键道具'}</option>
                  {propAssets.map((a) => (
                    <option key={a.assetId} value={a.assetId}>{a.displayName}</option>
                  ))}
                </select>
                {sceneSpatialSlots.length > 0 ? (
                  <select
                    value=""
                    onChange={(e) => {
                      const slot = sceneSpatialSlots.find((s) => s.slotName === e.target.value)
                      if (!slot) return
                      setCharacterStates((p) => p.map((x, i) => (i === idx
                        ? {
                          ...x,
                          relativePosition: slot.relativePosition || slot.slotName,
                          relativeHeight: slot.relativeHeight || x.relativeHeight,
                          facing: slot.defaultFacing || x.facing,
                        }
                        : x)))
                    }}
                    className="h-9 rounded-lg border border-emerald-500/30 bg-[#09090b] px-2 text-xs text-emerald-200"
                  >
                    <option value="">套用场景槽位...</option>
                    {sceneSpatialSlots.map((s) => (
                      <option key={s.slotName} value={s.slotName}>{s.slotName}</option>
                    ))}
                  </select>
                ) : (
                  <Input
                    placeholder="角色名（手动）"
                    value={cs.assetName ?? ''}
                    onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx ? { ...x, assetName: e.target.value } : x)))}
                  />
                )}
                <div className="flex justify-end">
                  <Button variant="ghost" size="icon" onClick={() => setCharacterStates((p) => p.filter((_, i) => i !== idx))}>
                    <Trash2 size={12} />
                  </Button>
                </div>
              </div>
              <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-5">
                <Input placeholder="相对位置(画左/画右)" value={cs.relativePosition ?? ''} onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx ? { ...x, relativePosition: e.target.value } : x)))} />
                <Input placeholder="相对高度(偏低/偏高)" value={cs.relativeHeight ?? ''} onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx ? { ...x, relativeHeight: e.target.value } : x)))} />
                <Input placeholder="姿态(凌空侧身)" value={cs.posture ?? ''} onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx ? { ...x, posture: e.target.value } : x)))} />
                <Input placeholder="朝向(向右上方)" value={cs.facing ?? ''} onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx ? { ...x, facing: e.target.value } : x)))} />
                <Input placeholder="持物手(右手)" value={cs.holdingHand ?? ''} onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx ? { ...x, holdingHand: e.target.value } : x)))} />
                <Input placeholder="道具名称" value={cs.propName ?? ''} onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx ? { ...x, propName: e.target.value } : x)))} />
                <Input placeholder="道具状态(已出鞘斜垂)" value={cs.propState ?? ''} onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx ? { ...x, propState: e.target.value } : x)))} />
                <Input className="sm:col-span-3" placeholder="可视化表情(眉峰微压、闭口)" value={cs.expression ?? ''} onChange={(e) => setCharacterStates((p) => p.map((x, i) => (i === idx ? { ...x, expression: e.target.value } : x)))} />
              </div>
            </div>
          )
        })}
      </div>

      {/* P3 必检关键事件清单（一票否决硬门禁 + 驱动加密抽帧区间） */}
      <div className="space-y-2 rounded-lg border border-white/[0.07] bg-[#0e0e11] p-2.5">
        <div className="flex items-center justify-between gap-2">
          <span className="flex items-center gap-1.5 text-[11px] font-medium text-zinc-200">
            <CheckSquare size={12} className="text-amber-300" />
            <span>必检关键事件 requiredEvents（驱动加密抽帧区间与一票否决硬门禁）</span>
          </span>
          <Button variant="secondary" size="sm" onClick={addRequiredEvent}>
            <Plus size={12} />
            <span>添加验收事件</span>
          </Button>
        </div>
        {requiredEvents.length === 0 ? (
          <p className="text-[11px] text-zinc-500">
            建议声明 1–3 条硬门禁事件（如“右手由松握转为紧握剑柄 [700–2100ms]”），避免高美术分掩盖动作失败。
          </p>
        ) : (
          <div className="space-y-1.5">
            {requiredEvents.map((ev, idx) => (
              <div key={idx} className="grid grid-cols-2 items-center gap-1.5 sm:grid-cols-[1fr_84px_84px_110px_auto]">
                <Input
                  placeholder="关键事件描述（如：右手紧扣剑柄且保持闭口）"
                  value={ev.event}
                  onChange={(e) => setRequiredEvents((p) => p.map((x, i) => (i === idx ? { ...x, event: e.target.value } : x)))}
                />
                <Input
                  type="number"
                  min={0}
                  step={100}
                  placeholder="起(ms)"
                  value={ev.startMs ?? 0}
                  onChange={(e) => setRequiredEvents((p) => p.map((x, i) => (i === idx ? { ...x, startMs: Number(e.target.value) || 0 } : x)))}
                />
                <Input
                  type="number"
                  min={0}
                  step={100}
                  placeholder="止(ms)"
                  value={ev.endMs ?? ''}
                  onChange={(e) => setRequiredEvents((p) => p.map((x, i) => (i === idx ? { ...x, endMs: e.target.value ? Number(e.target.value) : null } : x)))}
                />
                <label className="inline-flex items-center gap-1.5 text-[11px] text-amber-200">
                  <input
                    type="checkbox"
                    checked={Boolean(ev.hardGate)}
                    onChange={(e) => setRequiredEvents((p) => p.map((x, i) => (i === idx ? { ...x, hardGate: e.target.checked } : x)))}
                  />
                  <span>一票否决</span>
                </label>
                <Button variant="ghost" size="icon" onClick={() => setRequiredEvents((p) => p.filter((_, i) => i !== idx))}>
                  <Trash2 size={12} />
                </Button>
              </div>
            ))}
          </div>
        )}
      </div>

      <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">硬禁令 constraints（每行一条，如“男主闭口”）</span>
          <Textarea rows={2} value={constraintsText} onChange={(e) => setConstraintsText(e.target.value)} />
        </label>
        <label className="space-y-1">
          <span className="text-[11px] text-zinc-400">环境与动作音效</span>
          <Textarea rows={2} value={soundEffect} onChange={(e) => setSoundEffect(e.target.value)} />
        </label>
      </div>

      {/* 分模式提示词编译器 + P2 确定性参考图优先级编排 */}
      <div className="space-y-2 rounded-lg border border-sky-500/25 bg-sky-500/[0.06] p-2.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <WandSparkles size={13} className="text-sky-300" />
            <span className="text-xs font-medium text-sky-100">分模式编译 &amp; 参考图优先级门禁</span>
            <label className="inline-flex items-center gap-1 text-[11px] text-zinc-300">
              <input type="checkbox" checked={nativeAudio} onChange={(e) => setNativeAudio(e.target.checked)} />
              <span>含原生对白</span>
            </label>
          </div>
          <div className="flex flex-wrap gap-1.5">
            <Button variant="secondary" size="sm" disabled={compiling} onClick={() => { void onInspectReferencePlan('FIRST_FRAME') }}>
              <Layers size={12} />
              <span>核查参考优先级</span>
            </Button>
            <Button variant="secondary" size="sm" disabled={compiling} onClick={() => { void onCompile('FIRST_FRAME', nativeAudio) }}>编译首帧稿</Button>
            <Button variant="secondary" size="sm" disabled={compiling} onClick={() => { void onCompile('LAST_FRAME', nativeAudio) }}>编译尾帧稿</Button>
            <Button size="sm" disabled={compiling} onClick={() => { void onCompile('VIDEO', nativeAudio) }}>编译动作视频稿</Button>
          </div>
        </div>

        {referencePlan && (
          <div className="space-y-1.5 rounded-md border border-white/[0.08] bg-[#09090b] p-2.5 text-xs">
            <div className="flex items-center justify-between text-[11px] text-zinc-400">
              <span>确定性参考优先级（{referencePlan.target}）：首帧 &gt; 场景 &gt; 角色变体 &gt; 道具 &gt; 画风</span>
              <span>共 {referencePlan.references.length} 项</span>
            </div>
            {referencePlan.blockingErrors.map((err, idx) => (
              <p key={`blk-${idx}`} className="flex items-center gap-1 text-[11px] text-red-300">
                <ShieldAlert size={12} />
                <span>[阻断] {err}</span>
              </p>
            ))}
            {referencePlan.warnings.map((w, idx) => (
              <p key={`warn-${idx}`} className="text-[11px] text-amber-300">⚠ {w}</p>
            ))}
            {referencePlan.references.length > 0 && (
              <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-4">
                {referencePlan.references.map((ref) => (
                  <div key={`${ref.priority}-${ref.role}-${ref.label}`} className="rounded border border-white/[0.08] bg-[#141417] p-1.5 text-[10px]">
                    <div className="flex items-center justify-between gap-1">
                      <Badge variant="secondary" className="text-[9px]">P{ref.priority} {ref.role}</Badge>
                      {ref.variantTag && <span className="text-emerald-300">{ref.variantTag}</span>}
                    </div>
                    {ref.previewUrl && (
                      <img src={resolveMediaUrl(ref.previewUrl)} alt={ref.label} className="mt-1 aspect-video w-full rounded object-cover" />
                    )}
                    <div className="mt-1 truncate text-zinc-200">{ref.label}</div>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

        {compiledPrompt && (
          <div className="space-y-1.5 rounded-md border border-white/[0.08] bg-[#09090b] p-2.5 text-xs">
            <div className="flex flex-wrap items-center gap-2 text-[11px] text-zinc-400">
              <span>目标：{compiledPrompt.target}</span>
              <span>模式：{compiledPrompt.resolvedDriveMode}</span>
              <span>草稿 {compiledPrompt.draftCharCount} 字</span>
              <span>最终提交 {compiledPrompt.providerCharCount} 字</span>
              <span>画风兜底注入：{compiledPrompt.styleInjectionApplied ? '是' : '否（由首帧锁定）'}</span>
            </div>
            {compiledPrompt.capabilityWarnings.map((w, idx) => (
              <p key={idx} className="text-[11px] text-amber-300">⚠ {w}</p>
            ))}
            <p className="whitespace-pre-wrap text-zinc-200">{compiledPrompt.finalProviderPrompt}</p>
          </div>
        )}
      </div>
    </div>
  )
}
