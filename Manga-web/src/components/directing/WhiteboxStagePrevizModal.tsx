import { useCallback, useEffect, useRef, useState } from 'react'
import { Box, Camera, Download, Pause, Play, Sparkles, Upload, Video } from 'lucide-react'
import { uploadProjectImage } from '@/api/projectApi'
import { toast } from '@/stores/toastStore'
import type { MotionRefMeta, ShotDirectingView } from '@/types/storyboardScene'
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'

interface ActorKeyframe {
  x: number
  y: number
  z: number
  facingDeg: number
  swordLiftDeg: number
}

interface WhiteboxActor {
  id: string
  name: string
  color: string
  hasSword: boolean
  masked: boolean
  start: ActorKeyframe
  end: ActorKeyframe
}

interface CameraRig {
  yawDeg: number
  pitchDeg: number
  distance: number
  fov: number
}

interface WhiteboxStagePrevizModalProps {
  open: boolean
  accessToken: string
  shot: ShotDirectingView
  onClose: () => void
  onExportAttached: (meta: MotionRefMeta) => Promise<void>
}

const DEFAULT_CAMERA: CameraRig = {
  yawDeg: -28,
  pitchDeg: 14,
  distance: 11.5,
  fov: 540,
}

const PRESET_CONFRONTATION: WhiteboxActor[] = [
  {
    id: 'hero',
    name: '主角（持剑）',
    color: '#38bdf8',
    hasSword: true,
    masked: false,
    start: { x: -2.6, y: 1.6, z: 0.4, facingDeg: 18, swordLiftDeg: -20 },
    end: { x: -2.2, y: 1.8, z: 0.2, facingDeg: 8, swordLiftDeg: 52 },
  },
  {
    id: 'rival',
    name: '蒙面女修',
    color: '#c084fc',
    hasSword: false,
    masked: true,
    start: { x: 2.8, y: 1.9, z: -0.6, facingDeg: 188, swordLiftDeg: 0 },
    end: { x: 2.3, y: 1.9, z: -0.3, facingDeg: 182, swordLiftDeg: 25 },
  },
]

const PRESET_CLASH: WhiteboxActor[] = [
  {
    id: 'hero',
    name: '主角（前冲挥剑）',
    color: '#38bdf8',
    hasSword: true,
    masked: false,
    start: { x: -3.2, y: 0.8, z: 0.6, facingDeg: 10, swordLiftDeg: 75 },
    end: { x: -0.5, y: 1.2, z: 0.0, facingDeg: 5, swordLiftDeg: -35 },
  },
  {
    id: 'rival',
    name: '对手（后撤格挡）',
    color: '#f472b6',
    hasSword: true,
    masked: true,
    start: { x: 2.0, y: 1.0, z: -0.2, facingDeg: 180, swordLiftDeg: 10 },
    end: { x: 3.1, y: 1.4, z: -0.8, facingDeg: 175, swordLiftDeg: 65 },
  },
]

function lerp(a: number, b: number, t: number): number {
  return a + (b - a) * t
}

function projectPoint(
  wx: number,
  wy: number,
  wz: number,
  cam: CameraRig,
  width: number,
  height: number,
): { x: number; y: number; depth: number } | null {
  const yaw = (cam.yawDeg * Math.PI) / 180
  const pitch = (cam.pitchDeg * Math.PI) / 180
  // 旋转世界坐标到相机坐标系
  const cosY = Math.cos(yaw)
  const sinY = Math.sin(yaw)
  const rx = wx * cosY - wz * sinY
  const rz1 = wx * sinY + wz * cosY

  const cosP = Math.cos(pitch)
  const sinP = Math.sin(pitch)
  const ry = (wy - 1.2) * cosP - rz1 * sinP
  const rz = (wy - 1.2) * sinP + rz1 * cosP + cam.distance

  if (rz <= 0.6) return null
  const scale = cam.fov / rz
  return {
    x: width / 2 + rx * scale,
    y: height / 2 - ry * scale,
    depth: rz,
  }
}

/**
 * 在 HTML5 Canvas 上实时渲染轻量 3D 白模舞台（透视网格、空中高度标尺、双关节人偶、武器与朝向指示）。
 */
