import { useCallback, useEffect, useMemo, useRef, useState, type ChangeEvent } from 'react'
import { useTranslation } from 'react-i18next'
import {
  AlertTriangle,
  ArrowRight,
  BookOpen,
  Bot,
  Box,
  CheckCircle2,
  ChevronRight,
  Clapperboard,
  Clock3,
  Compass,
  Expand,
  FileText,
  ImageOff,
  LoaderCircle,
  Monitor,
  Mountain,
  Palette,
  Pencil,
  Plus,
  RefreshCw,
  Shield,
  Sparkles,
  Star,
  UsersRound,
} from 'lucide-react'
import { getProjectOverview } from '@/api/projectApi'
import { getWorldVisualBible } from '@/api/worldVisualBibleApi'
import { PROJECT_ASPECT_RATIOS, PROJECT_VISIBILITY_SCOPE } from '@/constants/project'
import type {
  ProjectAssetKind,
  ProjectChapterProgress,
  ProjectOverviewAssetItem,
  ProjectOverviewSnapshot,
} from '@/types/project'
import { countFilledWorldBibleSections, type WorldVisualBibleResponse } from '@/types/worldVisualBible'
import MediaImage from './MediaImage'
import ImageLightboxDialog from './ImageLightboxDialog'
import ProjectSettingsDialog from './ProjectSettingsDialog'
import ProjectStoryOverview from './ProjectStoryOverview'
import WorldVisualBibleDrawer from './WorldVisualBibleDrawer'
import StyleBoardDrawer from './StyleBoardDrawer'
import { CREATIVE_PROJECT_CHANGED, notifyCreativeProjectChanged } from './creativeProjectEvents'
import { creativeTaskName, openCreativeTask, RUN_STATUS_LABEL } from './creativeTaskEvents'
import {
  assetCategoryQueryValue,
  assetKindLabel,
  buildAssetProfileFields,
  formatWordCount,
  resolveNextBestAction,
  type OverviewActionId,
} from './projectOverviewHelpers'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { queryClient, queryKeys } from '@/lib/queryClient'
import { cn } from '@/lib/utils'

const OVERVIEW_POLL_MS = 4000
const ASSET_TABS: Array<{ value: 'ALL' | ProjectAssetKind; label: string }> = [
  { value: 'ALL', label: '全部' },
  { value: 'CHARACTER', label: '角色' },
  { value: 'SCENE', label: '场景' },
  { value: 'PROP', label: '道具' },
]

interface ProjectOverviewProps {
  accessToken: string
  projectId: number | string
  busy?: boolean
  onNavigateStage?: (stage: string, search?: string) => void | Promise<boolean> | boolean
  onNavigateChapter?: (chapterId: number, search?: string) => void | Promise<boolean> | boolean
  onImportScript?: (event: ChangeEvent<HTMLInputElement>) => void | Promise<unknown>
  onOpenNewChapter?: () => void
  onProjectUpdated?: () => void | Promise<unknown>
}

