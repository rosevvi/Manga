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
  Download,
  Expand,
  FileText,
  Film,
  Image as ImageIcon,
  ImageOff,
  LoaderCircle,
  Monitor,
  Mountain,
  Palette,
  Pencil,
  Play,
  Plus,
  RefreshCw,
  Shield,
  Sparkles,
  Star,
  UsersRound,
  Video,
  WandSparkles,
} from 'lucide-react'
import { getProjectOverview } from '@/api/projectApi'
import { getWorldVisualBible } from '@/api/worldVisualBibleApi'
import { createManualRun } from '@/api/creativeRunApi'
import { getGeneratedMediaDownload } from '@/api/generationApi'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '@/constants/creative'
import { PROJECT_ASPECT_RATIOS, PROJECT_VISIBILITY_SCOPE } from '@/constants/project'
import { toast } from '@/stores/toastStore'
import type {
  ProjectAssetKind,
  ProjectChapterProgress,
  ProjectOverviewAssetItem,
  ProjectOverviewSnapshot,
  ProjectRecentOutput,
} from '@/types/project'
import { countFilledWorldBibleSections, type WorldVisualBibleResponse } from '@/types/worldVisualBible'
import AssistantMarkdown from './AssistantMarkdown'
import MediaImage from './MediaImage'
import ProjectSettingsDialog from './ProjectSettingsDialog'
import WorldVisualBibleDrawer from './WorldVisualBibleDrawer'
import { CREATIVE_PROJECT_CHANGED, notifyCreativeProjectChanged } from './creativeProjectEvents'
import { creativeTaskName, openCreativeTask, RUN_STATUS_LABEL } from './creativeTaskEvents'
import {
  assetCategoryQueryValue,
  assetKindLabel,
  buildAssetProfileFields,
  formatDuration,
  formatWordCount,
  outputKindLabel,
  resolveNextBestAction,
  type OverviewActionId,
} from './projectOverviewHelpers'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Textarea } from '@/components/ui/textarea'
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

