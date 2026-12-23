import { useEffect, useState } from 'react'
import {
  AlertCircle,
  CheckCircle2,
  ChevronDown,
  Copy,
  Film,
  Image as ImageIcon,
  LoaderCircle,
  Mic,
  Plus,
  Rocket,
  Scissors,
  ShieldAlert,
  Sparkles,
  XCircle,
} from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import type {
  GenerationOptionItem,
  LipSyncStatus,
  ShotBudgetGuardResponse,
  ShotDirectingView,
  ShotDriveMode,
  ShotFrameRole,
  ShotFrameView,
  ShotMediaReviewStatus,
  ShotPromptCompileResponse,
  ShotTakeEvaluation,
} from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'

interface ShotFramesAndTakesPanelProps {
  shot: ShotDirectingView
  projectAspectRatio?: string | null
  hasPreviousShot: boolean
  compiledPrompt: ShotPromptCompileResponse | null
  budgetGuard: ShotBudgetGuardResponse | null
  imageOptions: GenerationOptionItem[]
  videoOptions: GenerationOptionItem[]
  saving: boolean
  onDispatchFrame: (payload: {
    frameRole: ShotFrameRole
    provider?: string | null
    configId?: number | null
    width?: number | null
    height?: number | null
    adoptImmediately?: boolean
  }) => Promise<void>
  onDispatchTake: (payload: {
    experimentGroup: string
    driveMode: ShotDriveMode
    configId?: number | null
    seconds: number
    resolution?: string | null
    aspectRatio?: string | null
    nativeAudio: boolean
    adoptImmediately?: boolean
    bypassBudgetGuard?: boolean
  }) => Promise<void>
  onCreateFrame: (role: ShotFrameRole, mediaUrl: string, jobId: string, adopt: boolean) => Promise<void>
  onCarryOverPreviousFrame: (allowFirstFallback: boolean) => Promise<void>
  onReviewFrame: (frameId: number, status: ShotMediaReviewStatus, note: string, clearStale: boolean, adopt: boolean) => Promise<void>
  onCreateTake: (payload: {
    experimentGroup: string
    driveMode: ShotDriveMode
    mediaUrl: string
    jobId: string
    modelName: string
    generationSeconds: number
    trimStartMs: number
    trimEndMs?: number
    adopt: boolean
    bypassBudgetGuard?: boolean
  }) => Promise<void>
  onUpdateTake: (takeId: number, payload: {
    experimentGroup?: string
    trimStartMs?: number
    trimEndMs?: number | null
    reviewStatus?: ShotMediaReviewStatus
    evaluation?: ShotTakeEvaluation
    clearStale?: boolean
    adopt?: boolean
  }) => Promise<void>
  onRunTakeLipSync: (takeId: number, lipsyncMediaUrl?: string | null, forceOverride?: boolean) => Promise<void>
}

const REVIEW_LABEL: Record<ShotMediaReviewStatus, string> = {
  PENDING: '待审核',
  APPROVED: '已通过',
  REJECTED: '已驳回',
}

const LIPSYNC_LABEL: Record<LipSyncStatus, { text: string; variant: 'secondary' | 'success' | 'warning' | 'destructive' }> = {
  NOT_REQUIRED: { text: '无需口型', variant: 'secondary' },
  SKIPPED_MASKED: { text: '蒙面自动跳过', variant: 'success' },
  SKIPPED_OFFSCREEN: { text: '画外音自动跳过', variant: 'success' },
  SKIPPED_WIDE_SHOT: { text: '远景/背影跳过', variant: 'success' },
  PENDING: { text: '待口型同步', variant: 'warning' },
  READY: { text: '口型已就绪', variant: 'success' },
  FAILED: { text: '口型失败', variant: 'destructive' },
}

const VIDEO_ASPECT_RATIOS = ['16:9', '9:16', '1:1', '4:3', '3:4', '21:9'] as const

/** 将像素尺寸格式化为带画幅标签的可读选项，便于用户在页面直观挑选。 */
function formatImageSizeLabel(size: string): string {
  const [wStr, hStr] = size.toLowerCase().split('x')
  const w = Number(wStr)
  const h = Number(hStr)
  if (!w || !h) return size
  const gcd = (a: number, b: number): number => (b === 0 ? a : gcd(b, a % b))
  const d = gcd(w, h)
  return `${w}×${h} (${w / d}:${h / d})`
}

/** 按项目画幅从所选生图模型原生尺寸中挑选最匹配的默认尺寸。 */
function pickBestImageSize(sizes: string[] | undefined, projectAspectRatio?: string | null): string {
  if (!sizes || sizes.length === 0) return ''
  let targetRatio = 16 / 9
  if (projectAspectRatio && projectAspectRatio.includes(':')) {
    const [rw, rh] = projectAspectRatio.split(':').map(Number)
    if (rw > 0 && rh > 0) targetRatio = rw / rh
  }
  let best = sizes[0]
  let bestDiff = Number.POSITIVE_INFINITY
  let bestArea = -1
  for (const token of sizes) {
    const [w, h] = token.toLowerCase().split('x').map(Number)
    if (!w || !h) continue
    const diff = Math.abs(w / h - targetRatio)
    const area = w * h
    if (diff < bestDiff - 1e-6 || (Math.abs(diff - bestDiff) <= 1e-6 && area > bestArea)) {
      bestDiff = diff
      bestArea = area
      best = token
    }
  }
  return best
}