export default function ProjectOverview({
  accessToken,
  projectId,
  busy = false,
  onNavigateStage,
  onNavigateChapter,
  onImportScript,
  onOpenNewChapter,
  onProjectUpdated,
}: ProjectOverviewProps) {
  const { t, i18n } = useTranslation()
  const locale = i18n.language
  const initialCachedOverview = queryClient.getQueryData<ProjectOverviewSnapshot>(queryKeys.projects.overview(projectId)) ?? null
  const [overview, setOverview] = useState<ProjectOverviewSnapshot | null>(() => initialCachedOverview)
  const [loading, setLoading] = useState(() => !initialCachedOverview)
  const [error, setError] = useState('')
  const [coverOpen, setCoverOpen] = useState(false)
  const [descExpanded, setDescExpanded] = useState(false)
  const [assetFilter, setAssetFilter] = useState<'ALL' | ProjectAssetKind>('ALL')
  const [settingsOpen, setSettingsOpen] = useState(false)
  const [worldBible, setWorldBible] = useState<WorldVisualBibleResponse | null>(null)
  const [worldBibleOpen, setWorldBibleOpen] = useState(false)
  const [styleOpen, setStyleOpen] = useState(false)
  const [selectedAsset, setSelectedAsset] = useState<ProjectOverviewAssetItem | null>(null)
  const importInputRef = useRef<HTMLInputElement>(null)
  const assetSectionRef = useRef<HTMLElement>(null)
  const requestScope = useRef(0)
  const hasLoadedRef = useRef(Boolean(initialCachedOverview))

  const loadOverview = useCallback(async (silent = false, force = true) => {
    const version = ++requestScope.current
    if (!silent && !hasLoadedRef.current) setLoading(true)
    try {
      const [data, bibleData] = await Promise.all([
        queryClient.fetchQuery({
          queryKey: queryKeys.projects.overview(projectId),
          queryFn: () => getProjectOverview(accessToken, projectId),
          ...(force ? { staleTime: 0 } : {}),
        }),
        getWorldVisualBible(accessToken, projectId).catch(() => null),
      ])
      if (version === requestScope.current) {
        hasLoadedRef.current = true
        setOverview(data)
        if (bibleData) setWorldBible(bibleData)
        setError('')
      }
    } catch (failure) {
      if (version === requestScope.current) {
        setError(failure instanceof Error ? failure.message : String(failure))
      }
    } finally {
      if (version === requestScope.current) setLoading(false)
    }
  }, [accessToken, projectId])

  useEffect(() => {
    const cached = queryClient.getQueryData<ProjectOverviewSnapshot>(queryKeys.projects.overview(projectId)) ?? null
    hasLoadedRef.current = Boolean(cached)
    setOverview(cached)
    setLoading(!cached)
    setError('')
    setAssetFilter('ALL')
    setCoverOpen(false)
    setDescExpanded(false)
    void loadOverview(Boolean(cached), false)
    return () => { requestScope.current += 1 }
  }, [projectId, loadOverview])

  useEffect(() => {
    const refresh = (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (String(detail?.projectId) === String(projectId)) {
        void loadOverview(true)
      }
    }
    window.addEventListener(CREATIVE_PROJECT_CHANGED, refresh)
    return () => window.removeEventListener(CREATIVE_PROJECT_CHANGED, refresh)
  }, [projectId, loadOverview])

  const shouldPoll = Boolean(
    overview && (
      overview.boards.active > 0
      || overview.attention.activeRunCount > 0
      || overview.attention.waitingRunCount > 0
      || overview.attention.activeScriptTaskCount > 0
      || overview.assets.items.some((item) => item.generating)
    ),
  )

  useEffect(() => {
    if (!shouldPoll) return undefined
    let stopped = false
    let timer: number | undefined
    const tick = async () => {
      await loadOverview(true)
      if (!stopped) timer = window.setTimeout(tick, OVERVIEW_POLL_MS)
    }
    timer = window.setTimeout(tick, OVERVIEW_POLL_MS)
    return () => { stopped = true; window.clearTimeout(timer) }
  }, [shouldPoll, loadOverview])

  const filteredAssets = useMemo(() => {
    const items = overview?.assets.items ?? []
    if (assetFilter === 'ALL') return items
    return items.filter((item) => item.assetKind === assetFilter)
  }, [overview?.assets.items, assetFilter])

  const nextStep = useMemo(() => (overview ? resolveNextBestAction(overview) : null), [overview])

  const jumpToAssetInChapter = (asset: ProjectOverviewAssetItem) => {
    const chapterId = asset.firstChapterId ?? overview?.chapters[0]?.id
    if (!chapterId) {
      void onNavigateStage?.('SCRIPT')
      return
    }
    const query = new URLSearchParams({
      assetCategory: assetCategoryQueryValue(asset.assetKind),
      assetId: String(asset.id),
    })
    setSelectedAsset(null)
    void onNavigateChapter?.(chapterId, `?${query.toString()}`)
  }

  const handleNextAction = (action: OverviewActionId) => {
    if (!overview || !nextStep) return
    switch (action) {
      case 'storyboard':
        void onNavigateStage?.('STORYBOARD')
        break
      case 'open-approval':
        openCreativeTask(nextStep.targetRunId, projectId)
        break
      case 'import-script':
        importInputRef.current?.click()
        break
      case 'new-chapter':
        onOpenNewChapter?.()
        break
      case 'open-first-chapter':
        if (nextStep.targetChapterId) void onNavigateChapter?.(nextStep.targetChapterId)
        else void onNavigateStage?.('SCRIPT')
        break
      case 'complete-assets':
        if (nextStep.targetAsset) jumpToAssetInChapter(nextStep.targetAsset)
        else assetSectionRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
        break
    }
  }

  if (loading && !overview) {
    return (
      <section className="flex flex-1 items-center justify-center rounded-2xl border border-white/[0.08] bg-[#111113] py-20">
        <div className="flex items-center gap-2 text-xs text-zinc-400">
          <LoaderCircle size={16} className="animate-spin" />
          <span>正在加载项目概览…</span>
        </div>
      </section>
    )
  }

  if (error && !overview) {
    return (
      <section className="flex flex-1 flex-col items-center justify-center gap-3 rounded-2xl border border-red-500/25 bg-[#111113] p-8 text-center">
        <p role="alert" className="text-xs text-red-300">{error}</p>
        <Button variant="secondary" size="sm" onClick={() => { void loadOverview() }}>
          <RefreshCw size={13} />
          <span>重新加载</span>
        </Button>
      </section>
    )
  }

  if (!overview) return null

  const { project, artStyle, pipeline, boards, assets, chapters, attention } = overview
  const totalAttentionCount = attention.pendingApprovalCount + attention.activeRunCount + attention.activeScriptTaskCount
  const cover = project.coverPreviewUrl || project.coverUrl
  const styleImage = project.artStyleImagePreviewUrl || artStyle?.referenceImageUrl
  const description = project.description?.trim() || pipeline.scriptSynopsis?.trim() || ''

  return (
    <div className="@container min-w-0 flex-1 space-y-4 overflow-y-auto overscroll-contain pb-4 pr-0.5 lg:min-h-0">
      {error && (
        <div role="alert" className="flex items-center justify-between gap-2 rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-2 text-xs text-red-300">
          <span>{error}</span>
          <Button variant="ghost" size="sm" onClick={() => { void loadOverview() }}>重试</Button>
        </div>
      )}

      {/* 隐藏文件选择框，供顶部引导与章节区共用 */}
      <input
        ref={importInputRef}
        type="file"
        disabled={busy}
        accept=".txt,.md,text/plain,text/markdown"
        onChange={(event) => {
          void Promise.resolve(onImportScript?.(event)).finally(() => {
            void loadOverview(true)
          })
        }}
        className="sr-only"
      />

      {/* 1. 顶部：作品名片 + 视觉画风卡 */}
      <section className="grid grid-cols-1 items-start gap-3 @min-[860px]:grid-cols-[minmax(0,1.55fr)_minmax(300px,0.9fr)]">
        <div className="@container min-w-0 space-y-3">
          {/* 作品名片 */}
          <article className="@container min-w-0 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
            <div className="flex flex-col gap-4 @min-[480px]:flex-row">
              <button
                type="button"
                aria-label={cover ? '预览作品封面' : '设置作品封面'}
                onClick={() => cover ? setCoverOpen(true) : setSettingsOpen(true)}
                className={cn(
                  'group relative flex max-w-full shrink-0 self-center items-center justify-center overflow-hidden rounded-xl bg-[#17171b] ring-1 ring-inset ring-white/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white @min-[480px]:max-w-[42%] @min-[480px]:self-start',
                  cover ? 'cursor-zoom-in' : 'h-32 w-full cursor-pointer hover:bg-white/[0.06] @min-[480px]:h-40 @min-[480px]:w-32',
                )}
              >
                <MediaImage
                  src={cover}
                  alt={project.name}
                  showErrorText
                  fallback={
                    <span className="flex flex-col items-center gap-1.5 text-zinc-400">
                      <Clapperboard size={22} />
                      <span className="text-xs">设置封面</span>
                    </span>
                  }
                  className="h-auto max-h-56 w-auto max-w-full object-contain @min-[480px]:max-h-40"
                />
                {cover && (
                  <span className="absolute right-2 bottom-2 rounded-md bg-black/60 p-1.5 text-white opacity-0 transition-opacity group-hover:opacity-100 group-focus-visible:opacity-100">
                    <Expand size={13} />
                  </span>
                )}
              </button>

              <div className="flex min-w-0 flex-1 flex-col justify-between gap-3">
                <div className="space-y-2.5">
                  <div className="flex items-center justify-between gap-3">
                    <h2 className="min-w-0 truncate text-base font-semibold text-zinc-100" title={project.name}>{project.name}</h2>
                    <Button variant="secondary" size="sm" className="shrink-0" onClick={() => setSettingsOpen(true)}>
                      <Pencil size={12} />
                      <span>编辑设定</span>
                    </Button>
                  </div>
                  <ul className="flex flex-wrap items-center gap-1.5 text-[11px] text-zinc-300">
                    {project.visualTheme && <li className="max-w-full truncate rounded-md border border-white/[0.09] bg-white/[0.05] px-2 py-0.5">{project.visualTheme}</li>}
                    {project.genre && (
                      <li className="rounded-md border border-white/[0.09] bg-white/[0.05] px-2 py-0.5 font-medium text-zinc-100">
                        {project.genre}
                      </li>
                    )}
                    <li className="inline-flex items-center gap-1 rounded-md border border-white/[0.08] bg-[#17171c] px-2 py-0.5 text-zinc-300">
                      <Monitor size={11} className="text-zinc-400" />
                      <span>{project.aspectRatio || PROJECT_ASPECT_RATIOS[0].value}</span>
                    </li>
                    <li className="inline-flex items-center gap-1 rounded-md border border-white/[0.08] bg-[#17171c] px-2 py-0.5 text-zinc-400">
                      <Shield size={11} />
                      <span>{t(`projectVisibility.${project.visibilityScope || PROJECT_VISIBILITY_SCOPE.PRIVATE}`)}</span>
                    </li>
                    {pipeline.totalWordCount > 0 && (
                      <li className="rounded-md border border-white/[0.08] bg-[#17171c] px-2 py-0.5 tabular-nums text-zinc-400">
                        {formatWordCount(pipeline.totalWordCount)}
                      </li>
                    )}
                  </ul>

                  {description ? (
                    <div className="space-y-1">
                      <p className={cn('break-words text-xs leading-relaxed text-zinc-300', !descExpanded && 'line-clamp-3')}>
                        {description}
                      </p>
                      {description.length > 140 && (
                        <button
                          type="button"
                          onClick={() => setDescExpanded((v) => !v)}
                          className="cursor-pointer text-[11px] text-zinc-400 transition-colors hover:text-zinc-100"
                        >
                          {descExpanded ? '收起简介' : '展开全部简介'}
                        </button>
                      )}
                    </div>
                  ) : (
                    <p className="text-xs text-zinc-500">
                      暂无作品简介，可在「编辑设定」中补充。
                    </p>
                  )}
                </div>

                {project.updatedAt && Number.isFinite(Date.parse(project.updatedAt)) && (
                  <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-zinc-400">
                    <span className="inline-flex items-center gap-1">
                      <Clock3 size={11} />
                      更新于 {new Date(project.updatedAt).toLocaleString(locale, { dateStyle: 'short', timeStyle: 'short' })}
                    </span>
                  </div>
                )}
              </div>
            </div>
          </article>
          <ProjectStoryOverview
            key={projectId}
            token={accessToken}
            projectId={projectId}
            chapterCount={pipeline.chapterCount}
            onOpenScript={(chapterNumber) => {
              const chapter = chapters.find((item) => item.chapterNumber === chapterNumber)
              if (chapter && onNavigateChapter) void onNavigateChapter(chapter.id)
              else void onNavigateStage?.('SCRIPT')
            }}
          />
        </div>

        {/* 视觉画风锚点卡 */}
        <article className="flex min-w-0 flex-col justify-between gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
          <header className="flex items-center justify-between gap-2">
            <h2 className="inline-flex items-center gap-1.5 text-xs font-semibold text-zinc-100">
              <Palette size={14} className="text-zinc-400" />
              <span>画面媒介</span>
            </h2>
            {artStyle && (
              <Badge variant="secondary" className="text-[10px]">
                {artStyle.custom ? '自定义媒介' : project.artStyleImagePrompt ? '项目已调整' : '系统预设'}
              </Badge>
            )}
          </header>

          {artStyle ? (
            <div className="flex items-start gap-3">
              {styleImage && (
                <div className="relative h-[76px] w-[112px] shrink-0 overflow-hidden rounded-xl border border-white/[0.1] bg-[#18181d]">
                  <MediaImage src={styleImage} alt={artStyle.name || '画风参考'} className="size-full object-cover" />
                  <span className="absolute bottom-0 left-0 rounded-tr-md bg-black/65 px-1.5 py-0.5 text-[10px]">
                    {project.artStyleImageUrl ? '项目参考图' : '仅示例'}
                  </span>
                </div>
              )}
              <div className="min-w-0 flex-1 space-y-1">
                <strong className="block truncate text-sm font-semibold text-zinc-50">
                  {artStyle.name || t('projects.customArtStyle')}
                </strong>
                <p className="line-clamp-2 text-[11px] leading-relaxed text-zinc-400">
                  {artStyle.imagePrompt || artStyle.description || '尚未填写画风提示词。'}
                </p>
              </div>
            </div>
          ) : (
            <div className="flex items-center justify-between gap-3 rounded-xl border border-dashed border-white/[0.12] bg-[#151519] px-3.5 py-3">
              <div className="space-y-0.5">
                <strong className="block text-xs font-medium text-zinc-200">未选择画面媒介</strong>
                <p className="text-[11px] text-zinc-500">可选 2D、3D、写实摄影或自定义媒介。</p>
              </div>
              <Button variant="secondary" size="sm" onClick={() => setSettingsOpen(true)}>
                选择媒介
              </Button>
            </div>
          )}

          {artStyle && (
            <details className="rounded-lg border border-white/[0.07] bg-[#101014] px-3 py-2 text-[11px]">
              <summary className="cursor-pointer font-medium text-zinc-300">
                生图画风提示词 · {artStyle.imagePrompt || artStyle.description ? '各类资产共用' : '待设置'}
              </summary>
              <p className="mt-2 whitespace-pre-wrap break-words leading-relaxed text-zinc-400">{artStyle.imagePrompt || artStyle.description}</p>
              <Button size="sm" variant="secondary" className="mt-2 h-7 text-xs" onClick={() => setSettingsOpen(true)}>编辑画风</Button>
            </details>
          )}

          <Button variant="secondary" size="sm" className="w-full justify-between" onClick={() => setStyleOpen(true)}>
            画风试制与样板 <ChevronRight size={14} />
          </Button>
          <p className="text-[11px] text-zinc-500">生图时只发送已选的参考图。</p>
          {/* 世界美术圣经与项目画风锚点快捷入口 */}
          <div className="flex items-center justify-between gap-2.5 rounded-xl border border-white/[0.07] bg-[#16161b] px-3 py-2">
            <div className="flex min-w-0 items-center gap-2">
              {worldBible?.styleAnchorPreviewUrl ? (
                <span className="relative h-8 w-11 shrink-0 overflow-hidden rounded-md border border-amber-400/35 bg-[#0b0b0d]">
                  <MediaImage
                    src={worldBible.styleAnchorPreviewUrl}
                    alt={worldBible.styleAnchorAssetName || '画风锚点'}
                    className="h-full w-full object-cover"
                  />
                </span>
              ) : (
                <span className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-amber-400/20 bg-amber-500/10 text-amber-300">
                  <Compass size={14} />
                </span>
              )}
              <div className="min-w-0">
                <div className="flex items-center gap-1.5">
                  <strong className="truncate text-xs font-medium text-zinc-100">世界美术圣经</strong>
                  <span className="rounded bg-white/[0.06] px-1.5 py-0.5 text-[10px] tabular-nums text-zinc-300">
                    公共 {countFilledWorldBibleSections(worldBible?.bible)}/5 · 分类 {Object.keys(worldBible?.bible?.guides ?? {}).length}/3
                  </span>
                </div>
                <p className="truncate text-[10.5px] text-zinc-400">
                  {worldBible?.styleAnchorAssetName
                    ? `画风锚点：${worldBible.styleAnchorAssetName}`
                    : '分别设置角色、场景和道具的画法与参考图'}
                </p>
              </div>
            </div>
            <Button variant="secondary" size="sm" onClick={() => setWorldBibleOpen(true)} className="h-7 shrink-0 px-2.5 text-[11px]">
              查看 / 编辑
            </Button>
          </div>
        </article>
      </section>

      <section aria-label="项目进度" className="space-y-2.5">
        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-3">
          <PipelineCard
            step="01"
            icon={BookOpen}
            title="剧本"
            metric={`${pipeline.chapterCount} 章`}
            metricSuffix={pipeline.totalWordCount > 0 ? formatWordCount(pipeline.totalWordCount) : '待写入'}
            detail={pipeline.chapterCount ? '共 ' + pipeline.sceneCount + ' 场戏' : '导入或创建剧本章节'}
            progress={pipeline.chapterCount ? 100 : 0}
            highlighted={overview.workflowStage === 'SCRIPT'}
            onClick={() => { void onNavigateStage?.('SCRIPT') }}
          />
          <PipelineCard
            step="02"
            icon={UsersRound}
            title="视觉资产"
            metric={`${pipeline.assetReadyCount}/${pipeline.totalAssetCount}`}
            metricSuffix="已定妆"
            detail={`角色 ${pipeline.characterCount} · 场景 ${pipeline.sceneAssetCount} · 道具 ${pipeline.propCount}`}
            progress={pipeline.totalAssetCount > 0 ? Math.round((pipeline.assetReadyCount / pipeline.totalAssetCount) * 100) : 0}
            highlighted={overview.workflowStage === 'ASSETS' && !boards.chapters && !boards.active}
            onClick={() => { assetSectionRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' }) }}
          />
          <PipelineCard
            step="03"
            icon={Clapperboard}
            title="分镜与导演"
            metric={boards.chapters + '/' + pipeline.chapterCount}
            metricSuffix="章已分镜"
            detail={boards.beats ? '导演脚本 ' + boards.scripts + '/' + boards.beats + ' 段' : '按制作稿规划剧情段'}
            progress={boards.beats ? Math.round(boards.scripts / boards.beats * 100) : 0}
            highlighted={Boolean(boards.chapters || boards.active)}
            onClick={() => { void onNavigateStage?.('STORYBOARD') }}
          />
        </div>

        {nextStep && (
          <div
            className={cn(
              'flex flex-wrap items-center justify-between gap-3 rounded-2xl border px-4 py-3',
              nextStep.tone === 'amber'
                ? 'border-amber-500/35 bg-amber-500/[0.08]'
                : nextStep.tone === 'success'
                  ? 'border-emerald-500/25 bg-emerald-500/[0.06]'
                  : 'border-white/[0.09] bg-[#141418]',
            )}
          >
            <div className="flex min-w-0 items-start gap-2.5">
              <span
                className={cn(
                  'mt-0.5 inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border',
                  nextStep.tone === 'amber'
                    ? 'border-amber-400/30 bg-amber-400/15 text-amber-300'
                    : nextStep.tone === 'success'
                      ? 'border-emerald-400/30 bg-emerald-400/15 text-emerald-300'
                      : 'border-white/[0.1] bg-white/[0.06] text-zinc-100',
                )}
              >
                {nextStep.tone === 'amber'
                  ? <AlertTriangle size={14} />
                  : nextStep.tone === 'success'
                    ? <CheckCircle2 size={14} />
                    : <Sparkles size={14} />}
              </span>
              <div className="min-w-0">
                <strong className="block text-xs font-semibold text-zinc-100">{nextStep.title}</strong>
                <p className="mt-0.5 text-[11px] text-zinc-400">{nextStep.description}</p>
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              {nextStep.secondaryLabel && nextStep.secondaryAction && (
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={busy}
                  onClick={() => handleNextAction(nextStep.secondaryAction!)}
                >
                  {nextStep.secondaryLabel}
                </Button>
              )}
              <Button
                size="sm"
                disabled={busy}
                onClick={() => handleNextAction(nextStep.primaryAction)}
              >
                <span>{nextStep.primaryLabel}</span>
                <ArrowRight size={13} />
              </Button>
            </div>
          </div>
        )}
      </section>

      <div className="grid grid-cols-1 gap-4 xl:grid-cols-[minmax(0,1.52fr)_minmax(310px,0.92fr)]">
        {/* 左栏 */}
        <div className="min-w-0 space-y-4">
          {/* 3A. 全剧视觉资产墙 */}
          <section
            ref={assetSectionRef}
            aria-label="全剧视觉资产"
            className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4"
          >
            <header className="flex flex-wrap items-center justify-between gap-2.5">
              <div className="flex items-center gap-2">
                <h2 className="text-sm font-semibold text-zinc-100">全剧视觉资产</h2>
                <span className="rounded-md bg-white/[0.06] px-2 py-0.5 text-[11px] tabular-nums text-zinc-400">
                  {assets.readyCount}/{assets.totalCount} 已定妆
                </span>
              </div>

              <div
                role="group"
                aria-label="筛选全剧资产分类"
                className="inline-flex gap-1 rounded-xl border border-white/[0.08] bg-[#0b0b0d] p-0.5"
              >
                {ASSET_TABS.map(({ value, label }) => {
                  const active = assetFilter === value
                  const count = value === 'ALL'
                    ? assets.totalCount
                    : value === 'CHARACTER'
                      ? assets.characterCount
                      : value === 'SCENE'
                        ? assets.sceneCount
                        : assets.propCount
                  return (
                    <button
                      key={value}
                      type="button"
                      aria-pressed={active}
                      onClick={() => setAssetFilter(value)}
                      className={cn(
                        'h-6 cursor-pointer rounded-lg px-2 text-[11px] font-medium transition-colors',
                        active ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
                      )}
                    >
                      {label} {count}
                    </button>
                  )
                })}
              </div>
            </header>

            {filteredAssets.length > 0 ? (
              <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-3 lg:grid-cols-4">
                {filteredAssets.map((asset) => {
                  const Icon = asset.assetKind === 'CHARACTER'
                    ? UsersRound
                    : asset.assetKind === 'SCENE'
                      ? Mountain
                      : Box
                  return (
                    <button
                      key={asset.id}
                      type="button"
                      onClick={() => setSelectedAsset(asset)}
                      className="group flex cursor-pointer flex-col overflow-hidden rounded-xl border border-white/[0.08] bg-[#151519] text-left transition-all duration-150 hover:border-white/[0.22] hover:bg-[#19191f]"
                    >
                      <div className="relative aspect-[4/3] w-full overflow-hidden bg-[#0c0c0f]">
                        <MediaImage
                          src={asset.previewUrl}
                          alt={asset.displayName}
                          fallback={
                            <div className="flex h-full w-full flex-col items-center justify-center gap-1 text-zinc-600">
                              <Icon size={20} />
                              <span className="text-[10px]">待生成定妆图</span>
                            </div>
                          }
                          className={cn(
                            'absolute inset-0 h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.04]',
                            asset.assetKind === 'CHARACTER' && 'object-top',
                          )}
                        />
                        <span className="absolute left-1.5 top-1.5 rounded-md bg-black/75 px-1.5 py-0.5 text-[10px] font-medium text-zinc-200 backdrop-blur-xs">
                          {assetKindLabel(asset.assetKind)}
                        </span>
                        {asset.generating ? (
                          <span className="absolute right-1.5 top-1.5 inline-flex items-center gap-1 rounded-md bg-amber-500/85 px-1.5 py-0.5 text-[10px] font-medium text-zinc-950">
                            <LoaderCircle size={10} className="animate-spin" />
                            生成中
                          </span>
                        ) : asset.hasPrimaryVisual ? (
                          <span
                            title="已设定基准图"
                            className="absolute right-1.5 top-1.5 inline-flex h-5 w-5 items-center justify-center rounded-md bg-white text-zinc-950 shadow"
                          >
                            <Star size={10} className="fill-current" />
                          </span>
                        ) : null}
                      </div>

                      <div className="flex flex-1 flex-col gap-0.5 p-2.5">
                        <div className="flex items-center justify-between gap-1">
                          <strong className="truncate text-xs font-semibold text-zinc-100">
                            {asset.displayName}
                          </strong>
                          {asset.roleLabel && (
                            <span className="shrink-0 truncate rounded bg-white/[0.06] px-1.5 py-0.5 text-[10px] text-zinc-400">
                              {asset.roleLabel}
                            </span>
                          )}
                        </div>
                        <small className="text-[10px] tabular-nums text-zinc-500">
                          {asset.chapterCount > 0 ? `${asset.chapterCount} 章出场` : '未关联章节'}
                          {' · '}
                          {asset.generatedVisualCount}/{Math.max(asset.visualCount, asset.generatedVisualCount)} 图
                        </small>
                      </div>
                    </button>
                  )
                })}
              </div>
            ) : (
              <div className="flex flex-col items-center justify-center gap-2 rounded-xl border border-dashed border-white/[0.1] bg-[#141418] px-4 py-8 text-center">
                <UsersRound size={22} className="text-zinc-500" />
                <p className="text-xs text-zinc-400">
                  {assets.totalCount === 0
                    ? '首稿完成后自动识别角色、场景与道具，也可在剧本页手动添加。'
                    : `当前分类下暂无${assetKindLabel(assetFilter === 'ALL' ? null : assetFilter)}资产`}
                </p>
                {assets.totalCount === 0 && (
                  <Button variant="secondary" size="sm" onClick={() => { void onNavigateStage?.('SCRIPT') }}>
                    前往剧本管理资产
                  </Button>
                )}
              </div>
            )}
          </section>

          {/* 3B. 章节进度表 */}
          <section aria-label="章节进度" className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
            <header className="flex flex-wrap items-center justify-between gap-2.5">
              <div className="flex items-center gap-2">
                <h2 className="text-sm font-semibold text-zinc-100">章节进度</h2>
                <span className="rounded-md bg-white/[0.06] px-2 py-0.5 text-[11px] tabular-nums text-zinc-400">
                  {chapters.length} 章
                </span>
              </div>

              <div className="flex flex-wrap items-center gap-1.5">
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={busy}
                  onClick={() => importInputRef.current?.click()}
                >
                  <FileText size={13} />
                  <span>导入剧本</span>
                </Button>
                <Button
                  size="sm"
                  disabled={busy}
                  onClick={() => onOpenNewChapter?.()}
                >
                  <Plus size={13} />
                  <span>新增章节</span>
                </Button>
              </div>
            </header>

            {chapters.length > 0 ? (
              <ul className="space-y-2">
                {chapters.map((chapter) => (
                  <ChapterProgressRow
                    key={chapter.id}
                    chapter={chapter}
                    onOpenScript={() => { void onNavigateChapter?.(chapter.id) }}
                  />
                ))}
              </ul>
            ) : (
              <div className="flex flex-col items-center justify-center gap-2.5 rounded-xl border border-dashed border-white/[0.1] bg-[#141418] px-4 py-10 text-center">
                <BookOpen size={24} className="text-zinc-500" />
                <p className="text-xs font-medium text-zinc-200">还没有剧本章节</p>
                <p className="text-[11px] text-zinc-500">支持导入整本 TXT / Markdown 自动分章，或手动写下第一章。</p>
              </div>
            )}
          </section>
        </div>

        <div className="min-w-0 space-y-4">
          {/* 3C. 待办与运行中任务 */}
          <section aria-label="任务与待办" className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
            <header className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <h2 className="text-sm font-semibold text-zinc-100">任务与待办</h2>
                {totalAttentionCount > 0 && (
                  <Badge variant={attention.pendingApprovalCount > 0 ? 'warning' : 'default'} className="text-[10px]">
                    {totalAttentionCount} 项待关注
                  </Badge>
                )}
              </div>
              <Button
                variant="ghost"
                size="sm"
                onClick={() => openCreativeTask(undefined, projectId)}
                className="h-7 px-2 text-xs text-zinc-400 hover:text-zinc-100"
              >
                <span>任务中心</span>
                <ChevronRight size={13} />
              </Button>
            </header>

            {attention.scriptTasks.length > 0 || attention.runs.length > 0 ? (
              <ul className="space-y-2">
                {attention.scriptTasks.map((task) => (
                  <li
                    key={`script-task-${task.id}`}
                    className="rounded-xl border border-white/[0.08] bg-[#151519] px-3 py-2.5 text-xs"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <strong className="truncate font-medium text-zinc-100">{task.title}</strong>
                      <Badge variant={task.status === 'FAILED' || task.status === 'PARTIAL_FAILED' ? 'destructive' : 'secondary'} className="text-[10px]">
                        {(RUN_STATUS_LABEL as Record<string, string>)[task.status] ?? task.status}
                      </Badge>
                    </div>
                    <p className="mt-1 text-[11px] tabular-nums text-zinc-400">
                      进度 {task.completedUnits ?? 0}/{task.totalUnits || '?'}
                      {task.currentUnit ? ` · ${task.currentUnit}` : ''}
                    </p>
                    {task.lastError && <p className="mt-1 line-clamp-2 text-[11px] text-red-300">{task.lastError}</p>}
                  </li>
                ))}

                {attention.runs.map((run) => (
                  <li key={run.runId}>
                    <button
                      type="button"
                      onClick={() => openCreativeTask(run.runId, projectId)}
                      className={cn(
                        'flex w-full cursor-pointer items-center gap-2.5 rounded-xl border px-3 py-2.5 text-left transition-colors',
                        run.hasPendingApproval
                          ? 'border-amber-500/35 bg-amber-500/[0.08] hover:border-amber-400/50'
                          : run.status === 'FAILED'
                            ? 'border-red-500/25 bg-red-500/[0.06] hover:border-red-400/40'
                            : 'border-white/[0.08] bg-[#151519] hover:border-white/[0.2]',
                      )}
                    >
                      <span className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-white/[0.09] bg-[#1c1c22] text-zinc-200">
                        {['QUEUED', 'ACTIVE'].includes(run.status)
                          ? <LoaderCircle size={13} className="animate-spin" />
                          : <Bot size={13} />}
                      </span>
                      <div className="min-w-0 flex-1">
                        <div className="flex items-center gap-1.5">
                          <strong className="truncate text-xs font-medium text-zinc-100">
                            {creativeTaskName(run)}
                          </strong>
                          {run.hasPendingApproval && (
                            <Badge variant="warning" className="shrink-0 text-[10px]">待审批</Badge>
                          )}
                        </div>
                        <small className="mt-0.5 block truncate text-[11px] text-zinc-400">
                          {run.errorMessage
                            ? run.errorMessage
                            : (RUN_STATUS_LABEL as Record<string, string>)[run.status] ?? run.status}
                        </small>
                      </div>
                      <ChevronRight size={14} className="shrink-0 text-zinc-500" />
                    </button>
                  </li>
                ))}
              </ul>
            ) : (
              <div className="flex items-center justify-between gap-3 rounded-xl border border-white/[0.06] bg-[#151519] px-3.5 py-3">
                <div className="space-y-0.5">
                  <strong className="block text-xs font-medium text-zinc-200">暂无运行中或待审批任务</strong>
                  <p className="text-[11px] text-zinc-500">可随时召唤项目管理助手协助编辑剧本和资产。</p>
                </div>
                <Button variant="secondary" size="sm" onClick={() => openCreativeTask(undefined, projectId)}>
                  打开助手
                </Button>
              </div>
            )}
          </section>
        </div>
      </div>

      {coverOpen && cover && (
        <ImageLightboxDialog src={cover} title={project.name} subtitle="作品封面" onClose={() => setCoverOpen(false)} />
      )}

      {styleOpen && <StyleBoardDrawer token={accessToken} project={projectId} ratio={project.aspectRatio}
        assets={assets.items} close={() => setStyleOpen(false)}
        edit={() => { setStyleOpen(false); setSettingsOpen(true) }} />}

      {/* 项目设置编辑弹窗 */}
      <ProjectSettingsDialog
        open={settingsOpen}
        accessToken={accessToken}
        project={project}
        onOpenChange={setSettingsOpen}
        onSaved={async () => {
          notifyCreativeProjectChanged(projectId)
          await loadOverview(true)
          await onProjectUpdated?.()
        }}
      />

      {/* 项目级世界美术圣经与画风锚点管理抽屉 */}
      {worldBibleOpen && (
        <WorldVisualBibleDrawer
          accessToken={accessToken}
          projectId={projectId}
          initialData={worldBible}
          onUpdated={(next) => {
            setWorldBible(next)
            void loadOverview(true)
          }}
          onClose={() => setWorldBibleOpen(false)}
        />
      )}

      {/* 资产快速详情预览弹窗 */}
      <Dialog open={Boolean(selectedAsset)} onOpenChange={(open) => { if (!open) setSelectedAsset(null) }}>
        {selectedAsset && (
          <DialogContent closeLabel="关闭资产详情" className="max-w-2xl p-5">
            <DialogHeader>
              <div className="flex flex-wrap items-center gap-2">
                <Badge variant="secondary" className="text-[10px]">{assetKindLabel(selectedAsset.assetKind)}</Badge>
                <DialogTitle className="text-base">{selectedAsset.displayName}</DialogTitle>
                {selectedAsset.roleLabel && (
                  <Badge variant="default" className="text-[10px]">{selectedAsset.roleLabel}</Badge>
                )}
              </div>
            </DialogHeader>

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-[220px_minmax(0,1fr)]">
              <div className="relative aspect-[4/3] w-full overflow-hidden rounded-xl border border-white/[0.1] bg-[#0b0b0d] sm:aspect-square">
                <MediaImage
                  src={selectedAsset.previewUrl}
                  alt={selectedAsset.displayName}
                  fallback={
                    <div className="flex h-full w-full flex-col items-center justify-center gap-1 text-zinc-600">
                      <ImageOff size={22} />
                      <span className="text-[11px]">尚未生成定妆图</span>
                    </div>
                  }
                  className={cn(
                    'absolute inset-0 h-full w-full object-cover',
                    selectedAsset.assetKind === 'CHARACTER' && 'object-top',
                  )}
                />
              </div>

              <div className="min-w-0 space-y-2.5 text-xs">
                <div className="flex flex-wrap gap-2 text-[11px] text-zinc-400">
                  <span className="rounded-md bg-white/[0.05] px-2 py-0.5 tabular-nums">
                    已生成 {selectedAsset.generatedVisualCount}/{Math.max(selectedAsset.visualCount, selectedAsset.generatedVisualCount)} 张设定图
                  </span>
                  <span className="rounded-md bg-white/[0.05] px-2 py-0.5 tabular-nums">
                    出场 {selectedAsset.chapterCount} 章
                  </span>
                  {selectedAsset.firstChapterTitle && (
                    <span className="rounded-md bg-white/[0.05] px-2 py-0.5">
                      首次出场：{selectedAsset.firstChapterTitle}
                    </span>
                  )}
                </div>

                {buildAssetProfileFields(selectedAsset).length > 0 ? (
                  <dl className="max-h-60 space-y-2 overflow-y-auto pr-1">
                    {buildAssetProfileFields(selectedAsset).map(([label, value]) => (
                      <div key={label} className="space-y-0.5">
                        <dt className="text-[11px] text-zinc-500">{label}</dt>
                        <dd className="whitespace-pre-wrap break-words leading-relaxed text-zinc-200">{value}</dd>
                      </div>
                    ))}
                  </dl>
                ) : (
                  <p className="py-4 text-zinc-500">暂无详细设定文本，前往章节资产面板补充设定或生成多视角图。</p>
                )}
              </div>
            </div>

            <DialogFooter>
              <Button variant="secondary" size="sm" onClick={() => setSelectedAsset(null)}>
                关闭
              </Button>
              <Button size="sm" onClick={() => jumpToAssetInChapter(selectedAsset)}>
                <span>在章节中编辑与生图</span>
                <ArrowRight size={13} />
              </Button>
            </DialogFooter>
          </DialogContent>
        )}
      </Dialog>
    </div>
  )
}

function PipelineCard({
  step,
  icon: Icon,
  title,
  metric,
  metricSuffix,
  detail,
  progress,
  highlighted,
  onClick,
}: {
  step: string
  icon: typeof BookOpen
  title: string
  metric: string
  metricSuffix: string
  detail: string
  progress: number
  highlighted: boolean
  onClick: () => void
}) {
  const clamped = Math.max(0, Math.min(100, progress))
  return (
    <button
      type="button"
      onClick={onClick}
      className={cn(
        'group flex cursor-pointer flex-col justify-between gap-2.5 rounded-2xl border p-3.5 text-left transition-all duration-150',
        highlighted
          ? 'border-white/[0.24] bg-[#17171d] shadow-[inset_0_1px_0_rgba(255,255,255,0.08)]'
          : 'border-white/[0.08] bg-[#111113] hover:border-white/[0.18] hover:bg-[#15151a]',
      )}
    >
      <div className="flex items-center justify-between gap-2">
        <span className="inline-flex items-center gap-1.5 text-[11px] font-medium text-zinc-400">
          <span className="font-mono text-[10px] text-zinc-500">{step}</span>
          <Icon size={13} className="text-zinc-300" />
          <span className="text-zinc-200">{title}</span>
        </span>
        <ChevronRight size={13} className="text-zinc-600 transition-transform group-hover:translate-x-0.5 group-hover:text-zinc-200" />
      </div>

      <div>
        <div className="flex items-baseline gap-1.5">
          <strong className="text-lg font-semibold tabular-nums tracking-tight text-zinc-50">{metric}</strong>
          <span className="truncate text-[11px] text-zinc-400">{metricSuffix}</span>
        </div>
        <p className="mt-0.5 truncate text-[11px] text-zinc-500">{detail}</p>
      </div>

      <div className="h-1 w-full overflow-hidden rounded-full bg-white/[0.07]">
        <div
          style={{ width: `${clamped}%` }}
          className={cn(
            'h-full rounded-full transition-all duration-300',
            clamped >= 100 ? 'bg-emerald-400/80' : highlighted ? 'bg-white' : 'bg-zinc-400/75',
          )}
        />
      </div>
    </button>
  )
}

function ChapterProgressRow({
  chapter,
  onOpenScript,
}: {
  chapter: ProjectChapterProgress
  onOpenScript: () => void
}) {
  return (
    <li className="flex flex-col gap-2.5 rounded-xl border border-white/[0.07] bg-[#151519] p-3 transition-colors hover:border-white/[0.16] sm:flex-row sm:items-center sm:justify-between">
      <div className="min-w-0 flex-1 space-y-1">
        <div className="flex flex-wrap items-center gap-2">
          <span className="rounded bg-white/[0.06] px-1.5 py-0.5 font-mono text-[10px] text-zinc-400">
            CH {String(chapter.chapterNumber).padStart(2, '0')}
          </span>
          <button
            type="button"
            onClick={onOpenScript}
            className="min-w-0 cursor-pointer truncate text-left text-[13px] font-semibold text-zinc-100 hover:text-white"
          >
            {chapter.title}
          </button>
          {chapter.parseStatus === 'PROCESSING' && (
            <Badge variant="secondary" className="text-[10px]">处理中</Badge>
          )}
          {chapter.parseStatus === 'FAILED' && (
            <Badge variant="destructive" className="text-[10px]">解析异常</Badge>
          )}
        </div>

        {chapter.synopsis && (
          <p className="line-clamp-1 text-[11px] text-zinc-400">{chapter.synopsis}</p>
        )}

        <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] tabular-nums text-zinc-500">
          <span>{formatWordCount(chapter.wordCount)}</span>
          <span>{chapter.sceneCount} 场戏</span>
          <span className={chapter.assetCount > 0 && chapter.assetReadyCount === chapter.assetCount ? 'text-emerald-400/90' : undefined}>
            资产 {chapter.assetReadyCount}/{chapter.assetCount}
          </span>
        </div>
      </div>

      <div className="flex shrink-0 items-center gap-1.5">
        <Button variant="secondary" size="sm" onClick={onOpenScript} className="h-7 px-2.5 text-[11px]">
          <BookOpen size={12} />
          <span>剧本</span>
        </Button>
      </div>
    </li>
  )
}