function renderWhiteboxFrame(
  ctx: CanvasRenderingContext2D,
  width: number,
  height: number,
  actors: WhiteboxActor[],
  cam: CameraRig,
  t: number,
  shotLabel: string,
) {
  // 背景渐变（暗室摄影棚 + 远景地平线）
  const bg = ctx.createLinearGradient(0, 0, 0, height)
  bg.addColorStop(0, '#090b12')
  bg.addColorStop(0.55, '#121826')
  bg.addColorStop(1, '#0b0d12')
  ctx.fillStyle = bg
  ctx.fillRect(0, 0, width, height)

  const drawLine3D = (
    p1: [number, number, number],
    p2: [number, number, number],
    color: string,
    lineWidth = 1.5,
  ) => {
    const a = projectPoint(p1[0], p1[1], p1[2], cam, width, height)
    const b = projectPoint(p2[0], p2[1], p2[2], cam, width, height)
    if (!a || !b) return
    ctx.strokeStyle = color
    ctx.lineWidth = lineWidth
    ctx.beginPath()
    ctx.moveTo(a.x, a.y)
    ctx.lineTo(b.x, b.y)
    ctx.stroke()
  }

  // 1. 3D 地面空间透视网格
  for (let i = -6; i <= 6; i++) {
    const major = i === 0
    drawLine3D([i, 0, -6], [i, 0, 6], major ? 'rgba(56,189,248,0.35)' : 'rgba(148,163,184,0.14)', major ? 1.5 : 1)
    drawLine3D([-6, 0, i], [6, 0, i], major ? 'rgba(244,114,182,0.3)' : 'rgba(148,163,184,0.14)', major ? 1.5 : 1)
  }

  // 2. 绘制 180° 对峙轴线
  if (actors.length >= 2) {
    const a0 = actors[0]
    const a1 = actors[1]
    const p0: [number, number, number] = [lerp(a0.start.x, a0.end.x, t), lerp(a0.start.y, a0.end.y, t), lerp(a0.start.z, a0.end.z, t)]
    const p1: [number, number, number] = [lerp(a1.start.x, a1.end.x, t), lerp(a1.start.y, a1.end.y, t), lerp(a1.start.z, a1.end.z, t)]
    ctx.setLineDash([6, 4])
    drawLine3D(p0, p1, 'rgba(250,204,21,0.45)', 1.2)
    ctx.setLineDash([])
  }

  // 3. 逐个绘制白模关节人偶（含高度投影、身体躯干、头部、遮面标记、手臂与剑）
  for (const actor of actors) {
    const x = lerp(actor.start.x, actor.end.x, t)
    const y = lerp(actor.start.y, actor.end.y, t)
    const z = lerp(actor.start.z, actor.end.z, t)
    const facingRad = (lerp(actor.start.facingDeg, actor.end.facingDeg, t) * Math.PI) / 180
    const swordRad = (lerp(actor.start.swordLiftDeg, actor.end.swordLiftDeg, t) * Math.PI) / 180

    const fx = Math.cos(facingRad)
    const fz = Math.sin(facingRad)
    const rx = -fz // 角色右手侧向量
    const rz = fx

    // 地面高度投影阴影线（直观展现御剑/腾空高度落差）
    drawLine3D([x, 0, z], [x, y, z], 'rgba(255,255,255,0.22)', 1)
    const shadow = projectPoint(x, 0, z, cam, width, height)
    if (shadow) {
      ctx.fillStyle = 'rgba(0,0,0,0.45)'
      ctx.beginPath()
      ctx.ellipse(shadow.x, shadow.y, 18, 7, 0, 0, Math.PI * 2)
      ctx.fill()
    }

    const hip: [number, number, number] = [x, y + 0.95, z]
    const chest: [number, number, number] = [x, y + 1.48, z]
    const head: [number, number, number] = [x, y + 1.78, z]
    const leftFoot: [number, number, number] = [x - rx * 0.22, y, z - rz * 0.22]
    const rightFoot: [number, number, number] = [x + rx * 0.22, y, z + rz * 0.22]
    const leftShoulder: [number, number, number] = [x - rx * 0.3, y + 1.44, z - rz * 0.3]
    const rightShoulder: [number, number, number] = [x + rx * 0.3, y + 1.44, z + rz * 0.3]
    const leftHand: [number, number, number] = [x - rx * 0.42 + fx * 0.2, y + 1.05, z - rz * 0.42 + fz * 0.2]

    // 右手（持剑/手势动作受 swordLiftDeg 驱动）
    const handForward = Math.cos(swordRad) * 0.55
    const handUp = Math.sin(swordRad) * 0.55
    const rightHand: [number, number, number] = [
      rightShoulder[0] + fx * handForward + rx * 0.15,
      rightShoulder[1] + handUp - 0.12,
      rightShoulder[2] + fz * handForward + rz * 0.15,
    ]

    // 骨骼连线
    drawLine3D(hip, leftFoot, actor.color, 3)
    drawLine3D(hip, rightFoot, actor.color, 3)
    drawLine3D(hip, chest, actor.color, 4.5)
    drawLine3D(leftShoulder, rightShoulder, actor.color, 3.5)
    drawLine3D(leftShoulder, leftHand, actor.color, 2.5)
    drawLine3D(rightShoulder, rightHand, actor.color, 2.8)

    // 朝向箭头
    drawLine3D(
      [x, y + 1.5, z],
      [x + fx * 0.75, y + 1.5, z + fz * 0.75],
      '#fde047',
      2,
    )

    // 剑/武器道具
    if (actor.hasSword) {
      const tip: [number, number, number] = [
        rightHand[0] + fx * Math.cos(swordRad) * 1.35,
        rightHand[1] + Math.sin(swordRad) * 1.35 + 0.15,
        rightHand[2] + fz * Math.cos(swordRad) * 1.35,
      ]
      drawLine3D(rightHand, tip, '#f8fafc', 3.5)
      drawLine3D(rightHand, tip, '#38bdf8', 1.4)
    }

    // 头部球体 + 蒙面标识 + 名称标签
    const head2d = projectPoint(head[0], head[1], head[2], cam, width, height)
    if (head2d) {
      const r = Math.max(8, 120 / head2d.depth)
      ctx.fillStyle = actor.color
      ctx.beginPath()
      ctx.arc(head2d.x, head2d.y, r, 0, Math.PI * 2)
      ctx.fill()
      if (actor.masked) {
        ctx.fillStyle = '#09090b'
        ctx.fillRect(head2d.x - r * 0.85, head2d.y, r * 1.7, r * 0.7)
      }
      ctx.font = '600 11px ui-sans-serif, system-ui, sans-serif'
      ctx.fillStyle = '#f4f4f5'
      ctx.textAlign = 'center'
      ctx.fillText(
        `${actor.name}${actor.masked ? ' [蒙面]' : ''} (H:${y.toFixed(1)}m)`,
        head2d.x,
        head2d.y - r - 6,
      )
    }
  }

  // 4. 摄影机与帧时间水印（便于视觉模型和导演核对构图）
  ctx.fillStyle = 'rgba(0,0,0,0.55)'
  ctx.fillRect(10, 10, 320, 40)
  ctx.fillStyle = '#e4e4e7'
  ctx.textAlign = 'left'
  ctx.font = '600 11px ui-monospace, SFMono-Regular, monospace'
  ctx.fillText(`WHITEBOX 3D · ${shotLabel} · t=${Math.round(t * 100)}%`, 18, 26)
  ctx.fillStyle = '#94a3b8'
  ctx.font = '10px ui-monospace, SFMono-Regular, monospace'
  ctx.fillText(`CAM yaw=${cam.yawDeg}° pitch=${cam.pitchDeg}° dist=${cam.distance.toFixed(1)}m`, 18, 42)
}