/** 项目概览制片驾驶舱：作品名片与画风、四阶段管线、全剧视觉资产墙、章节制片进度、待办与全本解析、作品画廊。 */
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
  const [actionBusy, setActionBusy] = useState(false)
  const [descExpanded, setDescExpanded] = useState(false)
  const [assetFilter, setAssetFilter] = useState<'ALL' | ProjectAssetKind>('ALL')
  const [settingsOpen, setSettingsOpen] = useState(false)
  const [worldBible, setWorldBible] = useState<WorldVisualBibleResponse | null>(null)
  const [worldBibleOpen, setWorldBibleOpen] = useState(false)
  const [selectedAsset, setSelectedAsset] = useState<ProjectOverviewAssetItem | null>(null)
  const [analysisModalOpen, setAnalysisModalOpen] = useState(false)
  const [previewOutput, setPreviewOutput] = useState<ProjectRecentOutput | null>(null)
  const [downloadingJobId, setDownloadingJobId] = useState<string | null>(null)
  const [showAiChapter, setShowAiChapter] = useState(false)
  const [chapterPrompt, setChapterPrompt] = useState('')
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
      overview.attention.activeRunCount > 0
      || overview.attention.waitingRunCount > 0
      || overview.attention.activeScriptTaskCount > 0
      || overview.assets.items.some((item) => item.generating)
      || ['QUEUED', 'ACTIVE'].includes(overview.scriptAnalysis?.latestRun?.status ?? '')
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

  const runAction = async (operation: () => Promise<void>) => {
    if (actionBusy || busy) return
    setActionBusy(true)
    try {
      await operation()
    } catch (failure) {
      toast.error(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setActionBusy(false)
    }
  }

  const startParseScript = () => runAction(async () => {
    const scriptId = overview?.pipeline.scriptId
    if (!scriptId) {
      toast.warning('请先导入或创建章节后再解析剧本')
      return
    }
    const run = await createManualRun(accessToken, {
      requestId: globalThis.crypto.randomUUID(),
      projectId,
      operationType: CREATIVE_OPERATION.PARSE_SCRIPT,
      target: { resourceType: CREATIVE_RESOURCE.SCRIPT, resourceId: scriptId },
      instruction: t('script.analysisInstruction'),
      permissionPolicy: CREATIVE_PERMISSION.READ_ONLY,
    })
    openCreativeTask(run.runId, projectId)
    void loadOverview(true)
  })

  const startChapterStoryboard = (chapter: { id: number; title: string }) => runAction(async () => {
    const run = await createManualRun(accessToken, {
      requestId: globalThis.crypto.randomUUID(),
      projectId,
      operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD,
      target: { resourceType: CREATIVE_RESOURCE.CHAPTER, resourceId: chapter.id },
      instruction: `为章节《${chapter.title}》生成分镜`,
      permissionPolicy: CREATIVE_PERMISSION.PROPOSE_CHANGES,
    })
    openCreativeTask(run.runId, projectId)
    void loadOverview(true)
  })

  const startAiChapter = () => runAction(async () => {
    const prompt = chapterPrompt.trim()
    if (!prompt) return
    const run = await createManualRun(accessToken, {
      requestId: globalThis.crypto.randomUUID(),
      projectId,
      operationType: CREATIVE_OPERATION.GENERATE_SCRIPT_CHAPTER,
      target: { resourceType: CREATIVE_RESOURCE.PROJECT, resourceId: projectId },
      instruction: prompt,
      permissionPolicy: CREATIVE_PERMISSION.PROPOSE_CHANGES,
    })
    setChapterPrompt('')
    setShowAiChapter(false)
    openCreativeTask(run.runId, projectId)
    void loadOverview(true)
  })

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

  const jumpToOutputSource = (output: ProjectRecentOutput) => {
    setPreviewOutput(null)
    if (output.shotId != null) {
      const query = new URLSearchParams({ shot: String(output.shotId) })
      if (output.chapterId != null) query.set('chapter', String(output.chapterId))
      void onNavigateStage?.(output.video ? 'GENERATION' : 'STORYBOARD', `?${query.toString()}`)
      return
    }
    if (output.chapterId != null && output.assetId != null) {
      const query = new URLSearchParams({
        assetCategory: assetCategoryQueryValue(output.assetKind),
        assetId: String(output.assetId),
      })
      void onNavigateChapter?.(output.chapterId, `?${query.toString()}`)
      return
    }
    if (output.runId) {
      openCreativeTask(output.runId, projectId)
    }
  }

  const downloadOutput = async (output: ProjectRecentOutput) => {
    setDownloadingJobId(output.jobId)
    try {
      const result = await getGeneratedMediaDownload(accessToken, output.jobId)
      const url = resolveMediaUrl(result.url)
      if (!url) throw new Error('下载地址不可用，请刷新后重试')
      let objectUrl: string | undefined
      if (result.url.startsWith('/') && !result.url.startsWith('//') && new URL(url).origin !== window.location.origin) {
        const response = await fetch(url)
        if (!response.ok) throw new Error('下载失败，请稍后重试')
        objectUrl = URL.createObjectURL(await response.blob())
      }
      const anchor = document.createElement('a')
      anchor.href = objectUrl || url
      anchor.download = `${output.title.replace(/[\\/:*?"<>|]/g, '_') || output.jobId}.${output.video ? 'mp4' : 'png'}`
      anchor.rel = 'noreferrer'
      document.body.appendChild(anchor)
      anchor.click()
      anchor.remove()
      if (objectUrl) window.setTimeout(() => URL.revokeObjectURL(objectUrl), 1000)
    } catch (failure) {
      toast.error(failure instanceof Error ? failure.message : String(failure), '下载失败')
    } finally {
      setDownloadingJobId(null)
    }
  }

  const handleNextAction = (action: OverviewActionId) => {
    if (!overview || !nextStep) return
    switch (action) {
      case 'open-approval':
        openCreativeTask(nextStep.targetRunId, projectId)
        break
      case 'import-script':
        importInputRef.current?.click()
        break
      case 'new-chapter':
        onOpenNewChapter?.()
        break
      case 'parse-script':
        void startParseScript()
        break
      case 'open-first-chapter':
        if (nextStep.targetChapterId) void onNavigateChapter?.(nextStep.targetChapterId)
        else void onNavigateStage?.('SCRIPT')
        break
      case 'complete-assets':
        if (nextStep.targetAsset) jumpToAssetInChapter(nextStep.targetAsset)
        else assetSectionRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
        break
      case 'generate-first-storyboard': {
        const target = overview.chapters.find((c) => c.id === nextStep.targetChapterId) ?? overview.chapters[0]
        if (target) void startChapterStoryboard(target)
        break
      }
      case 'open-storyboard':
        void onNavigateStage?.('STORYBOARD')
        break
      case 'open-video':
        void onNavigateStage?.('GENERATION')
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

  const { project, artStyle, pipeline, assets, chapters, attention, scriptAnalysis, recentOutputs } = overview
  const isParsing = ['QUEUED', 'ACTIVE'].includes(scriptAnalysis?.latestRun?.status ?? '')
  const totalAttentionCount = attention.pendingApprovalCount + attention.activeRunCount + attention.activeScriptTaskCount
  const description = project.description?.trim() || pipeline.scriptSynopsis?.trim() || ''

  return (
    <div className="min-w-0 flex-1 space-y-4 overflow-y-auto overscroll-contain pb-4 pr-0.5 lg:min-h-0">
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
        disabled={busy || actionBusy}
        accept=".txt,.md,text/plain,text/markdown"
        onChange={(event) => {
          void Promise.resolve(onImportScript?.(event)).finally(() => {
            void loadOverview(true)
          })
        }}
        className="sr-only"
      />

      {/* 1. 顶部：作品名片 + 视觉画风卡 */}
      <section className="grid grid-cols-1 gap-3 xl:grid-cols-[minmax(0,1.55fr)_minmax(300px,0.9fr)]">
        {/* 作品名片 */}
        <article className="flex flex-col gap-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-4 sm:flex-row">
          <div className="relative aspect-[16/10] w-full shrink-0 overflow-hidden rounded-xl border border-white/[0.09] bg-[#17171b] sm:aspect-[4/3] sm:w-[168px]">
            <MediaImage
              src={project.coverPreviewUrl || project.coverUrl}
              alt={project.name}
              fallback={
                <div className="flex h-full w-full flex-col items-center justify-center gap-1.5 text-zinc-600">
                  <Clapperboard size={24} />
                  <span className="text-[10px]">暂无封面</span>
                </div>
              }
              className="absolute inset-0 h-full w-full object-cover"
            />
          </div>

          <div className="flex min-w-0 flex-1 flex-col justify-between gap-3">
            <div className="space-y-2.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <ul className="flex flex-wrap items-center gap-1.5 text-[11px] text-zinc-300">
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

                <Button variant="secondary" size="sm" onClick={() => setSettingsOpen(true)}>
                  <Pencil size={12} />
                  <span>编辑设定</span>
                </Button>
              </div>

              {description ? (
                <div className="space-y-1">
                  <p className={cn('text-xs leading-relaxed text-zinc-300', !descExpanded && 'line-clamp-3')}>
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
                  尚未填写作品简介，点击右上角「编辑设定」补充故事背景、受众定位与制作说明。
                </p>
              )}
            </div>

            {project.updatedAt && Number.isFinite(Date.parse(project.updatedAt)) && (
              <div className="flex flex-wrap items-center gap-3 border-t border-white/[0.06] pt-2 text-[11px] text-zinc-500">
                <span className="inline-flex items-center gap-1">
                  <Clock3 size={11} />
                  最近更新：{new Date(project.updatedAt).toLocaleString(locale, { dateStyle: 'short', timeStyle: 'short' })}
                </span>
                {pipeline.totalDurationSeconds > 0 && (
                  <span className="inline-flex items-center gap-1 tabular-nums">
                    <Film size={11} />
                    预估成片 {formatDuration(pipeline.totalDurationSeconds)}
                  </span>
                )}
              </div>
            )}
          </div>
        </article>

        {/* 视觉画风锚点卡 */}
        <article className="flex flex-col justify-between gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
          <header className="flex items-center justify-between gap-2">
            <h2 className="inline-flex items-center gap-1.5 text-xs font-semibold text-zinc-100">
              <Palette size={14} className="text-zinc-400" />
              <span>视觉画风基调</span>
            </h2>
            {artStyle && (
              <Badge variant="secondary" className="text-[10px]">
                {artStyle.custom ? '自定义画风' : '内置预设'}
              </Badge>
            )}
          </header>

          {artStyle ? (
            <div className="flex items-start gap-3">
              <div className="relative h-[76px] w-[112px] shrink-0 overflow-hidden rounded-xl border border-white/[0.1] bg-[#18181d]">
                <MediaImage
                  src={artStyle.referenceImageUrl}
                  alt={artStyle.name || '画风参考'}
                  fallback={
                    <div className="flex h-full w-full items-center justify-center text-zinc-600">
                      <ImageOff size={18} />
                    </div>
                  }
                  className="absolute inset-0 h-full w-full object-cover"
                />
              </div>
              <div className="min-w-0 flex-1 space-y-1">
                <strong className="block truncate text-sm font-semibold text-zinc-50">
                  {artStyle.name || t('projects.customArtStyle')}
                </strong>
                <p className="line-clamp-2 text-[11px] leading-relaxed text-zinc-400">
                  {artStyle.description || artStyle.imagePrompt || '已绑定项目视觉风格，将作为资产和分镜生图参考。'}
                </p>
              </div>
            </div>
          ) : (
            <div className="flex items-center justify-between gap-3 rounded-xl border border-dashed border-white/[0.12] bg-[#151519] px-3.5 py-3">
              <div className="space-y-0.5">
                <strong className="block text-xs font-medium text-zinc-200">未设定画风</strong>
                <p className="text-[11px] text-zinc-500">选定国漫、日漫、写实或自定义参考图，统一全剧画风。</p>
              </div>
              <Button variant="secondary" size="sm" onClick={() => setSettingsOpen(true)}>
                选择画风
              </Button>
            </div>
          )}

          {artStyle?.imagePrompt && (
            <p
              title={artStyle.imagePrompt}
              className="truncate rounded-lg border border-white/[0.06] bg-[#0c0c0f] px-2.5 py-1.5 font-mono text-[10px] text-zinc-500"
            >
              Prompt: {artStyle.imagePrompt}
            </p>
          )}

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
                    {countFilledWorldBibleSections(worldBible?.bible)}/5
                  </span>
                </div>
                <p className="truncate text-[10.5px] text-zinc-400">
                  {worldBible?.styleAnchorAssetName
                    ? `画风锚点：${worldBible.styleAnchorAssetName}`
                    : '统一全项目渲染介质、建筑材质与场景拓扑'}
                </p>
              </div>
            </div>
            <Button variant="secondary" size="sm" onClick={() => setWorldBibleOpen(true)} className="h-7 shrink-0 px-2.5 text-[11px]">
              查看 / 编辑
            </Button>
          </div>
        </article>
      </section>

      {/* 2. 四阶段制片管线 + 智能下一步引导 */}
      <section aria-label="制片进度管线" className="space-y-2.5">
        <div className="grid grid-cols-2 gap-2.5 xl:grid-cols-4">
          <PipelineCard
            step="01"
            icon={BookOpen}
            title="剧本"
            metric={`${pipeline.chapterCount} 章`}
            metricSuffix={pipeline.totalWordCount > 0 ? formatWordCount(pipeline.totalWordCount) : '待写入'}
            detail={`${pipeline.sceneCount} 场景 · ${pipeline.scriptAnalyzed ? '全本已解析' : '尚未全本解析'}`}
            progress={pipeline.chapterCount === 0 ? 0 : pipeline.scriptAnalyzed ? 100 : 55}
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
            highlighted={overview.workflowStage === 'ASSETS'}
            onClick={() => { assetSectionRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' }) }}
          />
          <PipelineCard
            step="03"
            icon={Film}
            title="分镜编排"
            metric={`${pipeline.shotCount} 镜`}
            metricSuffix={pipeline.totalDurationSeconds > 0 ? formatDuration(pipeline.totalDurationSeconds) : '未排镜'}
            detail={`${pipeline.shotWithImageCount} 已配图 · ${pipeline.shotReadyCount} 就绪/完成`}
            progress={pipeline.shotCount > 0 ? Math.round((Math.max(pipeline.shotWithImageCount, pipeline.shotReadyCount) / pipeline.shotCount) * 100) : 0}
            highlighted={overview.workflowStage === 'STORYBOARD'}
            onClick={() => { void onNavigateStage?.('STORYBOARD') }}
          />
          <PipelineCard
            step="04"
            icon={Video}
            title="视频成片"
            metric={`${pipeline.shotWithVideoCount}/${pipeline.shotCount}`}
            metricSuffix="已出视频"
            detail={pipeline.shotCount > 0
              ? `成片率 ${Math.round((pipeline.shotWithVideoCount / pipeline.shotCount) * 100)}%`
              : '完成分镜编排后生成视频'}
            progress={pipeline.shotCount > 0 ? Math.round((pipeline.shotWithVideoCount / pipeline.shotCount) * 100) : 0}
            highlighted={overview.workflowStage === 'GENERATION' || overview.workflowStage === 'EXPORT'}
            onClick={() => { void onNavigateStage?.('GENERATION') }}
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
                  disabled={busy || actionBusy}
                  onClick={() => handleNextAction(nextStep.secondaryAction!)}
                >
                  {nextStep.secondaryLabel}
                </Button>
              )}
              <Button
                size="sm"
                disabled={busy || actionBusy}
                onClick={() => handleNextAction(nextStep.primaryAction)}
              >
                <span>{nextStep.primaryLabel}</span>
                <ArrowRight size={13} />
              </Button>
            </div>
          </div>
        )}
      </section>

      {/* 3. 主内容双栏：左（全剧视觉资产墙 + 章节制片进度表），右（待办动态 + 全本剧本解析） */}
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
                    ? '导入章节后系统会自动提取角色、场景与道具，也可以进入剧本手动创建。'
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

          {/* 3B. 章节制片进度表 */}
          <section aria-label="章节制片进度" className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
            <header className="flex flex-wrap items-center justify-between gap-2.5">
              <div className="flex items-center gap-2">
                <h2 className="text-sm font-semibold text-zinc-100">章节制片进度</h2>
                <span className="rounded-md bg-white/[0.06] px-2 py-0.5 text-[11px] tabular-nums text-zinc-400">
                  {chapters.length} 章
                </span>
              </div>

              <div className="flex flex-wrap items-center gap-1.5">
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={busy || actionBusy}
                  onClick={() => importInputRef.current?.click()}
                >
                  <FileText size={13} />
                  <span>导入剧本</span>
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={busy || actionBusy}
                  onClick={() => setShowAiChapter((v) => !v)}
                >
                  <WandSparkles size={13} />
                  <span>AI 创作章节</span>
                </Button>
                <Button
                  size="sm"
                  disabled={busy || actionBusy}
                  onClick={() => onOpenNewChapter?.()}
                >
                  <Plus size={13} />
                  <span>新增章节</span>
                </Button>
              </div>
            </header>

            {showAiChapter && (
              <div className="space-y-2.5 rounded-xl border border-white/[0.1] bg-[#16161b] p-3.5">
                <label htmlFor="overview-ai-chapter" className="block text-xs font-medium text-zinc-200">
                  AI 创作新章节指令
                </label>
                <Textarea
                  id="overview-ai-chapter"
                  rows={3}
                  maxLength={12000}
                  value={chapterPrompt}
                  onChange={(event) => setChapterPrompt(event.target.value)}
                  placeholder="描述本章剧情目标、核心冲突、出场角色与氛围，AI 将先生成章节提案供你预览审批…"
                />
                <div className="flex flex-wrap items-center gap-2">
                  <Button
                    size="sm"
                    disabled={busy || actionBusy || !chapterPrompt.trim()}
                    onClick={() => { void startAiChapter() }}
                  >
                    <WandSparkles size={13} />
                    <span>生成章节提案</span>
                  </Button>
                  <Button variant="ghost" size="sm" onClick={() => setShowAiChapter(false)}>
                    收起
                  </Button>
                </div>
              </div>
            )}

            {chapters.length > 0 ? (
              <ul className="space-y-2">
                {chapters.map((chapter) => (
                  <ChapterProgressRow
                    key={chapter.id}
                    chapter={chapter}
                    busy={busy || actionBusy}
                    onOpenScript={() => { void onNavigateChapter?.(chapter.id) }}
                    onOpenStoryboard={() => { void onNavigateStage?.('STORYBOARD', `?chapter=${chapter.id}`) }}
                    onGenerateStoryboard={() => { void startChapterStoryboard(chapter) }}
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

            {pipeline.unassignedShotCount > 0 && (
              <div className="flex items-center justify-between rounded-xl border border-white/[0.07] bg-[#151519] px-3 py-2 text-xs text-zinc-400">
                <span>另有 {pipeline.unassignedShotCount} 个未归属具体章节的独立镜头</span>
                <button
                  type="button"
                  onClick={() => { void onNavigateStage?.('STORYBOARD', '?chapter=unassigned') }}
                  className="inline-flex cursor-pointer items-center gap-1 text-zinc-200 hover:text-white"
                >
                  <span>前往查看</span>
                  <ChevronRight size={13} />
                </button>
              </div>
            )}
          </section>
        </div>

        {/* 右栏：待办与任务 + 全本剧本解析 */}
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
                  <p className="text-[11px] text-zinc-500">可随时召唤项目管理助手协作写章、拆镜或生图。</p>
                </div>
                <Button variant="secondary" size="sm" onClick={() => openCreativeTask(undefined, projectId)}>
                  打开助手
                </Button>
              </div>
            )}
          </section>

          {/* 3D. 全本剧本解析报告 */}
          <section aria-label="全本剧本解析" className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
            <header className="flex flex-wrap items-center justify-between gap-2">
              <div className="space-y-0.5">
                <h2 className="inline-flex items-center gap-1.5 text-sm font-semibold text-zinc-100">
                  <Sparkles size={14} className="text-zinc-400" />
                  <span>全本剧本解析</span>
                </h2>
                {scriptAnalysis?.report?.finishedAt && Number.isFinite(Date.parse(scriptAnalysis.report.finishedAt)) && (
                  <time className="block text-[10px] text-zinc-500">
                    最近解析于 {new Date(scriptAnalysis.report.finishedAt).toLocaleString(locale, { dateStyle: 'short', timeStyle: 'short' })}
                  </time>
                )}
              </div>

              <div className="flex items-center gap-1.5">
                {scriptAnalysis?.report?.markdown && (
                  <Button variant="ghost" size="sm" onClick={() => setAnalysisModalOpen(true)} className="h-7 px-2 text-xs">
                    <Expand size={12} />
                    <span>展开全文</span>
                  </Button>
                )}
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={busy || actionBusy || isParsing || !pipeline.hasScript}
                  onClick={() => { void startParseScript() }}
                >
                  {isParsing ? <LoaderCircle size={12} className="animate-spin" /> : <WandSparkles size={12} />}
                  <span>{isParsing ? '解析中…' : scriptAnalysis?.report ? '重新解析' : '解析剧本'}</span>
                </Button>
              </div>
            </header>

            {isParsing && scriptAnalysis?.latestRun && (
              <div className="flex items-center justify-between gap-2 rounded-xl border border-white/[0.1] bg-[#16161c] px-3 py-2 text-xs text-zinc-300">
                <span className="inline-flex items-center gap-2">
                  <LoaderCircle size={13} className="animate-spin text-zinc-200" />
                  <span>AI 正在阅读章节并生成全本解析报告…</span>
                </span>
                <button
                  type="button"
                  onClick={() => openCreativeTask(scriptAnalysis.latestRun!.runId, projectId)}
                  className="cursor-pointer text-[11px] font-medium text-white underline-offset-2 hover:underline"
                >
                  查看进度
                </button>
              </div>
            )}

            {scriptAnalysis?.latestRun?.status === 'FAILED' && (
              <div className="rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-[11px] text-red-300">
                上次解析失败：{scriptAnalysis.latestRun.errorMessage || '请重试或查看任务详情'}
              </div>
            )}

            {scriptAnalysis?.report?.markdown ? (
              <div className="relative max-h-[280px] overflow-hidden rounded-xl border border-white/[0.07] bg-[#141418] p-3.5">
                <AssistantMarkdown text={scriptAnalysis.report.markdown} />
                <div className="pointer-events-none absolute inset-x-0 bottom-0 h-14 bg-gradient-to-t from-[#141418] via-[#141418]/80 to-transparent" />
                <button
                  type="button"
                  onClick={() => setAnalysisModalOpen(true)}
                  className="absolute bottom-2.5 right-3 cursor-pointer rounded-lg border border-white/[0.14] bg-[#1c1c22] px-2.5 py-1 text-[11px] font-medium text-zinc-100 shadow hover:border-white/30 hover:bg-[#24242c]"
                >
                  阅读完整报告
                </button>
              </div>
            ) : !isParsing ? (
              <div className="space-y-2 rounded-xl border border-dashed border-white/[0.1] bg-[#141418] p-4">
                <p className="text-xs leading-relaxed text-zinc-400">
                  {pipeline.hasScript
                    ? '运行全本解析后，AI 会沉淀故事主线、核心人物关系、视觉场景重点与漫剧改编建议，常驻在此处方便随时查阅。'
                    : '导入或创建第一章剧本后，即可使用 AI 生成全本结构解析报告。'}
                </p>
              </div>
            ) : null}
          </section>
        </div>
      </div>

      {/* 4. 底部：最近产出画廊（精简视觉化卡片，替代调试日志风格卡片） */}
      <section aria-label="最近产出画廊" className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
        <header className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <h2 className="text-sm font-semibold text-zinc-100">最近产出</h2>
            <span className="rounded-md bg-white/[0.06] px-2 py-0.5 text-[11px] tabular-nums text-zinc-400">
              {recentOutputs.length} 项
            </span>
          </div>
          <Button
            variant="ghost"
            size="sm"
            onClick={() => openCreativeTask(undefined, projectId)}
            className="h-7 px-2 text-xs text-zinc-400 hover:text-zinc-100"
          >
            <span>查看全部生成日志</span>
            <ChevronRight size={13} />
          </Button>
        </header>

        {recentOutputs.length > 0 ? (
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-4">
            {recentOutputs.map((output) => {
              const videoUrl = output.video ? resolveMediaUrl(output.previewUrl) : ''
              return (
                <article
                  key={output.jobId}
                  className="group flex flex-col overflow-hidden rounded-xl border border-white/[0.08] bg-[#151519] transition-colors hover:border-white/[0.2]"
                >
                  <button
                    type="button"
                    onClick={() => setPreviewOutput(output)}
                    className="relative aspect-[16/10] w-full cursor-pointer overflow-hidden bg-black text-left"
                  >
                    {output.video && videoUrl ? (
                      <>
                        <video
                          muted
                          playsInline
                          preload="metadata"
                          src={videoUrl}
                          className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]"
                        />
                        <span className="absolute inset-0 flex items-center justify-center bg-black/25 transition-colors group-hover:bg-black/10">
                          <span className="inline-flex h-9 w-9 items-center justify-center rounded-full border border-white/25 bg-black/70 text-white backdrop-blur-xs">
                            <Play size={14} className="ml-0.5 fill-current" />
                          </span>
                        </span>
                      </>
                    ) : (
                      <MediaImage
                        src={output.previewUrl}
                        alt={output.title}
                        fallback={
                          <div className="flex h-full w-full items-center justify-center text-zinc-600">
                            <ImageIcon size={20} />
                          </div>
                        }
                        className={cn(
                          'absolute inset-0 h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.04]',
                          output.assetKind === 'CHARACTER' && 'object-top',
                        )}
                      />
                    )}

                    <span className="absolute left-2 top-2 rounded-md bg-black/75 px-1.5 py-0.5 text-[10px] font-medium text-zinc-100 backdrop-blur-xs">
                      {outputKindLabel(output.outputKind, output.assetKind)}
                    </span>

                    {output.adopted && (
                      <span className="absolute right-2 top-2 inline-flex items-center gap-0.5 rounded-md bg-emerald-500/85 px-1.5 py-0.5 text-[10px] font-medium text-zinc-950">
                        <CheckCircle2 size={10} />
                        已采用
                      </span>
                    )}
                  </button>

                  <div className="flex items-center justify-between gap-2 px-3 py-2">
                    <div className="min-w-0">
                      <strong title={output.title} className="block truncate text-xs font-medium text-zinc-100">
                        {output.title}
                      </strong>
                      <small className="block truncate text-[10px] text-zinc-500">
                        {output.subtitle || (output.createdAt && Number.isFinite(Date.parse(output.createdAt))
                          ? new Date(output.createdAt).toLocaleString(locale, { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' })
                          : '已保存产物')}
                      </small>
                    </div>

                    <div className="flex shrink-0 items-center gap-0.5">
                      <Button
                        variant="ghost"
                        size="icon"
                        aria-label={`下载 ${output.title}`}
                        title="下载"
                        disabled={downloadingJobId === output.jobId}
                        onClick={() => { void downloadOutput(output) }}
                        className="h-7 w-7 text-zinc-400 hover:text-zinc-100"
                      >
                        {downloadingJobId === output.jobId
                          ? <LoaderCircle size={13} className="animate-spin" />
                          : <Download size={13} />}
                      </Button>
                      {(output.shotId != null || (output.chapterId != null && output.assetId != null)) && (
                        <Button
                          variant="ghost"
                          size="icon"
                          aria-label={`定位 ${output.title}`}
                          title="直达所属位置"
                          onClick={() => jumpToOutputSource(output)}
                          className="h-7 w-7 text-zinc-400 hover:text-zinc-100"
                        >
                          <ArrowRight size={13} />
                        </Button>
                      )}
                    </div>
                  </div>
                </article>
              )
            })}
          </div>
        ) : (
          <p className="rounded-xl border border-dashed border-white/[0.08] py-8 text-center text-xs text-zinc-500">
            暂无生成作品。在剧本中生成角色/场景定妆图，或在分镜中生成镜头图与视频后，会汇集在这里展示。
          </p>
        )}
      </section>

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

      {/* 全本剧本解析报告弹窗 */}
      <Dialog open={analysisModalOpen} onOpenChange={setAnalysisModalOpen}>
        <DialogContent closeLabel="关闭解析报告" className="flex max-h-[86dvh] max-w-3xl flex-col gap-0 overflow-hidden p-0">
          <DialogHeader className="shrink-0 border-b border-white/[0.08] px-5 py-3.5 pr-12">
            <DialogTitle className="text-base">全本剧本解析报告 · {project.name}</DialogTitle>
          </DialogHeader>
          <div className="min-h-0 flex-1 overflow-y-auto p-5">
            {scriptAnalysis?.report?.markdown && (
              <AssistantMarkdown text={scriptAnalysis.report.markdown} />
            )}
          </div>
          <DialogFooter className="shrink-0 border-t border-white/[0.08] bg-[#101013] px-5 py-3">
            <Button variant="secondary" size="sm" onClick={() => setAnalysisModalOpen(false)}>
              关闭
            </Button>
            <Button
              size="sm"
              disabled={busy || actionBusy || isParsing || !pipeline.hasScript}
              onClick={() => {
                setAnalysisModalOpen(false)
                void startParseScript()
              }}
            >
              <WandSparkles size={13} />
              <span>重新解析</span>
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 最近产出大图/视频预览弹窗 */}
      <Dialog open={Boolean(previewOutput)} onOpenChange={(open) => { if (!open) setPreviewOutput(null) }}>
        {previewOutput && (
          <DialogContent closeLabel="关闭媒体预览" className="max-w-3xl p-5">
            <DialogHeader>
              <div className="flex flex-wrap items-center gap-2">
                <Badge variant="secondary" className="text-[10px]">
                  {outputKindLabel(previewOutput.outputKind, previewOutput.assetKind)}
                </Badge>
                <DialogTitle className="text-sm font-semibold text-zinc-100">
                  {previewOutput.title}
                  {previewOutput.subtitle ? ` · ${previewOutput.subtitle}` : ''}
                </DialogTitle>
              </div>
            </DialogHeader>

            <div className="overflow-hidden rounded-xl border border-white/[0.08] bg-black">
              {previewOutput.video ? (
                <video
                  controls
                  autoPlay
                  playsInline
                  src={resolveMediaUrl(previewOutput.previewUrl)}
                  className="max-h-[68vh] w-full bg-black object-contain"
                />
              ) : (
                <MediaImage
                  src={previewOutput.previewUrl}
                  alt={previewOutput.title}
                  showErrorText
                  className="max-h-[68vh] w-full object-contain"
                />
              )}
            </div>

            <DialogFooter>
              <Button
                variant="secondary"
                size="sm"
                disabled={downloadingJobId === previewOutput.jobId}
                onClick={() => { void downloadOutput(previewOutput) }}
              >
                <Download size={13} />
                <span>{downloadingJobId === previewOutput.jobId ? '准备下载…' : previewOutput.video ? '下载视频' : '下载图片'}</span>
              </Button>
              {(previewOutput.shotId != null || (previewOutput.chapterId != null && previewOutput.assetId != null)) && (
                <Button size="sm" onClick={() => jumpToOutputSource(previewOutput)}>
                  <span>直达所属位置</span>
                  <ArrowRight size={13} />
                </Button>
              )}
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
  busy,
  onOpenScript,
  onOpenStoryboard,
  onGenerateStoryboard,
}: {
  chapter: ProjectChapterProgress
  busy: boolean
  onOpenScript: () => void
  onOpenStoryboard: () => void
  onGenerateStoryboard: () => void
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
          <span>{chapter.sceneCount} 场景</span>
          <span className={chapter.assetCount > 0 && chapter.assetReadyCount === chapter.assetCount ? 'text-emerald-400/90' : undefined}>
            资产 {chapter.assetReadyCount}/{chapter.assetCount}
          </span>
          <span className={chapter.shotCount > 0 ? 'text-zinc-300' : undefined}>
            分镜 {chapter.shotCount}{chapter.durationSeconds > 0 ? ` (${formatDuration(chapter.durationSeconds)})` : ''}
          </span>
          {chapter.shotCount > 0 && (
            <span className={chapter.shotWithVideoCount === chapter.shotCount ? 'text-emerald-400/90' : undefined}>
              视频 {chapter.shotWithVideoCount}/{chapter.shotCount}
            </span>
          )}
        </div>
      </div>

      <div className="flex shrink-0 items-center gap-1.5">
        <Button variant="secondary" size="sm" onClick={onOpenScript} className="h-7 px-2.5 text-[11px]">
          <BookOpen size={12} />
          <span>剧本</span>
        </Button>
        {chapter.shotCount > 0 ? (
          <Button variant="outline" size="sm" onClick={onOpenStoryboard} className="h-7 px-2.5 text-[11px]">
            <Film size={12} />
            <span>分镜</span>
          </Button>
        ) : (
          <Button
            variant="outline"
            size="sm"
            disabled={busy}
            onClick={onGenerateStoryboard}
            className="h-7 px-2.5 text-[11px]"
          >
            <WandSparkles size={12} />
            <span>生成分镜</span>
          </Button>
        )}
      </div>
    </li>
  )
}
