import { useEffect, useState } from 'react'
import {
  Activity,
  AlertOctagon,
  Bot,
  Camera,
  CheckCircle2,
  ClipboardCheck,
  Plus,
  ShieldAlert,
  Trash2,
} from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import type {
  FrameSamplingPlanResponse,
  QcDimension,
  QcEventCheckItem,
  QcIssueItem,
  QcReviewView,
  QcRollbackStage,
  QcTargetType,
  QcVerdict,
  SampledFramePoint,
  ShotDirectingView,
  VlmCalibrationReportResponse,
} from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Badge } from '@/components/ui/badge'

const DIMENSION_META: Record<QcDimension, { label: string; defaultStage: QcRollbackStage }> = {
  NARRATIVE_INTENT: { label: '叙事意图', defaultStage: 'S1_SCENE_DIRECTING' },
  KEYFRAME_COMPOSITION: { label: '首帧与构图', defaultStage: 'S3_KEYFRAME' },
  MOTION_PROCESS: { label: '动作过程', defaultStage: 'S4_ACTION_OR_MODEL' },
  IDENTITY_CONTINUITY: { label: '身份与连续性', defaultStage: 'S3_KEYFRAME' },
  AUDIO_VISUAL: { label: '声画关系', defaultStage: 'S2_SHOT_SPEC' },
}

const STAGE_LABEL: Record<QcRollbackStage, string> = {
  S0_ASSET: 'S0 资产与造型变体',
  S1_SCENE_DIRECTING: 'S1 场次导演卡与轴线',
  S2_SHOT_SPEC: 'S2 单镜规格与说话标注',
  S3_KEYFRAME: 'S3 关键帧重绘与参考图',
  S4_ACTION_OR_MODEL: 'S4 动作稿/驱动升档/切模型',
  S5_AUDIO_TIMING: 'S5 独立音轨与剪辑点',
}

interface ShotQcReviewPanelProps {
  shot: ShotDirectingView
  reviews: QcReviewView[]
  calibration: VlmCalibrationReportResponse | null
  saving: boolean
  onFetchSamplingPlan: (takeId?: number | null) => Promise<FrameSamplingPlanResponse | null>
  onSubmitHumanReview: (payload: {
    targetType: QcTargetType
    targetId: number
    verdict: QcVerdict
    firstFailureMs?: number | null
    recommendedRollbackStage?: QcRollbackStage | null
    eventChecks: QcEventCheckItem[]
    issues: QcIssueItem[]
    sampledFrames: SampledFramePoint[]
    summary?: string | null
  }) => Promise<void>
  onRunVlmReview: (payload: {
    targetType: QcTargetType
    targetId: number
    sampledFrames: SampledFramePoint[]
  }) => Promise<void>
}

/**
 * 利用浏览器端隐藏 video + canvas 在触发区间精确时间戳截取真实缩略图（无需服务端 ffmpeg 即可即刻预览并发送 VLM）。
 */
async function captureBrowserVideoFrames(
  videoUrl: string,
  plan: FrameSamplingPlanResponse,
): Promise<SampledFramePoint[]> {
  return new Promise((resolve) => {
    const video = document.createElement('video')
    video.crossOrigin = 'anonymous'
    video.muted = true
    video.playsInline = true
    video.preload = 'auto'
    video.src = videoUrl

    const cleanup = () => {
      video.pause()
      video.removeAttribute('src')
      video.load()
    }

    const fallback = () => {
      cleanup()
      resolve(plan.frames)
    }

    const timer = window.setTimeout(fallback, 12000)

    video.onerror = () => {
      window.clearTimeout(timer)
      fallback()
    }

    video.onloadeddata = async () => {
      try {
        const canvas = document.createElement('canvas')
        const width = Math.min(480, video.videoWidth || 480)
        const height = Math.max(180, Math.round(width * ((video.videoHeight || 270) / (video.videoWidth || 480))))
        canvas.width = width
        canvas.height = height
        const ctx = canvas.getContext('2d')
        const captured: SampledFramePoint[] = []

        for (const pt of plan.frames) {
          const targetSec = Math.min(
            Math.max(0, pt.timestampMs / 1000),
            Math.max(0, (video.duration || plan.durationMs / 1000) - 0.05),
          )
          await new Promise<void>((seekDone) => {
            const onSeeked = () => {
              video.removeEventListener('seeked', onSeeked)
              seekDone()
            }
            video.addEventListener('seeked', onSeeked)
            video.currentTime = targetSec
          })
          let dataUrl: string | null = null
          if (ctx) {
            ctx.drawImage(video, 0, 0, width, height)
            try {
              dataUrl = canvas.toDataURL('image/jpeg', 0.72)
            } catch {
              dataUrl = null
            }
          }
          captured.push({ ...pt, imageUrl: dataUrl })
        }
        window.clearTimeout(timer)
        cleanup()
        resolve(captured)
      } catch {
        window.clearTimeout(timer)
        fallback()
      }
    }
  })
}