/**
 * 分镜首尾关键帧多版本 + 候选视频 Take 池（集成一键真实异步生图/生视频派发、
 * 页面尺寸/分辨率/画幅自选、独立裁切点、熔断护栏、P4 按需口型同步门禁以及 P0 复盘评估）。
 */
export default function ShotFramesAndTakesPanel({
  shot,
  projectAspectRatio = '16:9',
  hasPreviousShot,
  compiledPrompt,
  budgetGuard,
  imageOptions,
  videoOptions,
  saving,
  onDispatchFrame,
  onDispatchTake,
  onCreateFrame,
  onCarryOverPreviousFrame,
  onReviewFrame,
  onCreateTake,
  onUpdateTake,
  onRunTakeLipSync,
}: ShotFramesAndTakesPanelProps) {
  const [dispatchFrameRole, setDispatchFrameRole] = useState<ShotFrameRole>('FIRST')
  const [selectedImageOptKey, setSelectedImageOptKey] = useState('')
  const [selectedImageSize, setSelectedImageSize] = useState('')
  const [selectedVideoConfigId, setSelectedVideoConfigId] = useState('')
  const [selectedVideoResolution, setSelectedVideoResolution] = useState('')
  const [selectedVideoAspectRatio, setSelectedVideoAspectRatio] = useState(projectAspectRatio || '16:9')
  const [dispatchSeconds, setDispatchSeconds] = useState(Math.max(4, Math.round((shot.generationDurationMs ?? 4000) / 1000)))
  const [dispatchNativeAudio, setDispatchNativeAudio] = useState(false)

  const [newFrameRole, setNewFrameRole] = useState<ShotFrameRole>('FIRST')
  const [newFrameUrl, setNewFrameUrl] = useState('')
  const [newFrameJobId, setNewFrameJobId] = useState('')
  const [bypassCircuit, setBypassCircuit] = useState(false)

  const [newTakeGroup, setNewTakeGroup] = useState('PROD')
  const [newTakeUrl, setNewTakeUrl] = useState('')
  const [newTakeJobId, setNewTakeJobId] = useState('')
  const [newTakeModel, setNewTakeModel] = useState('')
  const [newTakeSeconds, setNewTakeSeconds] = useState(4)
  const [lipSyncUrlDraft, setLipSyncUrlDraft] = useState('')

  const [selectedTakeId, setSelectedTakeId] = useState<number | null>(shot.adoptedTakeId ?? shot.takes[0]?.id ?? null)
  const selectedTake = shot.takes.find((t) => t.id === selectedTakeId) ?? shot.takes[0] ?? null

  const [trimStartMs, setTrimStartMs] = useState(0)
  const [trimEndMs, setTrimEndMs] = useState<string>('')
  const [evalGroup, setEvalGroup] = useState('')
  const [silentReadable, setSilentReadable] = useState<boolean>(true)
  const [silentSummary, setSilentSummary] = useState('')
  const [audioEvaluation, setAudioEvaluation] = useState('')
  const [actionCompleted, setActionCompleted] = useState('')
  const [actionRequired, setActionRequired] = useState('')
  const [firstFailureMs, setFirstFailureMs] = useState('')
  const [rollbackStage, setRollbackStage] = useState('')
  const [costCents, setCostCents] = useState('')
  const [evalNote, setEvalNote] = useState('')

  useEffect(() => {
    if (!selectedImageOptKey && imageOptions.length > 0) {
      const def = imageOptions.find((o) => o.defaultSelected) ?? imageOptions[0]
      setSelectedImageOptKey(`${def.provider}:${def.configId ?? ''}`)
    }
  }, [imageOptions, selectedImageOptKey])

  useEffect(() => {
    if (!selectedVideoConfigId && videoOptions.length > 0) {
      const def = videoOptions.find((o) => o.defaultSelected) ?? videoOptions[0]
      if (def.configId != null) setSelectedVideoConfigId(String(def.configId))
    }
  }, [videoOptions, selectedVideoConfigId])

  useEffect(() => {
    setDispatchSeconds(Math.max(4, Math.min(12, Math.round((shot.generationDurationMs ?? (shot.durationSeconds || 4) * 1000) / 1000))))
    setSelectedTakeId(shot.adoptedTakeId ?? shot.takes[0]?.id ?? null)
  }, [shot.id, shot.adoptedTakeId, shot.takes.length, shot.generationDurationMs, shot.durationSeconds])

  useEffect(() => {
    if (!selectedTake) return
    setTrimStartMs(selectedTake.trimStartMs ?? 0)
    setTrimEndMs(selectedTake.trimEndMs != null ? String(selectedTake.trimEndMs) : '')
    setEvalGroup(selectedTake.experimentGroup ?? '')
    setSilentReadable(selectedTake.evaluation?.silentReadable ?? true)
    setSilentSummary(selectedTake.evaluation?.silentSummary ?? '')
    setAudioEvaluation(selectedTake.evaluation?.audioEvaluation ?? '')
    setActionCompleted(selectedTake.evaluation?.actionCompletedCount != null ? String(selectedTake.evaluation.actionCompletedCount) : '')
    setActionRequired(selectedTake.evaluation?.actionRequiredCount != null ? String(selectedTake.evaluation.actionRequiredCount) : '')
    setFirstFailureMs(selectedTake.evaluation?.firstFailureMs != null ? String(selectedTake.evaluation.firstFailureMs) : '')
    setRollbackStage(selectedTake.evaluation?.rollbackStage ?? '')
    setCostCents(selectedTake.evaluation?.costCents != null ? String(selectedTake.evaluation.costCents) : '')
    setEvalNote(selectedTake.evaluation?.note ?? '')
    setLipSyncUrlDraft(selectedTake.lipsyncMediaUrl ?? '')
  }, [selectedTake?.id, selectedTake?.updatedAt])

  const firstFrames = shot.frames.filter((f) => f.frameRole === 'FIRST')
  const lastFrames = shot.frames.filter((f) => f.frameRole === 'LAST')
  const activeImageOption = imageOptions.find((o) => `${o.provider}:${o.configId ?? ''}` === selectedImageOptKey) ?? imageOptions[0] ?? null
  const activeImageSizes = activeImageOption?.sizes ?? []
  const activeVideoOption = videoOptions.find((o) => String(o.configId ?? '') === selectedVideoConfigId) ?? videoOptions[0] ?? null
  const activeVideoResolutions = activeVideoOption?.videoOutput?.resolutions ?? activeVideoOption?.resolutions ?? []

  useEffect(() => {
    if (activeImageSizes.length === 0) {
      setSelectedImageSize('')
      return
    }
    setSelectedImageSize((prev) => (prev && activeImageSizes.includes(prev) ? prev : pickBestImageSize(activeImageSizes, projectAspectRatio)))
  }, [selectedImageOptKey, activeImageSizes.join(','), projectAspectRatio])

  useEffect(() => {
    if (activeVideoResolutions.length === 0) {
      setSelectedVideoResolution('')
      return
    }
    setSelectedVideoResolution((prev) => (prev && activeVideoResolutions.includes(prev) ? prev : activeVideoResolutions[0]))
  }, [selectedVideoConfigId, activeVideoResolutions.join(',')])

  useEffect(() => {
    if (projectAspectRatio) {
      setSelectedVideoAspectRatio(projectAspectRatio)
    }
  }, [projectAspectRatio])

  useEffect(() => {
    const minSec = activeVideoOption?.videoOutput?.minSeconds ?? 4
    const maxSec = activeVideoOption?.videoOutput?.maxSeconds ?? 15
    setDispatchSeconds((prev) => Math.max(minSec, Math.min(maxSec, prev)))
  }, [activeVideoOption?.videoOutput?.minSeconds, activeVideoOption?.videoOutput?.maxSeconds])

  /** 渲染单个首帧或尾帧版本卡片，将生成状态、审核结论与依赖过期清晰分离。 */
  const renderFrameCard = (frame: ShotFrameView) => (
    <div
      key={frame.id}
      className={cn(
        'space-y-2 rounded-lg border p-2.5 text-xs',
        frame.adopted ? 'border-emerald-500/50 bg-emerald-500/[0.06]' : 'border-white/[0.08] bg-[#0d0d10]',
      )}
    >
      <div className="flex flex-wrap items-center justify-between gap-1.5">
        <div className="flex flex-wrap items-center gap-1.5">
          <Badge variant="secondary" className="font-mono text-[10px]">
            {frame.frameRole === 'FIRST' ? '首帧' : '尾帧'} v{frame.versionNo}
          </Badge>
          {frame.adopted && <Badge variant="success" className="text-[10px]">已采纳</Badge>}
          <Badge variant={frame.reviewStatus === 'APPROVED' ? 'success' : frame.reviewStatus === 'REJECTED' ? 'destructive' : 'secondary'} className="text-[10px]">
            {REVIEW_LABEL[frame.reviewStatus]}
          </Badge>
          {frame.generationStatus && (
            <Badge variant="secondary" className="text-[10px]">生成:{frame.generationStatus}</Badge>
          )}
          {frame.stale && (
            <Badge variant="warning" className="text-[10px]" title={frame.staleReason ?? '上游依赖已变更'}>
              待复核
            </Badge>
          )}
        </div>
        <div className="flex items-center gap-1">
          <Button
            variant="ghost"
            size="sm"
            disabled={saving}
            onClick={() => { void onReviewFrame(frame.id, 'APPROVED', frame.reviewNote ?? '', true, true) }}
          >
            <CheckCircle2 size={12} className="text-emerald-400" />
            <span>通过并采纳</span>
          </Button>
          <Button
            variant="ghost"
            size="sm"
            disabled={saving}
            onClick={() => { void onReviewFrame(frame.id, 'REJECTED', frame.reviewNote ?? '构图或状态不符', false, false) }}
          >
            <XCircle size={12} className="text-red-400" />
            <span>驳回</span>
          </Button>
        </div>
      </div>

      {frame.stale && frame.staleReason && (
        <p className="flex items-center gap-1 text-[11px] text-amber-300">
          <AlertCircle size={12} />
          <span>{frame.staleReason}（仍可继续查看，确认无误可点“通过并采纳”消除待复核）</span>
        </p>
      )}
      {frame.generationError && (
        <p className="text-[11px] text-red-300">作业错误：{frame.generationError}</p>
      )}

      {frame.previewUrl ? (
        <img
          src={resolveMediaUrl(frame.previewUrl)}
          alt={`${frame.frameRole} v${frame.versionNo}`}
          className="aspect-video w-full rounded-md border border-white/[0.06] object-cover"
        />
      ) : (
        <div className="flex aspect-video items-center justify-center gap-1.5 rounded-md border border-dashed border-white/[0.08] text-[11px] text-zinc-500">
          {frame.generationStatus && !['SUCCEEDED', 'FAILED', 'CANCELLED'].includes(frame.generationStatus) && (
            <LoaderCircle size={13} className="animate-spin text-sky-400" />
          )}
          <span>{frame.generationStatus ? `异步生成中 (${frame.generationProgress ?? 0}%)` : '暂无图片地址'}</span>
        </div>
      )}
    </div>
  )

  return (
    <div className="grid grid-cols-1 gap-3 lg:grid-cols-2">
      {/* 左：首帧 / 尾帧多版本审核与一键派发区 */}
      <section className="space-y-3 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <ImageIcon size={14} className="text-emerald-300" />
            <h3 className="text-xs font-semibold text-zinc-100">关键帧版本（先审首帧站位/道具，再出尾帧与视频）</h3>
          </div>
          {hasPreviousShot && (
            <Button
              variant="secondary"
              size="sm"
              disabled={saving}
              onClick={() => { void onCarryOverPreviousFrame(true) }}
              title="将上一镜已采纳尾帧（若无则回退其首帧）复刻为本镜首帧，并自动记录跨镜版本血缘"
            >
              <Copy size={12} />
              <span>复刻上一镜末帧</span>
            </Button>
          )}
        </div>

        {/* 一键真实异步生图派发栏 */}
        <div className="space-y-2 rounded-lg border border-emerald-500/25 bg-emerald-500/[0.05] p-2.5">
          <div className="flex items-center gap-1.5 text-[11px] font-medium text-emerald-200">
            <Sparkles size={12} />
            <span>一键派发真实生图作业（自动挂载角色/场景参考图与冻结依赖快照）</span>
          </div>
          <div className="grid grid-cols-2 gap-2 sm:grid-cols-[88px_1fr_148px_auto]">
            <select
              value={dispatchFrameRole}
              onChange={(e) => setDispatchFrameRole(e.target.value as ShotFrameRole)}
              className="h-8 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
            >
              <option value="FIRST">生成首帧</option>
              <option value="LAST">生成尾帧</option>
            </select>
            <select
              value={selectedImageOptKey}
              onChange={(e) => setSelectedImageOptKey(e.target.value)}
              className="h-8 min-w-0 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
            >
              {imageOptions.length === 0 ? (
                <option value="">请先在 AI 设置配置生图模型…</option>
              ) : imageOptions.map((opt) => (
                <option key={`${opt.provider}:${opt.configId ?? ''}`} value={`${opt.provider}:${opt.configId ?? ''}`}>
                  {opt.name || opt.label || opt.provider}{opt.model ? ` (${opt.model})` : ''}
                </option>
              ))}
            </select>
            <select
              value={selectedImageSize}
              onChange={(e) => setSelectedImageSize(e.target.value)}
              disabled={activeImageSizes.length === 0}
              title="选择所选生图模型原生支持的分辨率与画幅"
              className="h-8 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
            >
              {activeImageSizes.length === 0 ? (
                <option value="">自动匹配尺寸</option>
              ) : activeImageSizes.map((size) => (
                <option key={size} value={size}>{formatImageSizeLabel(size)}</option>
              ))}
            </select>
            <Button
              size="sm"
              disabled={saving || imageOptions.length === 0}
              onClick={() => {
                const [provider, cfgStr] = selectedImageOptKey.split(':')
                const [wStr, hStr] = selectedImageSize.toLowerCase().split('x')
                const width = Number(wStr) >= 512 ? Number(wStr) : null
                const height = Number(hStr) >= 512 ? Number(hStr) : null
                void onDispatchFrame({
                  frameRole: dispatchFrameRole,
                  provider: provider || null,
                  configId: cfgStr ? Number(cfgStr) : null,
                  width,
                  height,
                  adoptImmediately: false,
                })
              }}
            >
              <Rocket size={12} />
              <span>一键出帧</span>
            </Button>
          </div>
        </div>

        {/* 折叠手动登记 URL / jobId */}
        <details className="rounded-lg border border-white/[0.06] bg-[#0e0e11] p-2">
          <summary className="cursor-pointer text-[11px] text-zinc-400">手动登记外部图片 URL 或绑定已有生图 jobId</summary>
          <div className="mt-2 grid grid-cols-1 gap-2 sm:grid-cols-[84px_1fr_1fr_auto]">
            <select
              value={newFrameRole}
              onChange={(e) => setNewFrameRole(e.target.value as ShotFrameRole)}
              className="h-8 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
            >
              <option value="FIRST">首帧</option>
              <option value="LAST">尾帧</option>
            </select>
            <Input placeholder="图片 URL (/uploads/...)" value={newFrameUrl} onChange={(e) => setNewFrameUrl(e.target.value)} />
            <Input placeholder="或绑定 jobId" value={newFrameJobId} onChange={(e) => setNewFrameJobId(e.target.value)} />
            <Button
              size="sm"
              disabled={saving || (!newFrameUrl.trim() && !newFrameJobId.trim())}
              onClick={async () => {
                await onCreateFrame(newFrameRole, newFrameUrl.trim(), newFrameJobId.trim(), true)
                setNewFrameUrl('')
                setNewFrameJobId('')
              }}
            >
              <Plus size={13} />
              <span>登记</span>
            </Button>
          </div>
        </details>

        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          <div className="space-y-2">
            <div className="text-[11px] font-medium text-zinc-400">首帧版本 ({firstFrames.length})</div>
            {firstFrames.length === 0 ? (
              <p className="rounded-lg border border-dashed border-white/[0.08] p-3 text-center text-[11px] text-zinc-500">暂无首帧</p>
            ) : firstFrames.map(renderFrameCard)}
          </div>
          <div className="space-y-2">
            <div className="text-[11px] font-medium text-zinc-400">尾帧版本 ({lastFrames.length})</div>
            {lastFrames.length === 0 ? (
              <p className="rounded-lg border border-dashed border-white/[0.08] p-3 text-center text-[11px] text-zinc-500">按需生成（L3+ 推荐）</p>
            ) : lastFrames.map(renderFrameCard)}
          </div>
        </div>
      </section>

      {/* 右：候选视频 Take 池 + 一键派发视频 + 独立裁切点 + 按需口型 + P0 复盘 */}
      <section className="space-y-3 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <Film size={14} className="text-sky-300" />
            <h3 className="text-xs font-semibold text-zinc-100">候选视频 Take 池（各自保留裁切点 &amp; 熔断护栏）</h3>
          </div>
          <span className="text-[11px] text-zinc-400">
            本镜 {budgetGuard ? `${budgetGuard.currentShotTakes}/${budgetGuard.maxShotTakes}` : shot.takes.length} 次
            {budgetGuard ? ` · 场次花费 ¥${(budgetGuard.currentSceneCostCents / 100).toFixed(2)}/¥${(budgetGuard.maxSceneCostCents / 100).toFixed(2)}` : ''}
          </span>
        </div>

        {budgetGuard?.circuitTripped && (
          <div className="space-y-1.5 rounded-lg border border-red-500/40 bg-red-500/10 p-2.5 text-[11px] text-red-200">
            <div className="flex items-center justify-between gap-2">
              <span className="flex items-center gap-1.5 font-semibold">
                <ShieldAlert size={13} />
                <span>已触发重试与成本熔断保护</span>
              </span>
              <label className="inline-flex items-center gap-1 text-[10px] text-amber-200">
                <input type="checkbox" checked={bypassCircuit} onChange={(e) => setBypassCircuit(e.target.checked)} />
                <span>已修订上游，本次人工覆盖放行</span>
              </label>
            </div>
            {budgetGuard.reasons.map((r, i) => (
              <p key={i}>· {r}</p>
            ))}
          </div>
        )}

        {/* 一键派发真实视频生成作业 */}
        <div className="space-y-2 rounded-lg border border-sky-500/25 bg-sky-500/[0.05] p-2.5">
          <div className="flex flex-wrap items-center justify-between gap-1 text-[11px] text-sky-200">
            <span className="flex items-center gap-1.5 font-medium">
              <Rocket size={12} />
              <span>一键派发视频生成（{shot.driveMode}，自动带已采纳首/尾帧，严禁静默降级）</span>
            </span>
            {activeVideoOption && (
              <span className="flex flex-wrap gap-1 text-[10px] text-zinc-300">
                {activeVideoOption.videoOutput?.resolutions?.[0] && (
                  <Badge variant="secondary" className="text-[9px]">
                    {activeVideoOption.videoOutput.resolutions[0]} · {activeVideoOption.videoOutput.minSeconds}-{activeVideoOption.videoOutput.maxSeconds}s
                  </Badge>
                )}
                {(activeVideoOption.supportsLastFrame || activeVideoOption.videoOutput) && <Badge variant="secondary" className="text-[9px]">支持首尾帧</Badge>}
                {(activeVideoOption.videoOutput?.supportsAudio ?? activeVideoOption.supportsNativeAudio) && <Badge variant="secondary" className="text-[9px]">原生音频</Badge>}
                {activeVideoOption.supportsMotionControl && <Badge variant="secondary" className="text-[9px]">动作参考</Badge>}
              </span>
            )}
          </div>
          <div className="space-y-1.5">
            <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-[1.5fr_92px_84px]">
              <select
                value={selectedVideoConfigId}
                onChange={(e) => setSelectedVideoConfigId(e.target.value)}
                className="h-8 min-w-0 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
              >
                {videoOptions.length === 0 ? (
                  <option value="">请先在 AI 设置配置视频模型…</option>
                ) : videoOptions.map((opt) => (
                  <option key={String(opt.configId ?? opt.name ?? opt.label)} value={String(opt.configId ?? '')}>
                    {opt.name || opt.label || opt.provider}{opt.model ? ` (${opt.model})` : ''}
                  </option>
                ))}
              </select>
              <select
                value={selectedVideoResolution}
                onChange={(e) => setSelectedVideoResolution(e.target.value)}
                disabled={activeVideoResolutions.length === 0}
                title="选择所选视频模型支持的清晰度/分辨率"
                className="h-8 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
              >
                {activeVideoResolutions.length === 0 ? (
                  <option value="">默认清晰度</option>
                ) : activeVideoResolutions.map((res) => (
                  <option key={res} value={res}>{res}</option>
                ))}
              </select>
              <select
                value={selectedVideoAspectRatio}
                onChange={(e) => setSelectedVideoAspectRatio(e.target.value)}
                title="选择输出视频画幅比例"
                className="h-8 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
              >
                {VIDEO_ASPECT_RATIOS.map((ratio) => (
                  <option key={ratio} value={ratio}>{ratio}</option>
                ))}
              </select>
            </div>
            <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-[1fr_76px_auto_auto]">
              <Input
                placeholder="实验组 (PROD/A-E)"
                value={newTakeGroup}
                onChange={(e) => setNewTakeGroup(e.target.value)}
                className="h-8 text-xs"
              />
              <Input
                type="number"
                min={activeVideoOption?.videoOutput?.minSeconds ?? 4}
                max={activeVideoOption?.videoOutput?.maxSeconds ?? 15}
                value={dispatchSeconds}
                onChange={(e) => setDispatchSeconds(Number(e.target.value) || (activeVideoOption?.videoOutput?.minSeconds ?? 4))}
                title="视频时长（秒）"
                className="h-8 text-xs"
              />
              <label className="inline-flex items-center gap-1 px-1 text-[11px] text-zinc-300">
                <input
                  type="checkbox"
                  disabled={activeVideoOption?.videoOutput != null && !activeVideoOption.videoOutput.supportsAudio}
                  checked={activeVideoOption?.videoOutput?.supportsAudio === false ? false : dispatchNativeAudio}
                  onChange={(e) => setDispatchNativeAudio(e.target.checked)}
                />
                <span>原生音</span>
              </label>
              <Button
                size="sm"
                disabled={saving || videoOptions.length === 0 || (Boolean(budgetGuard?.circuitTripped) && !bypassCircuit)}
                onClick={async () => {
                  await onDispatchTake({
                    experimentGroup: newTakeGroup.trim() || 'PROD',
                    driveMode: shot.driveMode,
                    configId: selectedVideoConfigId ? Number(selectedVideoConfigId) : null,
                    seconds: dispatchSeconds,
                    resolution: selectedVideoResolution || null,
                    aspectRatio: selectedVideoAspectRatio || null,
                    nativeAudio: activeVideoOption?.videoOutput?.supportsAudio === false ? false : dispatchNativeAudio,
                    adoptImmediately: false,
                    bypassBudgetGuard: bypassCircuit,
                  })
                  setBypassCircuit(false)
                }}
              >
                <Rocket size={12} />
                <span>一键出片</span>
              </Button>
            </div>
          </div>
        </div>

        {/* 折叠手动登记外部视频 URL / jobId */}
        <details className="rounded-lg border border-white/[0.06] bg-[#0e0e11] p-2">
          <summary className="cursor-pointer text-[11px] text-zinc-400">手动登记外部视频 URL 或绑定已有视频 jobId</summary>
          <div className="mt-2 grid grid-cols-2 gap-1.5 sm:grid-cols-6">
            <Input placeholder="实验组 A-E" value={newTakeGroup} onChange={(e) => setNewTakeGroup(e.target.value)} />
            <Input placeholder="模型名" value={newTakeModel} onChange={(e) => setNewTakeModel(e.target.value)} />
            <Input type="number" min={1} max={30} placeholder="秒" value={newTakeSeconds} onChange={(e) => setNewTakeSeconds(Number(e.target.value) || 4)} />
            <Input placeholder="视频 URL" value={newTakeUrl} onChange={(e) => setNewTakeUrl(e.target.value)} />
            <Input placeholder="或绑定 jobId" value={newTakeJobId} onChange={(e) => setNewTakeJobId(e.target.value)} />
            <Button
              size="sm"
              disabled={saving || (!newTakeUrl.trim() && !newTakeJobId.trim()) || (Boolean(budgetGuard?.circuitTripped) && !bypassCircuit)}
              onClick={async () => {
                await onCreateTake({
                  experimentGroup: newTakeGroup.trim() || 'PROD',
                  driveMode: shot.driveMode,
                  mediaUrl: newTakeUrl.trim(),
                  jobId: newTakeJobId.trim(),
                  modelName: newTakeModel.trim(),
                  generationSeconds: newTakeSeconds,
                  trimStartMs: 0,
                  trimEndMs: shot.editDurationMs ?? newTakeSeconds * 1000,
                  adopt: shot.takes.length === 0,
                  bypassBudgetGuard: bypassCircuit,
                })
                setNewTakeUrl('')
                setNewTakeJobId('')
                setBypassCircuit(false)
              }}
            >
              <Plus size={13} />
              <span>登记</span>
            </Button>
          </div>
        </details>

        {shot.takes.length > 0 && (
          <div className="flex flex-wrap gap-1.5">
            {shot.takes.map((take) => (
              <button
                key={take.id}
                type="button"
                onClick={() => setSelectedTakeId(take.id)}
                className={cn(
                  'inline-flex cursor-pointer items-center gap-1.5 rounded-lg border px-2.5 py-1 text-xs transition-colors',
                  selectedTake?.id === take.id
                    ? 'border-sky-400/60 bg-sky-500/15 text-sky-100'
                    : 'border-white/[0.08] bg-[#0d0d10] text-zinc-300 hover:border-white/[0.2]',
                )}
              >
                <span className="font-mono">Take #{take.takeNo}</span>
                {take.experimentGroup && <Badge variant="secondary" className="text-[10px]">{take.experimentGroup}</Badge>}
                {take.adopted && <span className="text-[10px] text-emerald-400">★采纳</span>}
                {take.stale && <span className="text-[10px] text-amber-300">待复核</span>}
                {take.lipsyncStatus && take.lipsyncStatus !== 'NOT_REQUIRED' && (
                  <span className="text-[10px] text-violet-300">{LIPSYNC_LABEL[take.lipsyncStatus]?.text}</span>
                )}
              </button>
            ))}
          </div>
        )}

        {selectedTake ? (
          <div className="space-y-3 rounded-lg border border-white/[0.08] bg-[#0d0d10] p-3 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-1.5">
                <span className="font-semibold text-zinc-100">Take #{selectedTake.takeNo}</span>
                <Badge variant="secondary" className="text-[10px]">{selectedTake.driveMode}</Badge>
                <Badge variant={selectedTake.reviewStatus === 'APPROVED' ? 'success' : selectedTake.reviewStatus === 'REJECTED' ? 'destructive' : 'secondary'} className="text-[10px]">
                  {REVIEW_LABEL[selectedTake.reviewStatus]}
                </Badge>
                {selectedTake.generationStatus && (
                  <Badge variant="secondary" className="text-[10px]">生成:{selectedTake.generationStatus}</Badge>
                )}
                {selectedTake.adopted && <Badge variant="success" className="text-[10px]">当前采用</Badge>}
                {selectedTake.stale && <Badge variant="warning" className="text-[10px]">依赖已变·待复核</Badge>}
                {selectedTake.lipsyncStatus && (
                  <Badge variant={LIPSYNC_LABEL[selectedTake.lipsyncStatus]?.variant ?? 'secondary'} className="text-[10px]">
                    口型:{LIPSYNC_LABEL[selectedTake.lipsyncStatus]?.text ?? selectedTake.lipsyncStatus}
                  </Badge>
                )}
              </div>
              <div className="flex items-center gap-1.5">
                <Button
                  size="sm"
                  disabled={saving}
                  onClick={() => {
                    void onUpdateTake(selectedTake.id, {
                      experimentGroup: evalGroup.trim() || undefined,
                      trimStartMs,
                      trimEndMs: trimEndMs ? Number(trimEndMs) : null,
                      reviewStatus: 'APPROVED',
                      clearStale: true,
                      adopt: true,
                      evaluation: {
                        silentReadable,
                        silentSummary: silentSummary.trim() || null,
                        audioEvaluation: audioEvaluation.trim() || null,
                        actionCompletedCount: actionCompleted ? Number(actionCompleted) : null,
                        actionRequiredCount: actionRequired ? Number(actionRequired) : null,
                        firstFailureMs: firstFailureMs ? Number(firstFailureMs) : null,
                        rollbackStage: rollbackStage.trim() || null,
                        costCents: costCents ? Number(costCents) : null,
                        note: evalNote.trim() || null,
                      },
                    })
                  }}
                >
                  <CheckCircle2 size={12} />
                  <span>保存并采纳</span>
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={saving}
                  onClick={() => {
                    void onUpdateTake(selectedTake.id, {
                      experimentGroup: evalGroup.trim() || undefined,
                      trimStartMs,
                      trimEndMs: trimEndMs ? Number(trimEndMs) : null,
                      reviewStatus: 'REJECTED',
                      evaluation: {
                        silentReadable,
                        silentSummary: silentSummary.trim() || null,
                        audioEvaluation: audioEvaluation.trim() || null,
                        actionCompletedCount: actionCompleted ? Number(actionCompleted) : null,
                        actionRequiredCount: actionRequired ? Number(actionRequired) : null,
                        firstFailureMs: firstFailureMs ? Number(firstFailureMs) : null,
                        rollbackStage: rollbackStage.trim() || null,
                        costCents: costCents ? Number(costCents) : null,
                        note: evalNote.trim() || null,
                      },
                    })
                  }}
                >
                  <XCircle size={12} />
                  <span>记为淘汰样本</span>
                </Button>
              </div>
            </div>

            {selectedTake.previewUrl && (
              <video
                key={selectedTake.lipsyncPreviewUrl || selectedTake.previewUrl}
                src={resolveMediaUrl(selectedTake.lipsyncPreviewUrl || selectedTake.previewUrl)}
                controls
                className="aspect-video w-full rounded-md border border-white/[0.08] bg-black"
              />
            )}

            {selectedTake.stale && selectedTake.staleReason && (
              <p className="rounded border border-amber-500/30 bg-amber-500/10 px-2.5 py-1.5 text-[11px] text-amber-200">
                ⚠ {selectedTake.staleReason}（已采用视频仍可正常播放，复核后可决定保留或重抽）
              </p>
            )}

            {/* P4 按需口型同步快捷条 */}
            <div className="flex flex-wrap items-center gap-2 rounded-md border border-violet-500/25 bg-violet-500/[0.05] p-2">
              <Mic size={13} className="shrink-0 text-violet-300" />
              <Input
                placeholder="可选：绑定外部口型同步成片 URL（留空则自动执行蒙面/画外音/远景门禁检查）"
                value={lipSyncUrlDraft}
                onChange={(e) => setLipSyncUrlDraft(e.target.value)}
                className="h-7 min-w-[200px] flex-1 text-[11px]"
              />
              <Button
                variant="secondary"
                size="sm"
                disabled={saving}
                onClick={() => { void onRunTakeLipSync(selectedTake.id, lipSyncUrlDraft.trim() || null, false) }}
              >
                <span>按需口型门禁 / 绑定</span>
              </Button>
            </div>

            {/* 独立裁切点配置 */}
            <div className="grid grid-cols-3 gap-2 rounded-md border border-white/[0.06] bg-[#141417] p-2">
              <label className="space-y-1">
                <span className="flex items-center gap-1 text-[11px] text-zinc-400">
                  <Scissors size={11} /> 剪辑入点 (ms)
                </span>
                <Input type="number" min={0} step={100} value={trimStartMs} onChange={(e) => setTrimStartMs(Number(e.target.value) || 0)} />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-zinc-400">剪辑出点 (ms)</span>
                <Input type="number" min={100} step={100} placeholder="默认片尾" value={trimEndMs} onChange={(e) => setTrimEndMs(e.target.value)} />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-zinc-400">P0 对照组</span>
                <Input placeholder="A/B/C/D/E" value={evalGroup} onChange={(e) => setEvalGroup(e.target.value)} />
              </label>
            </div>

            {/* P0 复盘评价记录 */}
            <div className="space-y-2 rounded-md border border-white/[0.06] bg-[#141417] p-2.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="text-[11px] font-medium text-zinc-300">P0 叙事与动作复盘记录</span>
                <label className="inline-flex items-center gap-1.5 text-[11px] text-zinc-200">
                  <input type="checkbox" checked={silentReadable} onChange={(e) => setSilentReadable(e.target.checked)} />
                  <span>静音观看可读懂冲突与回应</span>
                </label>
              </div>
              <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                <Input placeholder="静音复述：观众看出了什么" value={silentSummary} onChange={(e) => setSilentSummary(e.target.value)} />
                <Input placeholder="带声评价：台词落点与表演自然度" value={audioEvaluation} onChange={(e) => setAudioEvaluation(e.target.value)} />
              </div>
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-5">
                <Input type="number" min={0} placeholder="完成动作数" value={actionCompleted} onChange={(e) => setActionCompleted(e.target.value)} />
                <Input type="number" min={0} placeholder="必需动作数" value={actionRequired} onChange={(e) => setActionRequired(e.target.value)} />
                <Input type="number" min={0} placeholder="首个缺陷(ms)" value={firstFailureMs} onChange={(e) => setFirstFailureMs(e.target.value)} />
                <Input placeholder="回退阶段" value={rollbackStage} onChange={(e) => setRollbackStage(e.target.value)} />
                <Input type="number" min={0} placeholder="费用(分)" value={costCents} onChange={(e) => setCostCents(e.target.value)} />
              </div>
              <Textarea rows={2} placeholder="复盘结论 / 下一轮唯一变更变量" value={evalNote} onChange={(e) => setEvalNote(e.target.value)} />
            </div>

            {/* 高级诊断抽屉：页面草稿 vs 实际提交正文 + 脱敏快照 */}
            <details className="rounded-md border border-white/[0.08] bg-[#09090b] p-2">
              <summary className="flex cursor-pointer list-none items-center justify-between text-[11px] font-medium text-zinc-400">
                <span>高级诊断：页面草稿 vs 最终提交请求 &amp; 不可变快照</span>
                <ChevronDown size={13} />
              </summary>
              <div className="mt-2 space-y-2 text-[11px] text-zinc-300">
                <div>
                  <div className="text-zinc-500">页面原始动作稿：</div>
                  <pre className="whitespace-pre-wrap rounded bg-black/40 p-2 font-mono text-[11px]">
                    {selectedTake.promptDraft || compiledPrompt?.compiledDraft || '（未记录）'}
                  </pre>
                </div>
                <div>
                  <div className="text-zinc-500">实际编译提交正文：</div>
                  <pre className="whitespace-pre-wrap rounded bg-black/40 p-2 font-mono text-[11px]">
                    {selectedTake.submittedPrompt || compiledPrompt?.finalProviderPrompt || '（未记录）'}
                  </pre>
                </div>
                {selectedTake.inputSnapshotJson && (
                  <div>
                    <div className="text-zinc-500">不可变输入快照 JSON：</div>
                    <pre className="max-h-40 overflow-auto whitespace-pre-wrap rounded bg-black/40 p-2 font-mono text-[10px]">
                      {selectedTake.inputSnapshotJson}
                    </pre>
                  </div>
                )}
              </div>
            </details>
          </div>
        ) : (
          <p className="rounded-lg border border-dashed border-white/[0.08] p-4 text-center text-xs text-zinc-500">
            尚无候选视频。审过首帧后点击上方“一键出片”即可直接提交异步视频生成任务。
          </p>
        )}
      </section>
    </div>
  )
}
