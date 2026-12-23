import { useEffect, useState } from 'react'
import { Activity, BarChart3, Box, Link2, Save } from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import type {
  MotionRefMeta,
  SceneMotionRoiResponse,
  ShotDirectingView,
} from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Badge } from '@/components/ui/badge'
import WhiteboxStagePrevizModal from './WhiteboxStagePrevizModal'

interface ShotMotionControlPanelProps {
  accessToken: string
  shot: ShotDirectingView
  motionRoi: SceneMotionRoiResponse | null
  saving: boolean
  onAttachMotionRef: (
    takeId: number,
    motionRefUrl: string | null,
    meta: MotionRefMeta,
    switchToMotionRefMode: boolean,
  ) => Promise<void>
}

/**
 * P5 L4/L5 复杂动作可控层面板：
 * 支持挂载外部参考动作视频（MOTION_REF）、启动浏览器轻量 3D 白模预演器导出起止姿态参考图，
 * 校验运镜来源互斥规则，并展示可控模式与常规 I2V/FLF2V 的 ROI 对比数据。
 */
export default function ShotMotionControlPanel({
  accessToken,
  shot,
  motionRoi,
  saving,
  onAttachMotionRef,
}: ShotMotionControlPanelProps) {
  const activeTake = shot.takes.find((t) => t.id === shot.adoptedTakeId) ?? shot.takes[0] ?? null
  const [selectedTakeId, setSelectedTakeId] = useState<number | null>(activeTake?.id ?? null)
  const targetTake = shot.takes.find((t) => t.id === selectedTakeId) ?? activeTake

  const [sourceType, setSourceType] = useState<'REFERENCE_VIDEO' | 'POSE_SEQUENCE' | 'WHITEBOX_3D'>('WHITEBOX_3D')
  const [motionRefUrl, setMotionRefUrl] = useState('')
  const [controlWeight, setControlWeight] = useState(0.75)
  const [cameraSource, setCameraSource] = useState<'REFERENCE_MOTION' | 'TEXT_PROMPT'>('REFERENCE_MOTION')
  const [note, setNote] = useState('')
  const [previzOpen, setPrevizOpen] = useState(false)

  useEffect(() => {
    setSelectedTakeId(activeTake?.id ?? null)
  }, [shot.id, activeTake?.id])

  useEffect(() => {
    if (!targetTake) return
    setMotionRefUrl(targetTake.motionRefUrl ?? '')
    const meta = targetTake.motionRefMeta
    if (meta) {
      if (meta.sourceType === 'REFERENCE_VIDEO' || meta.sourceType === 'POSE_SEQUENCE' || meta.sourceType === 'WHITEBOX_3D') {
        setSourceType(meta.sourceType)
      }
      setControlWeight(meta.controlWeight ?? 0.75)
      setCameraSource(meta.cameraControlSource === 'TEXT_PROMPT' ? 'TEXT_PROMPT' : 'REFERENCE_MOTION')
      setNote(meta.note ?? '')
    }
  }, [targetTake?.id, targetTake?.updatedAt])

  const pct = (v?: number | null) => (v == null ? '—' : `${Math.round(v * 100)}%`)

  return (
    <section className="space-y-3 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-1.5">
          <Activity size={14} className="text-cyan-300" />
          <h3 className="font-semibold text-zinc-100">P5 · L4/L5 复杂动作参考控制（MOTION_REF / 3D 白模预演 &amp; ROI 对比）</h3>
          <Badge variant={shot.motionDifficulty === 'L4' || shot.motionDifficulty === 'L5' ? 'warning' : 'secondary'} className="text-[10px]">
            当前镜头难度 {shot.motionDifficulty}
          </Badge>
        </div>
        <Button
          size="sm"
          variant="secondary"
          disabled={!targetTake || saving}
          onClick={() => setPrevizOpen(true)}
        >
          <Box size={12} />
          <span>打开 3D 白模走位预演器</span>
        </Button>
      </div>

      <div className="grid grid-cols-1 gap-3 lg:grid-cols-2">
        {/* 左：动作参考挂载与运镜源防冲突设置 */}
        <div className="space-y-2 rounded-lg border border-white/[0.06] bg-[#0e0e11] p-2.5">
          {targetTake ? (
            <>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="font-medium text-zinc-200">绑定目标候选视频</span>
                <select
                  value={targetTake.id}
                  onChange={(e) => setSelectedTakeId(Number(e.target.value))}
                  className="h-7 rounded border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
                >
                  {shot.takes.map((tk) => (
                    <option key={tk.id} value={tk.id}>
                      Take #{tk.takeNo} ({tk.driveMode}){tk.adopted ? ' ★采纳' : ''}
                    </option>
                  ))}
                </select>
              </div>

              <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
                <select
                  value={sourceType}
                  onChange={(e) => setSourceType(e.target.value as 'REFERENCE_VIDEO' | 'POSE_SEQUENCE' | 'WHITEBOX_3D')}
                  className="h-8 rounded border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
                >
                  <option value="WHITEBOX_3D">3D 白模姿态预演</option>
                  <option value="REFERENCE_VIDEO">实拍/动画参考视频</option>
                  <option value="POSE_SEQUENCE">骨骼/深度姿态序列</option>
                </select>
                <select
                  value={cameraSource}
                  onChange={(e) => setCameraSource(e.target.value as 'REFERENCE_MOTION' | 'TEXT_PROMPT')}
                  className="h-8 rounded border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
                  title="参考动作运镜与文字运镜指令互斥，防止双路冲突"
                >
                  <option value="REFERENCE_MOTION">运镜来源：跟随参考视频</option>
                  <option value="TEXT_PROMPT">运镜来源：文字运镜指令</option>
                </select>
                <Input
                  type="number"
                  step={0.05}
                  min={0.1}
                  max={1.0}
                  value={controlWeight}
                  onChange={(e) => setControlWeight(Number(e.target.value) || 0.75)}
                  placeholder="控制权重 0.75"
                  className="h-8 text-xs"
                />
              </div>

              <div className="flex gap-1.5">
                <Input
                  placeholder="参考动作视频/WebM 地址 (/uploads/...mp4 或 .webm)"
                  value={motionRefUrl}
                  onChange={(e) => setMotionRefUrl(e.target.value)}
                  className="h-8 flex-1 text-xs"
                />
                <Button
                  size="sm"
                  disabled={saving}
                  onClick={() => {
                    void onAttachMotionRef(
                      targetTake.id,
                      motionRefUrl.trim() || null,
                      {
                        sourceType,
                        controlWeight,
                        cameraControlSource: cameraSource,
                        startPoseImageUrl: targetTake.motionRefMeta?.startPoseImageUrl ?? null,
                        endPoseImageUrl: targetTake.motionRefMeta?.endPoseImageUrl ?? null,
                        cameraRigJson: targetTake.motionRefMeta?.cameraRigJson ?? null,
                        actorRigJson: targetTake.motionRefMeta?.actorRigJson ?? null,
                        note: note.trim() || null,
                      },
                      true,
                    )
                  }}
                >
                  <Save size={12} />
                  <span>保存并切 MOTION_REF</span>
                </Button>
              </div>

              <Input
                placeholder="动作控制备注（如：单手挥剑角度、机位跟拍节奏）"
                value={note}
                onChange={(e) => setNote(e.target.value)}
                className="h-7 text-[11px]"
              />

              {(targetTake.motionRefMeta?.startPoseImageUrl || targetTake.motionRefMeta?.endPoseImageUrl) && (
                <div className="grid grid-cols-2 gap-2 pt-1">
                  {targetTake.motionRefMeta.startPoseImageUrl && (
                    <div className="space-y-1">
                      <span className="text-[10px] text-zinc-400">3D 白模起势姿态参考</span>
                      <img
                        src={resolveMediaUrl(targetTake.motionRefMeta.startPoseImageUrl)}
                        alt="起势白模"
                        className="aspect-video w-full rounded border border-white/[0.1] object-cover"
                      />
                    </div>
                  )}
                  {targetTake.motionRefMeta.endPoseImageUrl && (
                    <div className="space-y-1">
                      <span className="text-[10px] text-zinc-400">3D 白模落势姿态参考</span>
                      <img
                        src={resolveMediaUrl(targetTake.motionRefMeta.endPoseImageUrl)}
                        alt="落势白模"
                        className="aspect-video w-full rounded border border-white/[0.1] object-cover"
                      />
                    </div>
                  )}
                </div>
              )}
            </>
          ) : (
            <div className="flex items-center gap-2 py-4 text-zinc-500">
              <Link2 size={14} />
              <span>请先在上方 Take 池生成或登记至少一个候选视频，再挂载 P5 动作参考或 3D 白模预演结果。</span>
            </div>
          )}
        </div>

        {/* 右：L4/L5 动作控制投入产出比（ROI）实时对比表 */}
        <div className="space-y-2 rounded-lg border border-white/[0.06] bg-[#0e0e11] p-2.5">
          <div className="flex items-center justify-between">
            <span className="flex items-center gap-1.5 font-medium text-zinc-200">
              <BarChart3 size={13} className="text-emerald-300" />
              <span>L4/L5 动作控制投入产出比（ROI）实测对比</span>
            </span>
            <span className="text-[10px] text-zinc-400">L4/L5 镜头数：{motionRoi?.l4L5ShotCount ?? 0}</span>
          </div>

          {motionRoi && motionRoi.rows.length > 0 ? (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-[11px]">
                <thead className="border-b border-white/[0.08] text-zinc-400">
                  <tr>
                    <th className="py-1 pr-2">模式桶</th>
                    <th className="py-1 pr-2">样本</th>
                    <th className="py-1 pr-2">采用率</th>
                    <th className="py-1 pr-2">动作完成</th>
                    <th className="py-1">每秒成本</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-white/[0.05] text-zinc-200">
                  {motionRoi.rows.map((row) => (
                    <tr key={row.modeBucket}>
                      <td className="py-1 pr-2 font-mono text-[10px]">{row.modeBucket}</td>
                      <td className="py-1 pr-2">{row.adoptedTakes}/{row.totalTakes}</td>
                      <td className="py-1 pr-2">{pct(row.adoptionRate)}</td>
                      <td className="py-1 pr-2">{pct(row.actionCompletionRate)}</td>
                      <td className="py-1">
                        {row.costPerAdoptedSecondCents == null ? '—' : `¥${(row.costPerAdoptedSecondCents / 100).toFixed(2)}/s`}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <p className="py-3 text-center text-[11px] text-zinc-500">暂无对照样本，生成并复盘 Take 后自动对比 ROI。</p>
          )}

          {motionRoi?.recommendation && (
            <p className="rounded border border-cyan-500/25 bg-cyan-500/[0.06] px-2 py-1.5 text-[11px] text-cyan-100">
              {motionRoi.recommendation}
            </p>
          )}
        </div>
      </div>

      {targetTake && (
        <WhiteboxStagePrevizModal
          open={previzOpen}
          accessToken={accessToken}
          shot={shot}
          onClose={() => setPrevizOpen(false)}
          onExportAttached={async (meta) => {
            await onAttachMotionRef(targetTake.id, motionRefUrl.trim() || null, meta, true)
          }}
        />
      )}
    </section>
  )
}
