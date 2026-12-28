import { useEffect, useState } from 'react'
import { Check, ChevronDown, CircleAlert, LoaderCircle } from 'lucide-react'
import type { ChapterAssetAttempt } from '@/api/projectAssetApi'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import type { ChapterProduction, ScreenplayStage } from '@/api/screenplayApi'
import { cn } from '@/lib/utils'
import { screenplayStatus, stageDuration, stageLabels } from './screenplayState'

export function Stage({ title, stage }: { title: string; stage: ScreenplayStage }) {
  const running = stage.status === 'RUNNING'
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    if (!running) return
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [running])
  const duration = stageDuration(stage, now)
  return (
    <div className="min-w-0 space-y-1">
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
        <span className="font-medium text-zinc-200">{title}</span>
        <span className={cn('flex items-center gap-1 text-[11px] text-zinc-400',
          running && 'text-amber-200', stage.status === 'COMPLETED' && 'text-emerald-300',
          stage.status === 'FAILED' && 'text-red-300')}>
          {running && <LoaderCircle size={12} className="animate-spin" />}
          {stage.status === 'COMPLETED' && <Check size={12} />}
          {stage.status === 'BLOCKED' && title === '剧本编剧' ? '等待解析' : stageLabels[stage.status]}
        </span>
      </div>
      {(stage.model || duration) && (
        <div className="flex items-center gap-2 text-[11px] text-zinc-400">
          {stage.model && <span className="truncate" title={stage.model}>{stage.model}</span>}
          {duration && <span className="shrink-0 tabular-nums">{running ? '已等待' : '耗时'} {duration}</span>}
        </div>
      )}
    </div>
  )
}

export default function ScreenplayProgress({ state, attempt }: {
  state: ChapterProduction
  attempt?: ChapterAssetAttempt | null
}) {
  const work = attempt?.progress?.storyVersion === state.version ? attempt.progress : null
  const active = !!attempt && !CREATIVE_TERMINAL_STATUSES.has(attempt.status)
  const failed = attempt?.status === 'FAILED'
  const assetStatus: ScreenplayStage['status'] = active ? 'RUNNING' : failed ? 'FAILED' : 'SKIPPED'
  const showAssets = !!work && (!!work.startedAt || active || failed)
  const status = screenplayStatus(state)
  const done = status === 'COMPLETED'
  const warning = state.analysis.error || state.writing.error
    || (status === 'STALE' && (state.mode === 'ORIGINAL' ? '原文或上文已变更，项目概述待更新。' : '原文或上文已变更，请更新剧本或按原文制作。'))
    || (status === 'BLOCKED' && '请先处理前面章节的未完成任务。')
  return (
    <section aria-label="剧本制作进度" className="min-w-0 text-xs">
      <details key={status + (showAssets && (active || failed) ? 'assets' : '')} open={!done || (showAssets && (active || failed))} className="group rounded-xl border border-white/[0.07] bg-white/[0.02] px-3 py-2.5">
        <summary className={cn('flex cursor-pointer list-none items-center gap-2 text-zinc-300 [&::-webkit-details-marker]:hidden',
          !state.ready && 'hidden')}>
          <Check size={14} className="text-emerald-300" />
          {state.mode === 'ORIGINAL' ? '按原文制作' : state.edited ? '使用手动编辑稿' : '使用优化剧本'}
          {state.editionNumber > 0 && state.mode === 'OPTIMIZED' && (
            <span className="text-[11px] tabular-nums text-zinc-500">v{state.editionNumber}</span>
          )}
          <span className="ml-auto text-[11px] text-zinc-400">制作进度</span>
          <ChevronDown size={13} className="text-zinc-400 group-open:rotate-180" />
        </summary>
        <div className={cn('grid gap-3 sm:grid-cols-2', state.ready && 'mt-2.5 border-t border-white/[0.06] pt-2.5')}>
          <Stage title="项目解析" stage={state.analysis} />
          <Stage title="剧本编剧" stage={state.writing} />
          {showAssets && (
            <>
              <Stage title={work.identifiedAt ? '资产识别 · ' + work.assetCount + ' 项' : '资产识别'}
                stage={{
                  status: work.identifiedAt ? 'COMPLETED' : work.startedAt || failed ? assetStatus : 'PENDING',
                  model: work.recognitionModel ?? null, error: null,
                  startedAt: work.startedAt ?? null, finishedAt: work.identifiedAt ?? null,
                }} />
              <div className="min-w-0 space-y-1">
                <Stage title={work.designTotal ? '视觉设定 · ' + work.designDone + '/' + work.designTotal : '视觉设定'}
                  stage={{
                    status: work.finishedAt ? work.designTotal ? 'COMPLETED' : 'SKIPPED' :
                      work.identifiedAt ? assetStatus : active ? 'PENDING' : 'SKIPPED',
                    model: work.designModel ?? null, error: null,
                    startedAt: work.designStartedAt ?? null, finishedAt: work.finishedAt ?? null,
                  }} />
                {work.targetLabel && <p className="truncate text-[11px] text-zinc-400" title={work.targetLabel}>{work.targetLabel}</p>}
              </div>
            </>
          )}
        </div>
        {warning && (
          <p role="alert" className="mt-2 flex items-start gap-1.5 break-all leading-relaxed text-amber-200/90">
            <CircleAlert size={13} className="mt-0.5 shrink-0" /> {warning}
          </p>
        )}
      </details>
    </section>
  )
}