/**
 * P5 零依赖轻量浏览器 3D 白模走位与运镜预演弹窗：
 * 用于 L4/L5 复杂对峙与打斗镜头的空间站位校验、起势/落势姿态参考图导出及 WebM 运动参考视频录制。
 */
export default function WhiteboxStagePrevizModal({
  open,
  accessToken,
  shot,
  onClose,
  onExportAttached,
}: WhiteboxStagePrevizModalProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null)
  const [actors, setActors] = useState<WhiteboxActor[]>(() => structuredClone(PRESET_CONFRONTATION))
  const [camera, setCamera] = useState<CameraRig>(DEFAULT_CAMERA)
  const [t, setT] = useState(0)
  const [playing, setPlaying] = useState(false)
  const [editingPhase, setEditingPhase] = useState<'start' | 'end'>('start')
  const [selectedActorId, setSelectedActorId] = useState('hero')
  const [controlWeight, setControlWeight] = useState(0.75)
  const [exporting, setExporting] = useState(false)
  const [recording, setRecording] = useState(false)

  // 从当前镜头角色自动初始化演员名称
  useEffect(() => {
    if (!open) return
    const charStates = shot.continuityState?.characterStates ?? []
    if (charStates.length >= 2) {
      setActors((prev) => prev.map((a, idx) => ({
        ...a,
        name: charStates[idx]?.assetName || a.name,
        hasSword: Boolean(charStates[idx]?.propName || a.hasSword),
        masked: Boolean(
          (charStates[idx]?.assetName || '').includes('蒙面')
          || (charStates[idx]?.expression || '').includes('面纱'),
        ),
      })))
    }
  }, [open, shot.id, shot.continuityState])

  const drawNow = useCallback((progress: number) => {
    const canvas = canvasRef.current
    if (!canvas) return
    const ctx = canvas.getContext('2d')
    if (!ctx) return
    renderWhiteboxFrame(ctx, canvas.width, canvas.height, actors, camera, progress, `${shot.shotNumber} ${shot.title}`)
  }, [actors, camera, shot.shotNumber, shot.title])

  useEffect(() => {
    if (!open) return
    drawNow(t)
  }, [open, t, drawNow])

  useEffect(() => {
    if (!playing || !open) return
    let rafId = 0
    let lastTs = performance.now()
    const step = (now: number) => {
      const dt = (now - lastTs) / 1000
      lastTs = now
      setT((prev) => {
        const next = prev + dt * 0.35
        return next >= 1 ? 0 : next
      })
      rafId = requestAnimationFrame(step)
    }
    rafId = requestAnimationFrame(step)
    return () => cancelAnimationFrame(rafId)
  }, [playing, open])

  const selectedActor = actors.find((a) => a.id === selectedActorId) ?? actors[0]
  const activeKf = editingPhase === 'start' ? selectedActor.start : selectedActor.end

  const updateActorKf = (field: keyof ActorKeyframe, value: number) => {
    setActors((prev) => prev.map((a) => {
      if (a.id !== selectedActor.id) return a
      return {
        ...a,
        [editingPhase]: { ...a[editingPhase], [field]: value },
      }
    }))
    setT(editingPhase === 'start' ? 0 : 1)
  }

  const canvasToBlob = (canvas: HTMLCanvasElement): Promise<Blob> =>
    new Promise((resolve, reject) => {
      canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('画布导出 PNG 失败'))), 'image/png')
    })

  /** 导出起势(t=0)与落势(t=1)白模参考图上传至平台，并作为 WHITEBOX_3D 元数据挂载到当前候选视频。 */
  const handleExportPoseAndAttach = async () => {
    const canvas = canvasRef.current
    if (!canvas) return
    setExporting(true)
    setPlaying(false)
    try {
      drawNow(0)
      const startBlob = await canvasToBlob(canvas)
      drawNow(1)
      const endBlob = await canvasToBlob(canvas)
      drawNow(t)

      const [startUploaded, endUploaded] = await Promise.all([
        uploadProjectImage(accessToken, new File([startBlob], `whitebox-start-${shot.id}.png`, { type: 'image/png' }), 'whitebox') as Promise<{ url?: string }>,
        uploadProjectImage(accessToken, new File([endBlob], `whitebox-end-${shot.id}.png`, { type: 'image/png' }), 'whitebox') as Promise<{ url?: string }>,
      ])

      const meta: MotionRefMeta = {
        sourceType: 'WHITEBOX_3D',
        controlWeight,
        cameraControlSource: 'REFERENCE_MOTION',
        startPoseImageUrl: startUploaded?.url ?? null,
        endPoseImageUrl: endUploaded?.url ?? null,
        cameraRigJson: JSON.stringify(camera),
        actorRigJson: JSON.stringify(actors),
        note: `浏览器 3D 白模预演导出（起势+落势姿态参考图，相机 yaw=${camera.yawDeg}° pitch=${camera.pitchDeg}°）`,
      }
      await onExportAttached(meta)
      toast.success('已导出 3D 白模起势/落势参考图并挂载到当前 Take')
      onClose()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : String(err), '导出 3D 白模失败')
    } finally {
      setExporting(false)
    }
  }

  /** 录制 3 秒真实 WebM 3D 白模动作参考视频供直接下载或作为外部 MOTION_REF 视频使用。 */
  const handleRecordWebm = async () => {
    const canvas = canvasRef.current
    if (!canvas || typeof MediaRecorder === 'undefined') {
      toast.error('当前浏览器不支持 Canvas MediaRecorder 录制')
      return
    }
    setRecording(true)
    setPlaying(false)
    try {
      const stream = canvas.captureStream(24)
      const recorder = new MediaRecorder(stream, { mimeType: 'video/webm' })
      const chunks: BlobPart[] = []
      recorder.ondataavailable = (ev) => { if (ev.data.size > 0) chunks.push(ev.data) }
      const stopped = new Promise<Blob>((resolve) => {
        recorder.onstop = () => resolve(new Blob(chunks, { type: 'video/webm' }))
      })
      recorder.start()
      const totalFrames = 72
      for (let i = 0; i <= totalFrames; i++) {
        drawNow(i / totalFrames)
        await new Promise((r) => setTimeout(r, 40))
      }
      recorder.stop()
      const blob = await stopped
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `whitebox-motion-${shot.shotNumber}.webm`
      a.click()
      URL.revokeObjectURL(url)
      toast.success('已导出 3 秒 WebM 3D 白模动作参考视频')
    } catch (err) {
      toast.error(err instanceof Error ? err.message : String(err), '录制 WebM 失败')
    } finally {
      setRecording(false)
      drawNow(t)
    }
  }

  return (
    <Dialog open={open} onOpenChange={(next) => { if (!next) onClose() }}>
      <DialogContent className="max-w-[960px] space-y-3 bg-[#111114] text-xs text-zinc-100">
        <DialogHeader>
          <DialogTitle className="flex items-center gap-2 text-sm">
            <Box size={15} className="text-sky-400" />
            <span>P5 轻量 3D 白模走位与运镜预演器 · {shot.shotNumber} {shot.title}</span>
          </DialogTitle>
        </DialogHeader>

        <div className="grid grid-cols-1 gap-3 lg:grid-cols-[1.35fr_1fr]">
          {/* 左：实时 3D 透视画布与播放条 */}
          <div className="space-y-2">
            <canvas
              ref={canvasRef}
              width={640}
              height={360}
              className="aspect-video w-full rounded-lg border border-white/[0.12] bg-black"
            />
            <div className="flex flex-wrap items-center gap-2 rounded-lg border border-white/[0.08] bg-[#0b0b0e] p-2">
              <Button variant="secondary" size="sm" onClick={() => setPlaying((p) => !p)}>
                {playing ? <Pause size={12} /> : <Play size={12} />}
                <span>{playing ? '暂停' : '预演动画'}</span>
              </Button>
              <input
                type="range"
                min={0}
                max={100}
                value={Math.round(t * 100)}
                onChange={(e) => { setPlaying(false); setT(Number(e.target.value) / 100) }}
                className="flex-1"
              />
              <span className="w-12 text-right font-mono text-[11px] text-zinc-300">{Math.round(t * 100)}%</span>
            </div>

            <div className="flex flex-wrap gap-1.5">
              <Button variant="ghost" size="sm" onClick={() => { setActors(structuredClone(PRESET_CONFRONTATION)); setCamera(DEFAULT_CAMERA); setT(0) }}>
                <Sparkles size={11} />
                <span>预设：云海高空对峙</span>
              </Button>
              <Button variant="ghost" size="sm" onClick={() => { setActors(structuredClone(PRESET_CLASH)); setCamera({ yawDeg: -16, pitchDeg: 10, distance: 10, fov: 540 }); setT(0) }}>
                <Sparkles size={11} />
                <span>预设：近身挥剑交锋</span>
              </Button>
            </div>
          </div>

          {/* 右：角色起止姿态参数 + 虚拟摄影机参数 */}
          <div className="space-y-2.5 rounded-lg border border-white/[0.08] bg-[#0d0d11] p-3">
            <div className="flex items-center justify-between gap-2">
              <span className="font-semibold text-zinc-200">角色起止站位关键帧</span>
              <div className="flex gap-1">
                <Button variant={editingPhase === 'start' ? 'default' : 'secondary'} size="sm" onClick={() => { setEditingPhase('start'); setT(0) }}>
                  起势 (t=0)
                </Button>
                <Button variant={editingPhase === 'end' ? 'default' : 'secondary'} size="sm" onClick={() => { setEditingPhase('end'); setT(1) }}>
                  落势 (t=1)
                </Button>
              </div>
            </div>

            <div className="flex gap-1.5">
              {actors.map((a) => (
                <button
                  key={a.id}
                  type="button"
                  onClick={() => setSelectedActorId(a.id)}
                  className={`flex-1 cursor-pointer rounded border px-2 py-1 text-[11px] ${
                    selectedActor.id === a.id ? 'border-sky-400 bg-sky-500/20 text-white' : 'border-white/[0.08] text-zinc-400'
                  }`}
                >
                  {a.name}
                </button>
              ))}
            </div>

            <div className="space-y-1.5">
              <label className="flex items-center justify-between gap-2 text-[11px]">
                <span className="w-20 text-zinc-400">左右 X ({activeKf.x.toFixed(1)}m)</span>
                <input type="range" min={-5} max={5} step={0.2} value={activeKf.x} onChange={(e) => updateActorKf('x', Number(e.target.value))} className="flex-1" />
              </label>
              <label className="flex items-center justify-between gap-2 text-[11px]">
                <span className="w-20 text-zinc-400">高度 Y ({activeKf.y.toFixed(1)}m)</span>
                <input type="range" min={0} max={4} step={0.2} value={activeKf.y} onChange={(e) => updateActorKf('y', Number(e.target.value))} className="flex-1" />
              </label>
              <label className="flex items-center justify-between gap-2 text-[11px]">
                <span className="w-20 text-zinc-400">纵深 Z ({activeKf.z.toFixed(1)}m)</span>
                <input type="range" min={-4} max={4} step={0.2} value={activeKf.z} onChange={(e) => updateActorKf('z', Number(e.target.value))} className="flex-1" />
              </label>
              <label className="flex items-center justify-between gap-2 text-[11px]">
                <span className="w-20 text-zinc-400">朝向 ({Math.round(activeKf.facingDeg)}°)</span>
                <input type="range" min={0} max={360} step={5} value={activeKf.facingDeg} onChange={(e) => updateActorKf('facingDeg', Number(e.target.value))} className="flex-1" />
              </label>
              <label className="flex items-center justify-between gap-2 text-[11px]">
                <span className="w-20 text-zinc-400">抬手/剑 ({Math.round(activeKf.swordLiftDeg)}°)</span>
                <input type="range" min={-60} max={90} step={5} value={activeKf.swordLiftDeg} onChange={(e) => updateActorKf('swordLiftDeg', Number(e.target.value))} className="flex-1" />
              </label>
            </div>

            <div className="space-y-1.5 border-t border-white/[0.08] pt-2">
              <div className="flex items-center gap-1.5 font-semibold text-zinc-200">
                <Camera size={12} className="text-amber-300" />
                <span>虚拟摄像机机位（单通道运镜锁定）</span>
              </div>
              <label className="flex items-center justify-between gap-2 text-[11px]">
                <span className="w-20 text-zinc-400">水平角 ({camera.yawDeg}°)</span>
                <input type="range" min={-180} max={180} step={4} value={camera.yawDeg} onChange={(e) => setCamera((c) => ({ ...c, yawDeg: Number(e.target.value) }))} className="flex-1" />
              </label>
              <label className="flex items-center justify-between gap-2 text-[11px]">
                <span className="w-20 text-zinc-400">俯仰角 ({camera.pitchDeg}°)</span>
                <input type="range" min={-35} max={55} step={3} value={camera.pitchDeg} onChange={(e) => setCamera((c) => ({ ...c, pitchDeg: Number(e.target.value) }))} className="flex-1" />
              </label>
              <label className="flex items-center justify-between gap-2 text-[11px]">
                <span className="w-20 text-zinc-400">机位距 ({camera.distance.toFixed(1)}m)</span>
                <input type="range" min={5} max={20} step={0.5} value={camera.distance} onChange={(e) => setCamera((c) => ({ ...c, distance: Number(e.target.value) }))} className="flex-1" />
              </label>
              <label className="flex items-center justify-between gap-2 text-[11px]">
                <span className="w-20 text-zinc-400">控制权重</span>
                <Input type="number" step={0.05} min={0.1} max={1.0} value={controlWeight} onChange={(e) => setControlWeight(Number(e.target.value) || 0.75)} className="h-7 w-24 text-xs" />
              </label>
            </div>
          </div>
        </div>

        <DialogFooter className="flex flex-wrap items-center justify-between gap-2 border-t border-white/[0.08] pt-2">
          <Button variant="secondary" size="sm" disabled={recording || exporting} onClick={() => { void handleRecordWebm() }}>
            <Video size={12} />
            <Download size={12} />
            <span>{recording ? '录制 3s WebM 中…' : '导出 WebM 动作参考视频'}</span>
          </Button>
          <div className="flex gap-2">
            <Button variant="ghost" size="sm" onClick={onClose}>取消</Button>
            <Button size="sm" disabled={exporting || recording} onClick={() => { void handleExportPoseAndAttach() }}>
              <Upload size={12} />
              <span>{exporting ? '上传姿态图中…' : '导出起止姿态图并挂载到 Take'}</span>
            </Button>
          </div>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