/**
 * P3 事件驱动质量控制与 VLM 辅助校准面板：
 * 1) 稀疏全片 + 触发区间加密抽帧预览（点击任意帧直接回填首个缺陷时间点）；
 * 2) 结构化人工质量门禁单（强制一票否决 hardGate + 自动推导回退阶段 S0–S5）；
 * 3) 多模态 VLM 辅助初筛（低置信度自动转人工复核）；
 * 4) VLM vs 人工盲审混淆矩阵、误判率/漏判率与自动预警准入看板。
 */
export default function ShotQcReviewPanel({
  shot,
  reviews,
  calibration,
  saving,
  onFetchSamplingPlan,
  onSubmitHumanReview,
  onRunVlmReview,
}: ShotQcReviewPanelProps) {
  const defaultTargetType: QcTargetType = shot.takes.length > 0 ? 'TAKE' : 'FRAME'
  const [targetType, setTargetType] = useState<QcTargetType>(defaultTargetType)
  const [targetId, setTargetId] = useState<number | null>(
    defaultTargetType === 'TAKE'
      ? (shot.adoptedTakeId ?? shot.takes[0]?.id ?? null)
      : (shot.adoptedFirstFrameId ?? shot.frames[0]?.id ?? null),
  )

  const [sampling, setSampling] = useState(false)
  const [sampledFrames, setSampledFrames] = useState<SampledFramePoint[]>([])
  const [verdict, setVerdict] = useState<QcVerdict>('PASS')
  const [firstFailureMs, setFirstFailureMs] = useState<string>('')
  const [rollbackStage, setRollbackStage] = useState<QcRollbackStage | ''>('')
  const [summary, setSummary] = useState('')
  const [eventChecks, setEventChecks] = useState<QcEventCheckItem[]>([])
  const [issues, setIssues] = useState<QcIssueItem[]>([])
  const [showCalibration, setShowCalibration] = useState(true)

  useEffect(() => {
    const nextType: QcTargetType = shot.takes.length > 0 ? 'TAKE' : 'FRAME'
    setTargetType(nextType)
    setTargetId(
      nextType === 'TAKE'
        ? (shot.adoptedTakeId ?? shot.takes[0]?.id ?? null)
        : (shot.adoptedFirstFrameId ?? shot.frames[0]?.id ?? null),
    )
    setSampledFrames([])
    setEventChecks(
      (shot.continuityState?.requiredEvents ?? []).map((ev) => ({
        event: ev.event,
        windowStartMs: ev.startMs ?? 0,
        windowEndMs: ev.endMs ?? null,
        hardGate: Boolean(ev.hardGate),
        passed: true,
        observedAtMs: ev.startMs ?? null,
        evidence: '',
      })),
    )
    setIssues([])
    setFirstFailureMs('')
    setRollbackStage('')
    setSummary('')
  }, [shot.id, shot.takes.length, shot.frames.length])

  const selectedTake = targetType === 'TAKE' ? shot.takes.find((t) => t.id === targetId) ?? null : null
  const hardGateFailed = eventChecks.some((c) => Boolean(c.hardGate) && c.passed === false)

  /** 拉取触发区间加密采样计划并实时截取真实帧缩略图。 */
  const handleExtractFrames = async () => {
    setSampling(true)
    try {
      const plan = await onFetchSamplingPlan(selectedTake?.id ?? null)
      if (!plan) return
      if (selectedTake?.previewUrl) {
        const frames = await captureBrowserVideoFrames(resolveMediaUrl(selectedTake.previewUrl), plan)
        setSampledFrames(frames)
      } else {
        setSampledFrames(plan.frames)
      }
    } finally {
      setSampling(false)
    }
  }

  /** 新增一条结构化缺陷，自动带出默认回退阶段。 */
  const addIssue = () => {
    setIssues((prev) => [
      ...prev,
      {
        dimension: 'MOTION_PROCESS',
        timestampMs: firstFailureMs ? Number(firstFailureMs) : null,
        severity: 'ERROR',
        evidence: '',
        impact: '',
        recommendedRollbackStage: DIMENSION_META.MOTION_PROCESS.defaultStage,
      },
    ])
  }

  const formatPct = (val?: number | null) => (val == null ? '—' : `${Math.round(val * 100)}%`)

  return (
    <section className="space-y-3 rounded-xl border border-white/[0.08] bg-[#141417] p-3.5 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          <ClipboardCheck size={14} className="text-emerald-300" />
          <h3 className="font-semibold text-zinc-100">P3 质量门禁、触发区间加密抽帧 &amp; VLM 辅助校准</h3>
          {hardGateFailed && (
            <Badge variant="destructive" className="text-[10px]">一票否决硬门禁已触发</Badge>
          )}
        </div>
        <div className="flex flex-wrap items-center gap-1.5">
          <select
            value={targetType}
            onChange={(e) => {
              const next = e.target.value as QcTargetType
              setTargetType(next)
              setTargetId(
                next === 'TAKE'
                  ? (shot.adoptedTakeId ?? shot.takes[0]?.id ?? null)
                  : (shot.adoptedFirstFrameId ?? shot.frames[0]?.id ?? null),
              )
            }}
            className="h-8 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
          >
            <option value="TAKE">候选视频 Take</option>
            <option value="FRAME">关键帧 Frame</option>
          </select>
          <select
            value={targetId ?? ''}
            onChange={(e) => setTargetId(e.target.value ? Number(e.target.value) : null)}
            className="h-8 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
          >
            <option value="">选择审片目标</option>
            {targetType === 'TAKE'
              ? shot.takes.map((t) => (
                <option key={t.id} value={t.id}>
                  Take #{t.takeNo}{t.experimentGroup ? ` (${t.experimentGroup})` : ''}{t.adopted ? ' ★采纳' : ''}
                </option>
              ))
              : shot.frames.map((f) => (
                <option key={f.id} value={f.id}>
                  {f.frameRole === 'FIRST' ? '首帧' : '尾帧'} v{f.versionNo}{f.adopted ? ' ★采纳' : ''}
                </option>
              ))}
          </select>
          <Button
            variant="secondary"
            size="sm"
            disabled={sampling || !targetId}
            onClick={() => { void handleExtractFrames() }}
          >
            <Camera size={12} />
            <span>{sampling ? '抽帧中...' : '触发区间加密抽帧'}</span>
          </Button>
          <Button
            variant="secondary"
            size="sm"
            disabled={saving || !targetId}
            onClick={() => {
              if (!targetId) return
              void onRunVlmReview({ targetType, targetId, sampledFrames })
            }}
          >
            <Bot size={12} />
            <span>VLM 辅助初筛</span>
          </Button>
          <Button variant="ghost" size="sm" onClick={() => setShowCalibration((v) => !v)}>
            <Activity size={12} />
            <span>{showCalibration ? '隐藏校准' : 'VLM 校准矩阵'}</span>
          </Button>
        </div>
      </div>

      {/* 稀疏 + 触发区间加密抽帧缩略图网格 */}
      {sampledFrames.length > 0 && (
        <div className="space-y-1.5 rounded-lg border border-white/[0.06] bg-[#0d0d10] p-2.5">
          <div className="flex items-center justify-between text-[11px] text-zinc-400">
            <span>加密采样帧（共 {sampledFrames.length} 帧；点击任一帧自动回填“首个缺陷时间点”）</span>
            <span>SPARSE 全片基线 · TRIGGER 触发点 · HARD_GATE 一票否决区间</span>
          </div>
          <div className="grid grid-cols-3 gap-1.5 sm:grid-cols-6">
            {sampledFrames.map((pt, idx) => (
              <button
                key={`${pt.timestampMs}-${idx}`}
                type="button"
                onClick={() => setFirstFailureMs(String(pt.timestampMs))}
                className="cursor-pointer space-y-1 rounded border border-white/[0.08] bg-[#141417] p-1 text-left hover:border-amber-400/60"
              >
                {pt.imageUrl ? (
                  <img src={pt.imageUrl} alt={`t=${pt.timestampMs}ms`} className="aspect-video w-full rounded object-cover" />
                ) : (
                  <div className="flex aspect-video items-center justify-center rounded bg-black/50 font-mono text-[10px] text-zinc-500">
                    {(pt.timestampMs / 1000).toFixed(2)}s
                  </div>
                )}
                <div className="flex items-center justify-between gap-1 text-[10px]">
                  <span className="font-mono text-zinc-200">{pt.timestampMs}ms</span>
                  <span className={pt.hardGate ? 'text-red-300' : pt.reason === 'TRIGGER' ? 'text-amber-300' : 'text-zinc-400'}>
                    {pt.reason}
                  </span>
                </div>
                {pt.relatedEvent && <div className="truncate text-[9px] text-zinc-400">{pt.relatedEvent}</div>}
              </button>
            ))}
          </div>
        </div>
      )}

      {/* 结构化人工审核单 + 历史记录（双列） */}
      <div className="grid grid-cols-1 gap-3 lg:grid-cols-2">
        <div className="space-y-2.5 rounded-lg border border-white/[0.08] bg-[#0d0d10] p-3">
          <div className="flex items-center justify-between">
            <span className="font-medium text-zinc-200">人工质量门禁单（盲审真值基准）</span>
            <Button
              size="sm"
              disabled={saving || !targetId}
              onClick={() => {
                if (!targetId) return
                void onSubmitHumanReview({
                  targetType,
                  targetId,
                  verdict: hardGateFailed ? 'REJECT' : verdict,
                  firstFailureMs: firstFailureMs ? Number(firstFailureMs) : null,
                  recommendedRollbackStage: rollbackStage || null,
                  eventChecks,
                  issues,
                  sampledFrames: sampledFrames.map((f) => ({ ...f, imageUrl: null })),
                  summary: summary.trim() || null,
                })
              }}
            >
              <CheckCircle2 size={12} />
              <span>提交人工门禁</span>
            </Button>
          </div>

          {/* 逐条 requiredEvents 验收清单 */}
          {eventChecks.length > 0 && (
            <div className="space-y-1.5">
              <div className="text-[11px] text-zinc-400">关键事件逐条验收（任意一票否决失败即自动驳回）：</div>
              {eventChecks.map((check, idx) => (
                <div key={idx} className="space-y-1 rounded border border-white/[0.06] bg-[#141417] p-2">
                  <div className="flex flex-wrap items-center justify-between gap-1.5">
                    <span className="text-zinc-100">
                      {check.hardGate && <Badge variant="destructive" className="mr-1.5 text-[9px]">硬门禁</Badge>}
                      {check.event}
                      <span className="ml-1 font-mono text-[10px] text-zinc-500">
                        [{check.windowStartMs ?? 0}–{check.windowEndMs ?? '?'}ms]
                      </span>
                    </span>
                    <div className="flex items-center gap-1.5">
                      <label className="inline-flex items-center gap-1 text-[11px] text-emerald-300">
                        <input
                          type="radio"
                          name={`ev-${idx}`}
                          checked={check.passed === true}
                          onChange={() => setEventChecks((p) => p.map((x, i) => (i === idx ? { ...x, passed: true } : x)))}
                        />
                        <span>达成</span>
                      </label>
                      <label className="inline-flex items-center gap-1 text-[11px] text-red-300">
                        <input
                          type="radio"
                          name={`ev-${idx}`}
                          checked={check.passed === false}
                          onChange={() => setEventChecks((p) => p.map((x, i) => (i === idx ? { ...x, passed: false } : x)))}
                        />
                        <span>未达成</span>
                      </label>
                    </div>
                  </div>
                  <Input
                    placeholder="观察证据（例：1400ms 才抬手且右手穿模）"
                    value={check.evidence ?? ''}
                    onChange={(e) => setEventChecks((p) => p.map((x, i) => (i === idx ? { ...x, evidence: e.target.value } : x)))}
                  />
                </div>
              ))}
            </div>
          )}

          {/* 缺陷归因清单 */}
          <div className="space-y-1.5">
            <div className="flex items-center justify-between">
              <span className="text-[11px] text-zinc-400">结构化缺陷归因（决定回退阶段与同类缺陷熔断）</span>
              <Button variant="ghost" size="sm" onClick={addIssue}>
                <Plus size={12} />
                <span>记一条缺陷</span>
              </Button>
            </div>
            {issues.map((issue, idx) => (
              <div key={idx} className="grid grid-cols-2 gap-1.5 rounded border border-white/[0.06] bg-[#141417] p-2 sm:grid-cols-4">
                <select
                  value={issue.dimension}
                  onChange={(e) => {
                    const dim = e.target.value as QcDimension
                    setIssues((p) => p.map((x, i) => (i === idx
                      ? { ...x, dimension: dim, recommendedRollbackStage: DIMENSION_META[dim].defaultStage } : x)))
                  }}
                  className="h-8 rounded border border-white/[0.1] bg-[#09090b] px-1.5 text-[11px] text-zinc-100"
                >
                  {(Object.keys(DIMENSION_META) as QcDimension[]).map((k) => (
                    <option key={k} value={k}>{DIMENSION_META[k].label}</option>
                  ))}
                </select>
                <Input
                  type="number"
                  min={0}
                  placeholder="时间点(ms)"
                  value={issue.timestampMs ?? ''}
                  onChange={(e) => setIssues((p) => p.map((x, i) => (i === idx
                    ? { ...x, timestampMs: e.target.value ? Number(e.target.value) : null } : x)))}
                />
                <select
                  value={issue.recommendedRollbackStage ?? DIMENSION_META[issue.dimension].defaultStage}
                  onChange={(e) => setIssues((p) => p.map((x, i) => (i === idx
                    ? { ...x, recommendedRollbackStage: e.target.value as QcRollbackStage } : x)))}
                  className="h-8 rounded border border-white/[0.1] bg-[#09090b] px-1.5 text-[11px] text-zinc-100"
                >
                  {(Object.keys(STAGE_LABEL) as QcRollbackStage[]).map((stage) => (
                    <option key={stage} value={stage}>{STAGE_LABEL[stage]}</option>
                  ))}
                </select>
                <div className="flex gap-1">
                  <Input
                    placeholder="证据简述"
                    value={issue.evidence ?? ''}
                    onChange={(e) => setIssues((p) => p.map((x, i) => (i === idx ? { ...x, evidence: e.target.value } : x)))}
                  />
                  <Button variant="ghost" size="icon" onClick={() => setIssues((p) => p.filter((_, i) => i !== idx))}>
                    <Trash2 size={12} />
                  </Button>
                </div>
              </div>
            ))}
          </div>

          <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
            <select
              value={hardGateFailed ? 'REJECT' : verdict}
              disabled={hardGateFailed}
              onChange={(e) => setVerdict(e.target.value as QcVerdict)}
              className="h-9 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
            >
              <option value="PASS">结论：验收通过 (PASS)</option>
              <option value="REJECT">结论：驳回返工 (REJECT)</option>
              <option value="NEEDS_HUMAN_REVIEW">结论：存疑待二审</option>
            </select>
            <Input
              type="number"
              min={0}
              placeholder="首个缺陷时间(ms)"
              value={firstFailureMs}
              onChange={(e) => setFirstFailureMs(e.target.value)}
            />
            <select
              value={rollbackStage}
              onChange={(e) => setRollbackStage((e.target.value || '') as QcRollbackStage | '')}
              className="h-9 rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
            >
              <option value="">自动推导回退阶段</option>
              {(Object.keys(STAGE_LABEL) as QcRollbackStage[]).map((stage) => (
                <option key={stage} value={stage}>{STAGE_LABEL[stage]}</option>
              ))}
            </select>
          </div>
          <Textarea
            rows={2}
            placeholder="审片结论 / 静音复述与下一轮唯一修改项"
            value={summary}
            onChange={(e) => setSummary(e.target.value)}
          />
        </div>

        {/* 右侧：本镜审核记录轨迹（人工 + VLM 并排对照） */}
        <div className="space-y-2 rounded-lg border border-white/[0.08] bg-[#0d0d10] p-3">
          <div className="flex items-center justify-between">
            <span className="font-medium text-zinc-200">审片留痕与失败归因历史 ({reviews.length})</span>
            <span className="text-[10px] text-zinc-500">任一淘汰样本均保留明确时间点与阶段归因</span>
          </div>
          {reviews.length === 0 ? (
            <p className="py-6 text-center text-[11px] text-zinc-500">暂无审核记录，请先提交人工质量门禁或触发 VLM 初筛。</p>
          ) : (
            <div className="max-h-72 space-y-1.5 overflow-y-auto pr-1">
              {reviews.map((r) => (
                <div key={r.id} className="space-y-1 rounded border border-white/[0.07] bg-[#141417] p-2 text-[11px]">
                  <div className="flex flex-wrap items-center justify-between gap-1">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <Badge variant="secondary" className="text-[10px]">
                        {r.reviewerType === 'VLM' ? `VLM · ${r.vlmModelName || '多模态'}` : '人工门禁'}
                      </Badge>
                      <Badge
                        variant={r.verdict === 'PASS' ? 'success' : r.verdict === 'REJECT' ? 'destructive' : 'warning'}
                        className="text-[10px]"
                      >
                        {r.verdict === 'PASS' ? '通过' : r.verdict === 'REJECT' ? '驳回' : '转人工复核'}
                      </Badge>
                      {r.hardGateFailed && <Badge variant="destructive" className="text-[10px]">一票否决</Badge>}
                      {r.confidence != null && (
                        <span className="font-mono text-[10px] text-zinc-400">置信度 {Math.round(r.confidence * 100)}%</span>
                      )}
                    </div>
                    <span className="font-mono text-[10px] text-zinc-500">
                      {r.targetType} #{r.targetId}
                      {r.firstFailureMs != null ? ` @ ${r.firstFailureMs}ms` : ''}
                    </span>
                  </div>
                  {r.recommendedRollbackStage && (
                    <div className="flex items-center gap-1 text-amber-300">
                      <AlertOctagon size={11} />
                      <span>建议回退：{STAGE_LABEL[r.recommendedRollbackStage]}</span>
                    </div>
                  )}
                  {r.summary && <p className="text-zinc-300">{r.summary}</p>}
                  {r.issues.length > 0 && (
                    <div className="space-y-0.5 text-[10px] text-zinc-400">
                      {r.issues.map((iss, i) => (
                        <div key={i}>
                          · [{DIMENSION_META[iss.dimension]?.label ?? iss.dimension}]
                          {iss.timestampMs != null ? ` (${iss.timestampMs}ms)` : ''} {iss.evidence}
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>
      </div>

      {/* VLM 混淆矩阵与自动预警准入校准看板 */}
      {showCalibration && calibration && (
        <div className="space-y-2 rounded-lg border border-white/[0.08] bg-[#0d0d10] p-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-1.5">
              <ShieldAlert size={13} className="text-sky-300" />
              <span className="font-medium text-zinc-100">VLM 辅助质检校准看板（对照人工盲审真值）</span>
            </div>
            <div className="flex flex-wrap items-center gap-2 text-[11px] text-zinc-300">
              <span>人工 {calibration.totalHumanReviews} / VLM {calibration.totalVlmReviews} / 配对 {calibration.pairedSamples}</span>
              <span>准确率 <strong>{formatPct(calibration.overallAccuracy)}</strong></span>
              <span>误判率(FPR) <strong>{formatPct(calibration.overallFalsePositiveRate)}</strong></span>
              <span>漏判率(FNR) <strong>{formatPct(calibration.overallFalseNegativeRate)}</strong></span>
              <span>转人工 {calibration.humanEscalatedCount}</span>
            </div>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-[11px]">
              <thead className="border-b border-white/[0.08] text-zinc-400">
                <tr>
                  <th className="py-1 pr-2">检查维度</th>
                  <th className="py-1 pr-2">配对 (TP/TN/FP/FN)</th>
                  <th className="py-1 pr-2">准确率</th>
                  <th className="py-1 pr-2">误判率</th>
                  <th className="py-1 pr-2">漏判率</th>
                  <th className="py-1 pr-2">自动预警资格</th>
                  <th className="py-1">准入说明</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-white/[0.05] text-zinc-200">
                {calibration.dimensions.map((d) => (
                  <tr key={d.dimension}>
                    <td className="py-1.5 pr-2 font-medium">{d.label}</td>
                    <td className="py-1.5 pr-2 font-mono text-[10px]">
                      {d.pairedSamples} ({d.truePositive}/{d.trueNegative}/{d.falsePositive}/{d.falseNegative})
                    </td>
                    <td className="py-1.5 pr-2">{formatPct(d.accuracy)}</td>
                    <td className="py-1.5 pr-2">{formatPct(d.falsePositiveRate)}</td>
                    <td className="py-1.5 pr-2">{formatPct(d.falseNegativeRate)}</td>
                    <td className="py-1.5 pr-2">
                      <Badge variant={d.autoWarnEligible ? 'success' : 'secondary'} className="text-[10px]">
                        {d.autoWarnEligible ? '已达标·自动预警' : '未达标·人工把关'}
                      </Badge>
                    </td>
                    <td className="py-1.5 text-zinc-400">{d.gateReason}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </section>
  )
}
