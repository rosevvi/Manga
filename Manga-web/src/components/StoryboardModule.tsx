import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import {
  ArrowDown,
  ArrowUp,
  ChevronLeft,
  ChevronRight,
  Clapperboard,
  Clock,
  FileText,
  Film,
  LoaderCircle,
  Pencil,
  Plus,
  Save,
  Trash2,
  WandSparkles,
  X,
} from 'lucide-react'
import {
  createStoryboardShot,
  deleteStoryboardShot,
  getProjectWorkspace,
  getStoryboardShots,
  reorderStoryboardShots,
  updateStoryboardShot,
} from '@/api/projectApi'
import { listChapterAssets } from '@/api/projectAssetApi'
import { createManualRun, listProjectCreativeRuns } from '@/api/creativeRunApi'
import { getErrorCode, getErrorMessage } from '@/lib/errors'
import { PROMPT_DRAFT_FIELD, PROMPT_LANGUAGE, type PromptLanguage } from '@/api/promptDraftApi'
import { PROJECT_LIMITS, STORYBOARD_SHOT_STATUS } from '@/constants/project'
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '@/constants/creative'
import { DEFAULT_VIDEO_SETTINGS, VIDEO_GENERATION_MODE, VIDEO_MEDIA_LIMITS, VIDEO_PROMPT_MAX_SECONDS, VIDEO_SECONDS_RANGE } from '@/constants/generation'
import { queryClient, queryKeys } from '@/lib/queryClient'
import { toast } from '@/stores/toastStore'
import { CREATIVE_PROJECT_CHANGED } from './creativeProjectEvents'
import { OPEN_CREATIVE_TASK, openCreativeTask } from './creativeTaskEvents'
import {
  extractActiveChapterStoryboardRuns,
  findCompletedStoryboardRunIds,
  mergeChapterStoryboardRuns,
  pruneObservedOptimisticRuns,
  storyboardRunDisplay,
  type ChapterStoryboardRun,
} from './storyboardChapterRuns'
import useUnsavedChanges, { useConfirmCreativeNavigation } from './useUnsavedChanges'
import { useWorkspaceConfirm } from './WorkspaceConfirmDialog'
import { pushWorkspaceHistory, replaceWorkspaceHistory } from './workspaceHistory'
import StoryboardDirectory from './StoryboardDirectory'
import StoryboardAssetImage from './StoryboardAssetImage'
import StoryboardChapterAssets from './StoryboardChapterAssets'
import StoryboardMediaPreview, { StoryboardVideoThumbnail } from './StoryboardMediaPreview'
import SceneDirectingWorkbench from './directing/SceneDirectingWorkbench'
import ProjectStudioHeader from './ProjectStudioHeader'
import PromptDraftControl, { type BilingualDisplayState } from './PromptDraftControl'
import ModularVisualPromptEditor from './ModularVisualPromptEditor'
import { MentionTextarea } from './MentionTextarea'
import { renderHighlightedMentions } from './mentionHighlight'
import WorkspaceSelect from './WorkspaceSelect'
import {
  EMPTY_VIDEO_MEDIA_SELECTION,
  type VideoMediaItem,
  type VideoMediaSelection,
} from './videoMediaReferences'
import {
  buildVideoMentionOptions,
  buildVideoReferenceHints,
  findRecommendedUnattachedAssets,
  parseStagingBlocks,
  recommendVideoDuration,
  type VideoDurationRecommendation,
  type VideoMentionOption,
} from './videoPromptHelpers'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'

interface ShotFormState {
  chapterId: number | null
  title: string
  sceneName: string
  shotType: string
  cameraMovement: string
  durationSeconds: number
  content: string
  dialogue: string
  soundEffect: string
  imageUrl: string
  notes: string
  videoPrompt: string | null
  videoPromptZh: string | null
  status: string
}

const EMPTY_SHOT: ShotFormState = Object.freeze({
  chapterId: null,
  title: '',
  sceneName: '',
  shotType: '',
  cameraMovement: '',
  durationSeconds: 5,
  content: '',
  dialogue: '',
  soundEffect: '',
  imageUrl: '',
  notes: '',
  videoPrompt: null,
  videoPromptZh: null,
  status: STORYBOARD_SHOT_STATUS.DRAFT,
})

const SHOT_STATUS_LABELS: Record<string, string> = {
  [STORYBOARD_SHOT_STATUS.DRAFT]: '草稿',
  [STORYBOARD_SHOT_STATUS.READY]: '就绪',
  [STORYBOARD_SHOT_STATUS.COMPLETED]: '已完成',
}

const SHOT_TEXT_FIELDS = [
  ['notes', '导演演出方案', PROJECT_LIMITS.shotNotes, Clapperboard, PROMPT_DRAFT_FIELD.SHOT_STAGING],
  ['videoPrompt', '视频提示词', PROJECT_LIMITS.shotVideoPrompt, FileText, PROMPT_DRAFT_FIELD.VIDEO_PROMPT],
] as const

const SHOT_METADATA_FIELDS = [
  ['sceneName', '场景', PROJECT_LIMITS.shotSceneName],
  ['shotType', '景别', PROJECT_LIMITS.shotType],
  ['cameraMovement', '运镜', PROJECT_LIMITS.shotCameraMovement],
] as const

const ALL = 'all'
const UNASSIGNED = 'unassigned'
const UNNAMED_SCENE = '未命名场景'
const ACTIVE_STORYBOARD_RUN_POLL_MS = 3000
const WAITING_STORYBOARD_RUN_POLL_MS = 6000
const IDLE_STORYBOARD_RUN_POLL_MS = 8000
const STORYBOARD_SIDE_PANEL = { VIDEO: 'video', ASSETS: 'assets' } as const
const STORYBOARD_SIDE_TABS = [
  [STORYBOARD_SIDE_PANEL.VIDEO, '视频'],
  [STORYBOARD_SIDE_PANEL.ASSETS, '资产'],
] as const

const chapterOf = (shot: any) => (shot.chapterId ? String(shot.chapterId) : UNASSIGNED)
const sceneOf = (shot: any) => shot.sceneName || UNNAMED_SCENE
const shotVideoPrompt = (shot: any) => shot?.videoPrompt ?? (shot?.content?.trim() || shot?.title?.trim() || '')

function shotForm(shot: any): ShotFormState {
  return Object.fromEntries(
    Object.keys(EMPTY_SHOT).map((field) => [field, shot?.[field] ?? (EMPTY_SHOT as any)[field]]),
  ) as ShotFormState
}

function restoredSelection() {
  const query = new URLSearchParams(window.location.search)
  return { chapter: query.get('chapter') || ALL, scene: query.get('scene') || '', shot: query.get('shot') || '' }
}

interface StoryboardModuleProps {
  accessToken: string
  projectId: number | string
  stage: string
  onBackToProjects?: () => void
  onNavigateStage?: (stage: string) => void | boolean | Promise<boolean>
}

/** 分镜工作台：对标参考图纯黑影视工作台四区布局（左目录 / 中详情 / 右视频资产 / 底镜头胶片条）。 */
export default function StoryboardModule({
  accessToken,
  projectId,
  stage,
  onBackToProjects,
  onNavigateStage,
}: StoryboardModuleProps) {
  const { t } = useTranslation()
  const confirm = useWorkspaceConfirm()
  const confirmCreativeNavigation = useConfirmCreativeNavigation()
  const initialWorkspace = projectId
    ? queryClient.getQueryData<any>(queryKeys.projects.workspace(projectId))
    : undefined
  const initialShots = projectId
    ? queryClient.getQueryData<any[]>(queryKeys.projects.storyboards(projectId))
    : undefined
  const initialManualRuns = projectId
    ? queryClient.getQueryData<any>(queryKeys.projects.manualRuns(projectId))
    : undefined
  const initialActiveRuns = initialManualRuns ? extractActiveChapterStoryboardRuns(initialManualRuns) : {}

  const [project, setProject] = useState<any>(() => initialWorkspace?.project ?? null)
  const [shots, setShots] = useState<any[]>(() => initialShots ?? [])
  const [chapters, setChapters] = useState<any[]>(() => initialWorkspace?.script?.chapters ?? [])
  const [selection, setSelection] = useState(restoredSelection)
  const [form, setForm] = useState<ShotFormState>(EMPTY_SHOT)
  const [baseline, setBaseline] = useState(JSON.stringify(EMPTY_SHOT))
  const [creating, setCreating] = useState(false)
  const [editingShotId, setEditingShotId] = useState<number | null>(null)
  const [saving, setSaving] = useState(false)
  const [loading, setLoading] = useState(() => Boolean(projectId && (!initialWorkspace || !initialShots)))
  const [error, setError] = useState('')
  const [mobileView, setMobileView] = useState<'directory' | 'content' | 'media'>(
    () => (stage === 'GENERATION' ? 'media' : 'content'),
  )
  const [sidePanel, setSidePanel] = useState<'video' | 'assets'>(STORYBOARD_SIDE_PANEL.VIDEO)
  const [workbenchMode, setWorkbenchMode] = useState<'directing' | 'classic'>('directing')
  const [railStatus, setRailStatus] = useState<string>(ALL)
  const [videoSettings, setVideoSettings] = useState<{ seconds: number; aspectRatio: string }>(DEFAULT_VIDEO_SETTINGS)
  const [videoMedia, setVideoMedia] = useState<VideoMediaSelection>(EMPTY_VIDEO_MEDIA_SELECTION)
  const [videoPromptState, setVideoPromptState] = useState<BilingualDisplayState>({
    lang: PROMPT_LANGUAGE.EN,
    value: '',
    translating: false,
  })
  const [maxImages, setMaxImages] = useState<number>(VIDEO_MEDIA_LIMITS.standardMaxImages)
  const [videoPanelExpandSignal, setVideoPanelExpandSignal] = useState(0)
  const [chapterAssets, setChapterAssets] = useState<any[]>([])
  const [serverChapterRuns, setServerChapterRuns] = useState<Record<string, ChapterStoryboardRun>>(() => initialActiveRuns)
  const [optimisticChapterRuns, setOptimisticChapterRuns] = useState<Record<string, ChapterStoryboardRun>>({})
  const [revealChapterSignal, setRevealChapterSignal] = useState<{ chapterId: string; version: number } | null>(null)

  const filmstrip = useRef<HTMLDivElement>(null)
  const shotDetails = useRef<HTMLFormElement>(null)
  const mediaPreview = useRef<HTMLElement>(null)
  const readVersion = useRef(0)
  const editContext = useRef(0)
  const current = useRef(false)
  const shotsRef = useRef(shots)
  shotsRef.current = shots
  const videoMediaRef = useRef(videoMedia)
  videoMediaRef.current = videoMedia
  const chapterAssetsRef = useRef(chapterAssets)
  chapterAssetsRef.current = chapterAssets
  const maxImagesRef = useRef(maxImages)
  maxImagesRef.current = maxImages
  const previousActiveRunsRef = useRef<Record<string, ChapterStoryboardRun>>(initialActiveRuns)
  const optimisticRunsRef = useRef<Record<string, ChapterStoryboardRun>>({})
  const pollChapterRunsRef = useRef<(() => void) | null>(null)
  const loadRef = useRef<((force?: boolean) => Promise<void>) | null>(null)
  const dirty = JSON.stringify(form) !== baseline

  optimisticRunsRef.current = optimisticChapterRuns
  const activeChapterRuns = useMemo(
    () => mergeChapterStoryboardRuns(serverChapterRuns, optimisticChapterRuns),
    [serverChapterRuns, optimisticChapterRuns],
  )

  useUnsavedChanges(dirty)
  current.current = dirty

  const chapterGroups = useMemo(() => {
    const groups = new Map<string, { id: string; title: string; shots: any[] }>(
      chapters.map(({ id, title }) => [String(id), { id: String(id), title, shots: [] }]),
    )
    for (const shot of shots) {
      const key = chapterOf(shot)
      if (!groups.has(key)) {
        groups.set(key, { id: key, title: key === UNASSIGNED ? '未归属章节' : '未知章节', shots: [] })
      }
      groups.get(key)!.shots.push(shot)
    }
    return [...groups.values()]
  }, [chapters, shots])

  const visibleShots = useMemo(
    () => shots.filter((shot) => (selection.chapter === ALL || chapterOf(shot) === selection.chapter)
      && (!selection.scene || sceneOf(shot) === selection.scene)),
    [shots, selection.chapter, selection.scene],
  )

  const railShots = useMemo(
    () => (railStatus === ALL ? visibleShots : visibleShots.filter((shot) => shot.status === railStatus)),
    [visibleShots, railStatus],
  )

  const selectedShot = !creating
    ? visibleShots.find((shot) => String(shot.id) === selection.shot) || visibleShots[0]
    : null
  const editing = creating || (selectedShot != null && editingShotId === selectedShot.id)
  const chapterId = selection.chapter === ALL
    ? selectedShot?.chapterId
    : /^\d+$/.test(selection.chapter) ? Number(selection.chapter) : null
  const assetChapterId = editing ? form.chapterId : chapterId
  const promptSource = editing ? form : selectedShot
  const promptScope = `${projectId}:${selectedShot?.id ?? 'new'}:${promptSource?.chapterId ?? UNASSIGNED}`
  useEffect(() => {
    if (!promptSource) {
      setVideoPromptState({ lang: PROMPT_LANGUAGE.EN, value: '', translating: false })
    }
  }, [promptSource])
  const activeVideoPrompt = useMemo(() => {
    if (!selectedShot) return ''
    if (videoPromptState.lang === PROMPT_LANGUAGE.ZH) {
      const resolvedZh = (!editing ? videoPromptState.value : (selectedShot.videoPromptZh ?? '')).trim()
      if (resolvedZh) return resolvedZh
      const savedZh = (selectedShot.videoPromptZh ?? '').trim()
      if (savedZh) return savedZh
      if (!selectedShot.videoPrompt?.trim()) {
        return selectedShot.content?.trim() || selectedShot.title?.trim() || ''
      }
      return ''
    }
    return shotVideoPrompt(selectedShot)
  }, [selectedShot, editing, videoPromptState.lang, videoPromptState.value])
  const videoReferenceHints = useMemo(() => buildVideoReferenceHints(videoMedia), [videoMedia])
  const promptTarget = promptSource ? {
    chapterId: promptSource.chapterId ?? null,
    shotId: selectedShot?.id,
    shot: {
      title: promptSource.title ?? '',
      sceneName: promptSource.sceneName ?? '',
      shotType: promptSource.shotType ?? '',
      cameraMovement: promptSource.cameraMovement ?? '',
      durationSeconds: Number(promptSource.durationSeconds ?? 0),
      content: promptSource.content ?? '',
      dialogue: promptSource.dialogue ?? '',
      soundEffect: promptSource.soundEffect ?? '',
      notes: promptSource.notes ?? '',
      videoPrompt: promptSource.videoPrompt ?? undefined,
    },
  } : null

  const recommendedDuration = useMemo(
    () => recommendVideoDuration({
      dialogue: promptSource?.dialogue,
      durationSeconds: promptSource?.durationSeconds,
      content: promptSource?.content,
    }),
    [promptSource?.dialogue, promptSource?.durationSeconds, promptSource?.content],
  )

  const shotImageItem = useMemo<VideoMediaItem | null>(() => {
    const rawUrl = selectedShot?.imageUrl?.trim()
    if (!rawUrl) return null
    const preview = selectedShot?.imagePreviewUrl?.trim() || rawUrl
    return {
      value: rawUrl,
      previewUrl: preview,
      label: selectedShot?.title ? `当前镜头 · ${selectedShot.title}` : '当前镜头图',
    }
  }, [selectedShot?.imageUrl, selectedShot?.imagePreviewUrl, selectedShot?.title])

  const shotImageItemRef = useRef(shotImageItem)
  shotImageItemRef.current = shotImageItem

  const videoMentionOptions = useMemo(
    () => buildVideoMentionOptions(videoMedia, chapterAssets, shotImageItem),
    [videoMedia, chapterAssets, shotImageItem],
  )

  /** 导演演出方案生成后，自动将识别到的推荐章节资产参考图挂载到右侧视频面板。 */
  const autoAttachStagingAssets = useCallback((stagingText: string) => {
    const currentMedia = videoMediaRef.current
    // 若用户已在首尾帧模式明确指定了首/尾帧，则保留其设置不覆盖，仍可手动点选下方芯片
    if (
      currentMedia.mode === VIDEO_GENERATION_MODE.KEYFRAME
      && (currentMedia.firstFrame || currentMedia.lastFrame)
    ) {
      return
    }
    const capacity = Math.max(0, maxImagesRef.current - currentMedia.referenceImages.length)
    if (capacity <= 0) return
    const freshOptions = buildVideoMentionOptions(
      currentMedia,
      chapterAssetsRef.current,
      shotImageItemRef.current,
    )
    const recommended = findRecommendedUnattachedAssets(stagingText, freshOptions, capacity)
    const existingValues = new Set(currentMedia.referenceImages.map((item) => item.value))
    const toAttach = recommended
      .map((option) => option.mediaItem)
      .filter((item): item is VideoMediaItem => Boolean(item && !existingValues.has(item.value)))
    if (!toAttach.length) return

    setVideoMedia((prev) => {
      const seen = new Set(prev.referenceImages.map((item) => item.value))
      const remaining = Math.max(0, maxImagesRef.current - prev.referenceImages.length)
      const added = toAttach.filter((item) => !seen.has(item.value)).slice(0, remaining)
      if (!added.length) return prev
      return {
        ...prev,
        mode: VIDEO_GENERATION_MODE.REFERENCE,
        referenceImages: [...prev.referenceImages, ...added],
      }
    })
    setSidePanel(STORYBOARD_SIDE_PANEL.VIDEO)
    setVideoPanelExpandSignal((count) => count + 1)
    toast.info(`已自动关联 ${toAttach.length} 张参考图：${toAttach.map((item) => item.label).join('、')}`)
  }, [])

  const handleSelectVideoMention = useCallback(
    (option: VideoMentionOption, lang: PromptLanguage): string | null => {
      if (option.attached) {
        if (videoMedia.mode === VIDEO_GENERATION_MODE.TEXT) {
          if (option.kind === 'FIRST_FRAME' || option.kind === 'LAST_FRAME') {
            setVideoMedia((prev) => ({ ...prev, mode: VIDEO_GENERATION_MODE.KEYFRAME }))
          } else if (option.kind === 'IMAGE' || option.kind === 'AUDIO') {
            setVideoMedia((prev) => ({ ...prev, mode: VIDEO_GENERATION_MODE.REFERENCE }))
          }
        }
        return lang === 'ZH' ? option.tokenZh : option.tokenEn
      }
      if (!option.mediaItem) return null
      const existingIndex = videoMedia.referenceImages.findIndex((item) => item.value === option.mediaItem!.value)
      if (existingIndex >= 0) {
        if (videoMedia.mode !== VIDEO_GENERATION_MODE.REFERENCE) {
          setVideoMedia((prev) => ({ ...prev, mode: VIDEO_GENERATION_MODE.REFERENCE }))
        }
        return lang === 'ZH' ? `@图${existingIndex + 1}` : `@Picture${existingIndex + 1}`
      }
      if (videoMedia.referenceImages.length >= maxImages) {
        toast.warning(`当前模型最多支持 ${maxImages} 张参考图，请先在右侧移除后再关联`)
        return null
      }
      const nextIndex = videoMedia.referenceImages.length + 1
      setVideoMedia((prev) => ({
        ...prev,
        mode: VIDEO_GENERATION_MODE.REFERENCE,
        referenceImages: [...prev.referenceImages, option.mediaItem!],
      }))
      toast.info(`已关联至参考图 <Picture ${nextIndex}>：${option.label}`)
      return lang === 'ZH' ? `@图${nextIndex}` : `@Picture${nextIndex}`
    },
    [videoMedia, maxImages],
  )

  useEffect(() => {
    setMobileView(stage === 'GENERATION' ? 'media' : 'content')
    if (stage === 'GENERATION') setSidePanel(STORYBOARD_SIDE_PANEL.VIDEO)
  }, [stage])

  useEffect(() => {
    const rawDuration = Number(selectedShot?.durationSeconds ?? 0)
    const initialSeconds = Number.isFinite(rawDuration) && rawDuration > 0
      ? Math.max(VIDEO_SECONDS_RANGE.min, Math.min(VIDEO_SECONDS_RANGE.max, Math.round(rawDuration)))
      : DEFAULT_VIDEO_SETTINGS.seconds
    setVideoSettings({ ...DEFAULT_VIDEO_SETTINGS, seconds: initialSeconds })
    setVideoMedia(EMPTY_VIDEO_MEDIA_SELECTION)
  }, [projectId, selectedShot?.id])

  useEffect(() => {
    if (!accessToken || !projectId || !assetChapterId) {
      setChapterAssets([])
      return
    }
    const cached = queryClient.getQueryData<any[]>(queryKeys.projects.chapterAssets(projectId, assetChapterId))
    if (Array.isArray(cached)) {
      setChapterAssets(cached)
      return
    }
    let active = true
    queryClient
      .fetchQuery({
        queryKey: queryKeys.projects.chapterAssets(projectId, assetChapterId),
        queryFn: () => listChapterAssets(accessToken, projectId, assetChapterId),
      })
      .then((items) => {
        if (active) setChapterAssets(Array.isArray(items) ? items : [])
      })
      .catch(() => {
        if (active) setChapterAssets([])
      })
    return () => { active = false }
  }, [accessToken, projectId, assetChapterId])
  useEffect(() => { if (shotDetails.current) shotDetails.current.scrollTop = 0 }, [selectedShot?.id])
  useEffect(() => { if (mediaPreview.current) mediaPreview.current.scrollTop = 0 }, [selectedShot?.id, assetChapterId, sidePanel])

  useEffect(() => {
    const rail = filmstrip.current
    const active = rail?.querySelector<HTMLElement>('[aria-current="true"]')
    if (!rail || !active) return
    const left = active.offsetLeft
    const right = left + active.offsetWidth
    if (left < rail.scrollLeft) rail.scrollLeft = left
    else if (right > rail.scrollLeft + rail.clientWidth) rail.scrollLeft = right - rail.clientWidth
  }, [selectedShot?.id, railShots])

  useEffect(() => {
    const pop = () => {
      editContext.current += 1
      setSelection(restoredSelection())
      setCreating(false)
      setEditingShotId(null)
    }
    window.addEventListener('popstate', pop)
    return () => window.removeEventListener('popstate', pop)
  }, [])

  const load = async (force = false) => {
    const version = ++readVersion.current
    if (!projectId) return
    const hasCached = Boolean(
      queryClient.getQueryData(queryKeys.projects.storyboards(projectId))
      && queryClient.getQueryData(queryKeys.projects.workspace(projectId)),
    )
    if (!hasCached) setLoading(true)
    try {
      const [items, workspace] = await Promise.all([
        queryClient.fetchQuery({
          queryKey: queryKeys.projects.storyboards(projectId),
          queryFn: () => getStoryboardShots(accessToken, projectId, { videoPreview: true }),
          ...(force ? { staleTime: 0 } : {}),
        }),
        queryClient.fetchQuery({
          queryKey: queryKeys.projects.workspace(projectId),
          queryFn: () => getProjectWorkspace(accessToken, projectId),
          ...(force ? { staleTime: 0 } : {}),
        }),
      ])
      if (version !== readVersion.current) return
      setProject(workspace.project)
      setShots(items)
      setChapters(workspace.script?.chapters || [])
      setError('')
    } catch (failure) {
      if (version === readVersion.current) setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      if (version === readVersion.current) setLoading(false)
    }
  }
  loadRef.current = load

  useEffect(() => {
    setCreating(false); setEditingShotId(null)
    setSelection(restoredSelection()); void load(false)
    return () => { readVersion.current += 1; editContext.current += 1 }
  }, [accessToken, projectId])

  useEffect(() => {
    const cachedRunsPage = projectId
      ? queryClient.getQueryData<any>(queryKeys.projects.manualRuns(projectId))
      : undefined
    const seededRuns = cachedRunsPage ? extractActiveChapterStoryboardRuns(cachedRunsPage) : {}
    setServerChapterRuns(seededRuns)
    setOptimisticChapterRuns({})
    previousActiveRunsRef.current = seededRuns
    if (!accessToken || !projectId) {
      pollChapterRunsRef.current = null
      return undefined
    }
    let disposed = false
    let pending = false
    let pollAgain = false
    let timer: number | undefined

    async function poll() {
      window.clearTimeout(timer)
      if (disposed || document.hidden) return
      if (pending) {
        pollAgain = true
        return
      }
      pending = true
      let delay = IDLE_STORYBOARD_RUN_POLL_MS
      try {
        const page = await listProjectCreativeRuns(accessToken, projectId)
        if (disposed) return
        queryClient.setQueryData(queryKeys.projects.manualRuns(projectId), page)
        const nextServer = extractActiveChapterStoryboardRuns(page)
        const nextOptimistic = pruneObservedOptimisticRuns(optimisticRunsRef.current, page)
        const nextCombined = mergeChapterStoryboardRuns(nextServer, nextOptimistic)
        const completedIds = findCompletedStoryboardRunIds(previousActiveRunsRef.current, nextCombined, page)
        previousActiveRunsRef.current = nextCombined
        optimisticRunsRef.current = nextOptimistic
        setServerChapterRuns(nextServer)
        setOptimisticChapterRuns(nextOptimistic)
        if (completedIds.length > 0) {
          void loadRef.current?.(true)
        }
        const liveRuns = Object.values(nextCombined)
        if (liveRuns.some((item) => item.status !== 'WAITING')) {
          delay = ACTIVE_STORYBOARD_RUN_POLL_MS
        } else if (liveRuns.length > 0) {
          delay = WAITING_STORYBOARD_RUN_POLL_MS
        }
      } catch {
        // 保留上次任务快照，等待下次轮询恢复。
      } finally {
        pending = false
        if (!disposed && !document.hidden) {
          if (pollAgain) {
            pollAgain = false
            void poll()
          } else {
            timer = window.setTimeout(() => { void poll() }, delay)
          }
        }
      }
    }

    const handleWake = () => {
      if (!document.hidden) void poll()
    }
    const handleProjectEvent = (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (!detail?.projectId || String(detail.projectId) === String(projectId)) {
        void poll()
      }
    }

    pollChapterRunsRef.current = () => { void poll() }
    void poll()
    document.addEventListener('visibilitychange', handleWake)
    window.addEventListener(OPEN_CREATIVE_TASK, handleProjectEvent)
    window.addEventListener(CREATIVE_PROJECT_CHANGED, handleProjectEvent)
    return () => {
      disposed = true
      window.clearTimeout(timer)
      pollChapterRunsRef.current = null
      document.removeEventListener('visibilitychange', handleWake)
      window.removeEventListener(OPEN_CREATIVE_TASK, handleProjectEvent)
      window.removeEventListener(CREATIVE_PROJECT_CHANGED, handleProjectEvent)
    }
  }, [accessToken, projectId])

  useEffect(() => {
    const refresh = (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (String(detail?.projectId) === String(projectId)) void load(true)
    }
    window.addEventListener(CREATIVE_PROJECT_CHANGED, refresh)
    return () => window.removeEventListener(CREATIVE_PROJECT_CHANGED, refresh)
  }, [accessToken, projectId])

  useEffect(() => {
    if (creating) return
    const next = shotForm(selectedShot)
    setForm(next); setBaseline(JSON.stringify(next))
  }, [selectedShot?.id, creating, editingShotId])

  useEffect(() => {
    if (!selectedShot || creating) return
    const next = shotForm(selectedShot)
    if (!current.current) { setForm(next); setBaseline(JSON.stringify(next)); return }
    const retained = { imageUrl: next.imageUrl }
    setForm((value) => ({ ...value, ...retained }))
    setBaseline((value) => JSON.stringify({ ...JSON.parse(value), ...retained }))
  }, [selectedShot, creating])

  const navigateSelection = async (patch: Partial<typeof selection>, view: 'directory' | 'content' | 'media' = 'content') => {
    if (saving || !(await confirmCreativeNavigation())) return false
    const next = { ...selection, ...patch }
    const query = new URLSearchParams(window.location.search)
    query.delete('media')
    for (const [key, value] of Object.entries(next)) {
      if (value && value !== ALL) query.set(key, value)
      else query.delete(key)
    }
    pushWorkspaceHistory(`${window.location.pathname}${query.size ? `?${query}` : ''}`)
    setSelection(next); setCreating(false); setEditingShotId(null); setMobileView(view)
    return true
  }

  const chooseShot = async (shot: any, chapter = selection.chapter) => {
    const scene = chapter === selection.chapter && sceneOf(shot) === selection.scene ? selection.scene : ''
    if (await navigateSelection({ chapter, scene, shot: String(shot.id) }, mobileView === 'media' ? 'media' : 'content')
      && railStatus !== ALL && shot.status !== railStatus) {
      setRailStatus(ALL)
    }
  }

  const chooseChapter = async (id: string) => {
    if (!(await navigateSelection({ chapter: id, scene: '', shot: '' }, mobileView))) return false
    setRailStatus(ALL)
    return true
  }

  const update = (field: string, value: any) => setForm((previous) => ({ ...previous, [field]: value }))

  const applyDraftPatch = (patch: Partial<ShotFormState>) => {
    if (editing) {
      setForm((currentForm) => ({ ...currentForm, ...patch }))
      return
    }
    if (!selectedShot) return
    const latestShot = shotsRef.current.find((item) => item.id === selectedShot.id) ?? selectedShot
    const base = shotForm(latestShot)
    setBaseline(JSON.stringify(base))
    setForm({ ...base, ...patch })
    setCreating(false)
    setEditingShotId(selectedShot.id)
  }

  const applyAndSaveDraftPatch = async (patch: Partial<ShotFormState>) => {
    if (!selectedShot || saving) return false
    const targetId = selectedShot.id
    const latestShot = shotsRef.current.find((item) => item.id === targetId) ?? selectedShot
    const base = shotForm(latestShot)
    const nextForm: ShotFormState = { ...base, ...patch }
    if (!nextForm.title.trim()) {
      toast.warning('镜头标题不能为空，请先编辑补全标题')
      return false
    }
    setSaving(true)
    setError('')
    const version = editContext.current
    try {
      const payload = { ...nextForm, durationSeconds: Number(nextForm.durationSeconds) }
      const saved = await updateStoryboardShot(accessToken, projectId, targetId, payload)
      if (version !== editContext.current) return false
      const normalized = shotForm(saved)
      setForm(normalized)
      setBaseline(JSON.stringify(normalized))
      setShots((items) => {
        const merged = items.map((item) => (item.id === saved.id ? { ...saved, videoPreview: item.videoPreview } : item))
        queryClient.setQueryData(queryKeys.projects.storyboards(projectId), merged)
        return merged
      })
      toast.success('已替换并保存')
      return true
    } catch (failure) {
      if (version === editContext.current) {
        const message = failure instanceof Error ? failure.message : String(failure)
        setError(message)
        toast.error(message, '保存镜头失败')
      }
      return false
    } finally {
      setSaving(false)
    }
  }

  const create = async () => {
    if (saving || !(await confirmCreativeNavigation())) return
    const next: ShotFormState = {
      ...EMPTY_SHOT,
      chapterId: chapterId ?? null,
      sceneName: selection.scene === UNNAMED_SCENE ? '' : selection.scene,
    }
    setCreating(true); setEditingShotId(null); setForm(next); setBaseline(JSON.stringify(next)); setMobileView('content')
  }

  const toggleEditing = async () => {
    if (saving || (editing && !(await confirmCreativeNavigation()))) return
    const next = shotForm(selectedShot)
    setForm(next); setBaseline(JSON.stringify(next)); setCreating(false)
    setEditingShotId(editing ? null : selectedShot.id)
  }

  const save = async (event: FormEvent) => {
    event.preventDefault()
    if (!editing || saving || !dirty || !form.title.trim()) return
    setSaving(true); setError('')
    const version = editContext.current
    try {
      const payload = { ...form, durationSeconds: Number(form.durationSeconds) }
      const saved = creating
        ? await createStoryboardShot(accessToken, projectId, payload)
        : await updateStoryboardShot(accessToken, projectId, selectedShot.id, payload)
      if (version !== editContext.current) return
      const next = shotForm(saved)
      setForm(next); setBaseline(JSON.stringify(next)); setCreating(false); setEditingShotId(null)
      setShots((items) => (creating
        ? [...items, saved]
        : items.map((item) => (item.id === saved.id ? { ...saved, videoPreview: item.videoPreview } : item))))
      setSelection({ chapter: chapterOf(saved), scene: '', shot: String(saved.id) })
      if (railStatus !== ALL && saved.status !== railStatus) setRailStatus(ALL)
      const query = new URLSearchParams({ chapter: chapterOf(saved), shot: String(saved.id) })
      replaceWorkspaceHistory(`${window.location.pathname}?${query}`)
      await load(true)
    } catch (failure) {
      if (version === editContext.current) {
        const message = failure instanceof Error ? failure.message : String(failure)
        setError(message)
        toast.error(message, '保存镜头失败')
      }
    } finally {
      setSaving(false)
    }
  }

  const remove = async () => {
    if (!selectedShot || !(await confirm({
      title: t('confirm.deleteShotTitle'),
      message: t('confirm.deleteShotMessage', { title: selectedShot.title }),
      confirmLabel: t('common.delete'),
      danger: true,
    }))) return
    setSaving(true)
    try {
      await deleteStoryboardShot(accessToken, projectId, selectedShot.id)
      setForm(EMPTY_SHOT); setBaseline(JSON.stringify(EMPTY_SHOT))
      await load(true)
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, '删除镜头失败')
    } finally {
      setSaving(false)
    }
  }

  const move = async (direction: number) => {
    if (!selectedShot || saving) return
    const index = shots.findIndex((shot) => shot.id === selectedShot.id)
    const target = index + direction
    if (target < 0 || target >= shots.length) return
    const reordered = [...shots]
    ;[reordered[index], reordered[target]] = [reordered[target], reordered[index]]
    setSaving(true)
    try {
      const updatedShots = await reorderStoryboardShots(accessToken, projectId, reordered.map((shot) => shot.id))
      setShots((currentShots) => {
        const previews = new Map(currentShots.map((shot) => [shot.id, shot.videoPreview]))
        const merged = updatedShots.map((shot: any) => ({ ...shot, videoPreview: previews.get(shot.id) }))
        queryClient.setQueryData(queryKeys.projects.storyboards(projectId), merged)
        return merged
      })
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, '调整镜头顺序失败')
    } finally {
      setSaving(false)
    }
  }

  const generateChapter = async () => {
    if (!chapterId || saving) return
    const chapterKey = String(chapterId)
    const activeRun = activeChapterRuns[chapterKey]
    if (activeRun) {
      openCreativeTask(activeRun.runId, projectId)
      return
    }
    if (dirty) return
    setSaving(true)
    try {
      const chapter = chapters.find((item) => String(item.id) === chapterKey)
      const run = await createManualRun(accessToken, {
        requestId: globalThis.crypto.randomUUID(),
        projectId,
        operationType: CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD,
        permissionPolicy: CREATIVE_PERMISSION.PROPOSE_CHANGES,
        target: { resourceType: CREATIVE_RESOURCE.CHAPTER, resourceId: chapterId },
        instruction: `为章节《${chapter?.title || chapterId}》生成分镜并自动保存。`,
      })
      const createdRun: ChapterStoryboardRun = {
        runId: run.runId,
        chapterId: chapterKey,
        status: run.status || 'QUEUED',
      }
      const nextOptimistic = { ...optimisticRunsRef.current, [chapterKey]: createdRun }
      optimisticRunsRef.current = nextOptimistic
      setOptimisticChapterRuns(nextOptimistic)
      previousActiveRunsRef.current = { ...previousActiveRunsRef.current, [chapterKey]: createdRun }
      setRevealChapterSignal({ chapterId: chapterKey, version: Date.now() })
      pollChapterRunsRef.current?.()
      openCreativeTask(run.runId, projectId)
    } catch (failure: unknown) {
      if (getErrorCode(failure) === 'ACTIVE_RUN_CONFLICT') {
        pollChapterRunsRef.current?.()
      }
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message, '生成分镜失败')
    } finally {
      setSaving(false)
    }
  }

  const currentIndex = shots.findIndex((shot) => shot.id === selectedShot?.id)
  const openedChapter = chapters.find((item) => String(item.id) === String(chapterId))
  const openedChapterRun = chapterId ? activeChapterRuns[String(chapterId)] : undefined
  const openedChapterRunMeta = openedChapterRun ? storyboardRunDisplay(openedChapterRun.status) : null
  const railFilters = [[ALL, '全部'], ...Object.entries(SHOT_STATUS_LABELS)]

  const hideDirectoryOnMobile = mobileView !== 'directory' ? 'hidden lg:flex' : 'flex'
  const hideContentOnMobile = mobileView !== 'content' ? 'hidden lg:flex' : 'flex'
  const hideMediaOnMobile = mobileView !== 'media' ? 'hidden lg:flex' : 'flex'

  return (
    <section className="flex w-full flex-col gap-2.5 text-[13px] lg:h-[var(--studio-viewport-height,100dvh)] lg:overflow-hidden">
      <ProjectStudioHeader
        project={project}
        projectId={projectId}
        stage={stage}
        loading={loading}
        summary={[`${shots.length} 个镜头`, openedChapter?.title].filter(Boolean).join(' · ')}
        onBack={onBackToProjects}
        onNavigateStage={(value) => {
          if (value !== stage) void onNavigateStage?.(value)
          else if (value === 'GENERATION') {
            setMobileView('media')
            setSidePanel(STORYBOARD_SIDE_PANEL.VIDEO)
          }
        }}
      >
        <div
          role="group"
          aria-label="分镜工作台模式"
          className="inline-flex rounded-lg border border-white/[0.1] bg-[#0c0c0e] p-0.5"
        >
          <button
            type="button"
            aria-pressed={workbenchMode === 'directing'}
            onClick={() => setWorkbenchMode('directing')}
            className={cn(
              'cursor-pointer rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
              workbenchMode === 'directing' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
            )}
          >
            导演场次 V2
          </button>
          <button
            type="button"
            aria-pressed={workbenchMode === 'classic'}
            onClick={() => setWorkbenchMode('classic')}
            className={cn(
              'cursor-pointer rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
              workbenchMode === 'classic' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
            )}
          >
            经典分镜
          </button>
        </div>
        <Button
          variant="secondary"
          size="sm"
          disabled={!chapterId || saving || (!openedChapterRun && dirty)}
          title={
            openedChapterRunMeta
              ? `${openedChapter ? `《${openedChapter.title}》` : '当前章节'}${openedChapterRunMeta.label}，点击查看任务`
              : openedChapter
                ? `为《${openedChapter.title}》生成分镜`
                : '请选择剧本章节'
          }
          onClick={() => { void generateChapter() }}
        >
          {openedChapterRunMeta ? (
            openedChapterRunMeta.spinning ? (
              <LoaderCircle size={14} className="animate-spin" />
            ) : (
              <Clock size={14} className="text-amber-300" />
            )
          ) : (
            <WandSparkles size={14} />
          )}
          <span>{openedChapterRunMeta ? openedChapterRunMeta.headerLabel : '生成分镜'}</span>
        </Button>
        <Button size="sm" disabled={!project || saving} onClick={() => { void create() }}>
          <Plus size={14} />
          <span>新增镜头</span>
        </Button>
      </ProjectStudioHeader>

      {error && (
        <div role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-2.5 text-xs text-red-300">
          {error}
        </div>
      )}

      {workbenchMode === 'directing' ? (
        <SceneDirectingWorkbench
          accessToken={accessToken}
          projectId={projectId}
          projectAspectRatio={project?.aspectRatio ?? '16:9'}
          chapterId={chapterId}
          chapters={chapters.map((c) => ({ id: Number(c.id), title: String(c.title || `第 ${c.sortOrder ?? ''} 章`) }))}
          onSelectChapter={(nextChapterId) => {
            setSelection((prev) => ({
              ...prev,
              chapter: nextChapterId != null ? String(nextChapterId) : ALL,
            }))
          }}
          unassignedShots={shots
            .filter((s) => !s.sceneId)
            .map((s) => ({ id: s.id, shotNumber: s.shotNumber || '', title: s.title || '未命名镜头' }))}
          onShotsChanged={() => {
            void queryClient.invalidateQueries({ queryKey: queryKeys.projects.storyboards(projectId) })
          }}
        />
      ) : (
        <>
      {/* 移动端三栏切换胶囊 */}
      <div
        role="group"
        aria-label="分镜工作区"
        className="flex gap-1 rounded-xl border border-white/[0.08] bg-[#111113] p-1 lg:hidden"
      >
        {([
          ['directory', '分镜目录'],
          ['content', '镜头内容'],
          ['media', '视频 / 资产'],
        ] as const).map(([value, label]) => (
          <button
            key={value}
            type="button"
            aria-pressed={mobileView === value}
            onClick={() => setMobileView(value)}
            className={cn(
              'h-8 flex-1 cursor-pointer rounded-lg text-xs font-medium transition-colors',
              mobileView === value ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
            )}
          >
            {label}
          </button>
        ))}
      </div>

      {/* 主体三栏：左窄目录 / 中镜头详情 / 右宽视频资产（桌面各自独立滚动，底部镜头条常驻可视） */}
      <div
        data-view={mobileView}
        className="grid flex-1 grid-cols-1 items-stretch gap-3 lg:min-h-0 lg:overflow-hidden lg:grid-cols-[176px_minmax(0,1fr)_minmax(340px,390px)] xl:grid-cols-[186px_minmax(0,1fr)_minmax(380px,440px)]"
      >
        <StoryboardDirectory
          groups={chapterGroups}
          allChapters={ALL}
          chapter={selection.chapter}
          selectedShot={selectedShot}
          chapterOf={chapterOf}
          activeChapterRuns={activeChapterRuns}
          revealChapterSignal={revealChapterSignal}
          onOpenChapterRun={(runId) => openCreativeTask(runId, projectId)}
          onChapterChange={chooseChapter}
          onShotChange={chooseShot}
          onCreate={create}
          saving={!project || saving}
          className={hideDirectoryOnMobile}
        />

        {selectedShot || creating ? (
          <form
            ref={shotDetails}
            onSubmit={save}
            className={cn(
              hideContentOnMobile,
              'min-w-0 flex-col gap-4 rounded-2xl border border-white/[0.08] bg-[#111113] p-4 sm:p-5 lg:h-full lg:min-h-0 lg:overflow-y-auto lg:overscroll-contain',
            )}
          >
            <header className="flex flex-wrap items-start justify-between gap-3 border-b border-white/[0.08] pb-3.5">
              <div className="min-w-0 flex-1 space-y-1.5">
                <div className="flex flex-wrap items-center gap-2">
                  {!creating && selectedShot.shotNumber && (
                    <Badge variant="secondary" className="font-mono text-[10px]">
                      {selectedShot.shotNumber}
                    </Badge>
                  )}
                  {editing && dirty && (
                    <Badge variant="warning" className="text-[10px]">
                      有未保存的修改
                    </Badge>
                  )}
                </div>
                <h2 className="text-lg font-semibold text-zinc-50">
                  {editing ? (
                    <Input
                      aria-label="镜头标题"
                      placeholder={creating ? '新建镜头' : '未命名镜头'}
                      autoFocus
                      required
                      disabled={saving}
                      maxLength={PROJECT_LIMITS.shotTitle}
                      value={form.title}
                      onChange={(event) => update('title', event.target.value)}
                      className="text-base font-semibold"
                    />
                  ) : (
                    selectedShot.title || '未命名镜头'
                  )}
                </h2>
              </div>

              <div className="flex items-center gap-1">
                {!creating && (
                  <Button
                    variant="ghost"
                    size="icon"
                    aria-label="前移镜头"
                    title="前移镜头"
                    disabled={saving || editing || currentIndex <= 0}
                    onClick={() => { void move(-1) }}
                  >
                    <ArrowUp size={14} />
                  </Button>
                )}
                {!creating && (
                  <Button
                    variant="ghost"
                    size="icon"
                    aria-label="后移镜头"
                    title="后移镜头"
                    disabled={saving || editing || currentIndex >= shots.length - 1}
                    onClick={() => { void move(1) }}
                  >
                    <ArrowDown size={14} />
                  </Button>
                )}
                {!creating && (
                  <Button
                    variant="ghost"
                    size="icon"
                    aria-label="删除镜头"
                    title="删除镜头"
                    disabled={saving || editing}
                    onClick={() => { void remove() }}
                    className="hover:bg-red-500/12 hover:text-red-300"
                  >
                    <Trash2 size={14} />
                  </Button>
                )}
                <Button
                  variant="ghost"
                  size="icon"
                  aria-label={editing ? '取消编辑' : '编辑镜头'}
                  title={editing ? '取消编辑' : '编辑镜头'}
                  disabled={saving}
                  onClick={() => { void toggleEditing() }}
                >
                  {editing ? <X size={15} /> : <Pencil size={14} />}
                </Button>
                <Button
                  type="submit"
                  variant={editing && dirty && form.title.trim() ? 'default' : 'secondary'}
                  size="icon"
                  aria-label="保存镜头"
                  title="保存镜头"
                  disabled={!editing || saving || !form.title.trim() || !dirty}
                >
                  <Save size={14} />
                </Button>
              </div>
            </header>

            <ShotDetailsFields
              shot={editing ? form : selectedShot}
              shotId={selectedShot?.id ?? null}
              chapters={chapters}
              editing={editing}
              saving={saving}
              onChange={(field, value) => applyDraftPatch({ [field]: value })}
              onChangePatch={applyDraftPatch}
              onSaveDraftPatch={selectedShot ? applyAndSaveDraftPatch : undefined}
              accessToken={accessToken}
              projectId={projectId}
              promptScope={promptScope}
              promptTarget={promptTarget}
              videoSettings={videoSettings}
              onVideoSettingsChange={(patch) => setVideoSettings((s) => ({ ...s, ...patch }))}
              videoMode={videoMedia.mode}
              videoReferenceHints={videoReferenceHints}
              videoMentionOptions={videoMentionOptions}
              onSelectVideoMention={handleSelectVideoMention}
              onAutoAttachStagingAssets={autoAttachStagingAssets}
              onVideoPromptStateChange={setVideoPromptState}
              recommendedDuration={recommendedDuration}
            />

            {!editing && selectedShot && (
              <StoryboardAssetImage
                key={selectedShot.id}
                shot={selectedShot}
                accessToken={accessToken}
                projectId={projectId}
                onAdopted={load}
              />
            )}
          </form>
        ) : (
          <div
            className={cn(
              hideContentOnMobile,
              'min-w-0 flex-col items-center justify-center gap-3 rounded-2xl border border-dashed border-white/[0.1] bg-[#111113] px-6 py-20 text-center lg:h-full lg:min-h-0 lg:overflow-y-auto',
            )}
          >
            {openedChapterRun && openedChapterRunMeta ? (
              <>
                {openedChapterRunMeta.spinning ? (
                  <LoaderCircle size={32} className="animate-spin text-zinc-300" />
                ) : (
                  <Clock size={32} className="text-amber-300" />
                )}
                <h2 className="text-base font-semibold text-zinc-100">
                  {openedChapterRunMeta.emptyTitle(openedChapter?.title)}
                </h2>
                <p className="max-w-sm text-xs text-zinc-400">
                  {openedChapterRunMeta.emptyDescription}
                </p>
                <div className="flex flex-wrap items-center justify-center gap-2">
                  <Button
                    variant="secondary"
                    size="sm"
                    onClick={() => openCreativeTask(openedChapterRun.runId, projectId)}
                  >
                    <span>{openedChapterRunMeta.emptyActionLabel}</span>
                  </Button>
                  <Button size="sm" disabled={!project || saving} onClick={() => { void create() }}>
                    <Plus size={14} />
                    <span>新增镜头</span>
                  </Button>
                </div>
              </>
            ) : (
              <>
                <Film size={32} className="text-zinc-500" />
                <h2 className="text-base font-semibold text-zinc-100">让文字变成镜头</h2>
                <p className="text-xs text-zinc-400">选择章节生成分镜提案，或手动添加第一个镜头。</p>
                <Button size="sm" disabled={!project || saving} onClick={() => { void create() }}>
                  <Plus size={14} />
                  <span>新增镜头</span>
                </Button>
              </>
            )}
          </div>
        )}

        <aside
          ref={mediaPreview}
          aria-label="分镜视频和资产"
          data-active={stage === 'GENERATION'}
          data-panel={sidePanel}
          className={cn(
            hideMediaOnMobile,
            'min-w-0 flex-col gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-3.5 lg:h-full lg:min-h-0 lg:overflow-y-auto lg:overscroll-contain',
          )}
        >
          <div
            role="group"
            aria-label="分镜右侧面板"
            className="inline-flex w-full gap-1 rounded-xl border border-white/[0.08] bg-[#0b0b0d] p-1"
          >
            {STORYBOARD_SIDE_TABS.map(([value, label]) => (
              <button
                key={value}
                type="button"
                aria-pressed={sidePanel === value}
                onClick={() => {
                  if (value === STORYBOARD_SIDE_PANEL.ASSETS) {
                    mediaPreview.current?.querySelector('video')?.pause()
                  }
                  setSidePanel(value)
                }}
                className={cn(
                  'h-7 flex-1 cursor-pointer rounded-lg text-xs font-medium transition-all duration-150',
                  sidePanel === value ? 'bg-white text-zinc-950 shadow-xs' : 'text-zinc-400 hover:text-zinc-100',
                )}
              >
                {label}
              </button>
            ))}
          </div>

          <div hidden={sidePanel !== STORYBOARD_SIDE_PANEL.VIDEO}>
            <StoryboardMediaPreview
              key={selectedShot?.id}
              accessToken={accessToken}
              projectId={projectId}
              chapterId={assetChapterId}
              shot={selectedShot}
              loading={loading}
              prompt={activeVideoPrompt}
              promptLanguage={videoPromptState.lang}
              promptTranslating={videoPromptState.translating}
              unsavedShot={editing && dirty}
              videoSettings={videoSettings}
              onVideoSettingsChange={(patch) => setVideoSettings((s) => ({ ...s, ...patch }))}
              videoMedia={videoMedia}
              onVideoMediaChange={setVideoMedia}
              autoExpandSignal={videoPanelExpandSignal}
              recommendedDuration={recommendedDuration}
              onReferenceLimitChange={setMaxImages}
            />
          </div>

          {sidePanel === STORYBOARD_SIDE_PANEL.ASSETS && (
            <section aria-label="章节资产">
              {assetChapterId ? (
                <StoryboardChapterAssets
                  key={`${projectId}:${assetChapterId}`}
                  accessToken={accessToken}
                  projectId={projectId}
                  chapterId={assetChapterId}
                />
              ) : (
                <p className="py-8 text-center text-xs text-zinc-500">
                  {loading ? '正在读取章节…' : '选择章节后可查看资产'}
                </p>
              )}
            </section>
          )}
        </aside>
      </div>

      {/* 底部横向镜头胶片条：固定常驻页面底部可见 */}
      <section
        aria-label="镜头条"
        className="shrink-0 space-y-2 rounded-2xl border border-white/[0.08] bg-[#111113] px-3 py-2.5"
      >
        <header className="flex flex-wrap items-center justify-between gap-2.5">
          <strong className="inline-flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
            <Film size={14} aria-hidden="true" className="text-zinc-400" />
            <span>镜头（{visibleShots.length}）</span>
          </strong>

          <div className="flex flex-wrap items-center gap-2">
            <div
              role="group"
              aria-label="按镜头状态筛选"
              className="inline-flex flex-wrap gap-1 rounded-xl border border-white/[0.07] bg-[#0b0b0d] p-0.5"
            >
              {railFilters.map(([value, label]) => {
                const active = railStatus === value
                const count = value === ALL
                  ? visibleShots.length
                  : visibleShots.filter((shot) => shot.status === value).length
                return (
                  <button
                    key={value}
                    type="button"
                    aria-pressed={active}
                    onClick={() => setRailStatus(value)}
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

            <div className="flex items-center gap-1">
              <Button
                variant="ghost"
                size="icon"
                aria-label="向左浏览镜头"
                title="向左浏览镜头"
                disabled={!railShots.length}
                onClick={() => filmstrip.current?.scrollBy({ left: -filmstrip.current.clientWidth * 0.8, behavior: 'smooth' })}
                className="h-7 w-7"
              >
                <ChevronLeft size={14} />
              </Button>
              <Button
                variant="ghost"
                size="icon"
                aria-label="向右浏览镜头"
                title="向右浏览镜头"
                disabled={!railShots.length}
                onClick={() => filmstrip.current?.scrollBy({ left: filmstrip.current.clientWidth * 0.8, behavior: 'smooth' })}
                className="h-7 w-7"
              >
                <ChevronRight size={14} />
              </Button>
            </div>
          </div>
        </header>

        {railShots.length ? (
          <div ref={filmstrip} className="flex gap-2.5 overflow-x-auto pb-1">
            {railShots.map((shot) => {
              const isSelected = selectedShot?.id === shot.id
              return (
                <button
                  key={shot.id}
                  type="button"
                  aria-current={isSelected || undefined}
                  title={shot.title}
                  onClick={() => { void chooseShot(shot) }}
                  className={cn(
                    'group flex w-[132px] shrink-0 cursor-pointer flex-col overflow-hidden rounded-xl border bg-[#16161a] text-left transition-all duration-150',
                    isSelected
                      ? 'border-white ring-1 ring-white/50 shadow-[0_6px_20px_rgba(0,0,0,0.6)]'
                      : 'border-white/[0.08] hover:border-white/[0.22]',
                  )}
                >
                  <span className="relative aspect-[16/9] w-full overflow-hidden bg-[#0c0c0e]">
                    <StoryboardVideoThumbnail src={shot.videoPreview?.url} />
                    {shot.durationSeconds != null && (
                      <small className="absolute bottom-1 right-1 rounded bg-black/75 px-1.5 py-0.5 text-[10px] tabular-nums text-zinc-200 backdrop-blur-xs">
                        {shot.durationSeconds} 秒
                      </small>
                    )}
                  </span>
                  <span className="flex items-center gap-1.5 px-2 py-1.5 text-[11px]">
                    <span
                      data-status={shot.status}
                      title={SHOT_STATUS_LABELS[shot.status]}
                      className={cn(
                        'h-1.5 w-1.5 shrink-0 rounded-full',
                        shot.status === STORYBOARD_SHOT_STATUS.COMPLETED
                          ? 'bg-emerald-400'
                          : shot.status === STORYBOARD_SHOT_STATUS.READY
                            ? 'bg-zinc-200'
                            : 'bg-zinc-600',
                      )}
                    />
                    {shot.shotNumber && <span className="shrink-0 font-mono text-[10px] text-zinc-500">{shot.shotNumber}</span>}
                    <strong className="truncate font-medium text-zinc-200">{shot.title || '未命名镜头'}</strong>
                  </span>
                </button>
              )
            })}
          </div>
        ) : (
          <p className="py-5 text-center text-xs text-zinc-500">
            {visibleShots.length ? '当前状态暂无镜头' : '暂无镜头'}
          </p>
        )}
      </section>
        </>
      )}
    </section>
  )
}

function ShotDetailsFields({
  shot,
  shotId,
  chapters,
  editing,
  saving,
  onChange,
  onChangePatch,
  onSaveDraftPatch,
  accessToken,
  projectId,
  promptScope,
  promptTarget,
  videoSettings,
  onVideoSettingsChange,
  videoMode,
  videoReferenceHints,
  videoMentionOptions,
  onSelectVideoMention,
  onAutoAttachStagingAssets,
  onVideoPromptStateChange,
  recommendedDuration,
}: {
  shot: any
  shotId?: number | null
  chapters: any[]
  editing: boolean
  saving: boolean
  onChange: (field: string, value: any) => void
  onChangePatch: (patch: Partial<ShotFormState>) => void
  onSaveDraftPatch?: (patch: Partial<ShotFormState>) => Promise<boolean>
  accessToken: string
  projectId: number | string
  promptScope: string
  promptTarget: any
  videoSettings: { seconds: number; aspectRatio: string }
  onVideoSettingsChange: (patch: Partial<{ seconds: number; aspectRatio: string }>) => void
  videoMode: string
  videoReferenceHints: Array<{ token: string; kind: string; label: string }>
  videoMentionOptions: VideoMentionOption[]
  onSelectVideoMention: (option: VideoMentionOption, lang: PromptLanguage) => string | null
  onAutoAttachStagingAssets: (stagingText: string) => void
  onVideoPromptStateChange?: (state: BilingualDisplayState) => void
  recommendedDuration: VideoDurationRecommendation
}) {
  const chapter = chapters.find((item) => String(item.id) === String(shot.chapterId))
  const chapterName = chapter?.title || (shot.chapterId ? '—' : '未归属章节')
  const status = SHOT_STATUS_LABELS[shot.status] || shot.status
  const { seconds, aspectRatio } = videoSettings
  const validVideoSeconds = Number.isInteger(seconds)
    && seconds >= VIDEO_SECONDS_RANGE.min
    && seconds <= VIDEO_PROMPT_MAX_SECONDS

  return (
    <fieldset disabled={saving} className="space-y-4">
      <dl className="grid grid-cols-2 gap-3 rounded-xl border border-white/[0.07] bg-[#151519] p-3.5 sm:grid-cols-3">
        <div className="space-y-1">
          <dt className="text-[11px] text-zinc-500">所属章节</dt>
          <dd>
            {editing ? (
              <WorkspaceSelect
                label="所属章节"
                value={shot.chapterId ? String(shot.chapterId) : ''}
                options={[
                  { value: '', label: '未归属章节' },
                  ...chapters.map((item) => ({ value: String(item.id), label: item.title })),
                ]}
                onChange={(id) => onChange('chapterId', id ? Number(id) : null)}
              />
            ) : (
              <span title={chapterName} className="block truncate text-xs font-medium text-zinc-100">
                {chapterName}
              </span>
            )}
          </dd>
        </div>

        {SHOT_METADATA_FIELDS.map(([field, label, max]) => (
          <div key={field} className="space-y-1">
            <dt className="text-[11px] text-zinc-500">{label}</dt>
            <dd>
              {editing ? (
                <Input
                  aria-label={label}
                  maxLength={max}
                  placeholder="—"
                  value={shot[field]}
                  onChange={(event) => onChange(field, event.target.value)}
                />
              ) : (
                <span title={shot[field]} className="block truncate text-xs font-medium text-zinc-100">
                  {shot[field] || '—'}
                </span>
              )}
            </dd>
          </div>
        ))}

        <div className="space-y-1">
          <dt className="text-[11px] text-zinc-500">时长</dt>
          <dd className="flex items-center gap-1.5 text-xs font-medium text-zinc-100">
            {editing ? (
              <Input
                type="number"
                aria-label="时长（秒）"
                required
                min={0}
                max={PROJECT_LIMITS.shotDurationSeconds}
                value={shot.durationSeconds}
                onChange={(event) => onChange('durationSeconds', Number(event.target.value))}
              />
            ) : (
              <span>{shot.durationSeconds ?? '—'}</span>
            )}
            <span aria-hidden={editing || undefined} className="shrink-0 text-zinc-400">秒</span>
          </dd>
        </div>

        <div className="space-y-1">
          <dt className="text-[11px] text-zinc-500">制作状态</dt>
          <dd data-status={shot.status}>
            {editing ? (
              <WorkspaceSelect
                label="制作状态"
                value={shot.status}
                options={Object.entries(SHOT_STATUS_LABELS).map(([value, label]) => ({ value, label }))}
                onChange={(value) => onChange('status', value)}
              />
            ) : status ? (
              <Badge variant={shot.status === STORYBOARD_SHOT_STATUS.COMPLETED ? 'success' : 'secondary'}>
                {status}
              </Badge>
            ) : '—'}
          </dd>
        </div>
      </dl>

      <dl className="space-y-3.5">
        {SHOT_TEXT_FIELDS.map(([field, label, max, Icon, draftField]) => {
          const isVideoPromptField = draftField === PROMPT_DRAFT_FIELD.VIDEO_PROMPT
          const isStagingField = draftField === PROMPT_DRAFT_FIELD.SHOT_STAGING
          const value = isVideoPromptField ? (shot.videoPrompt ?? '') : shot[field] || ''
          const request = promptTarget ? { ...promptTarget, field: draftField } : null
          let unavailableReason: string | undefined
          if (request && (isVideoPromptField || isStagingField)) {
            request.shot = {
              ...request.shot,
              seconds,
              aspectRatio,
              videoMode,
              ...(videoReferenceHints.length > 0 ? { videoReferences: videoReferenceHints } : {}),
            }
            if (!validVideoSeconds) {
              unavailableReason = `请将视频时长设为 ${VIDEO_SECONDS_RANGE.min}–${VIDEO_PROMPT_MAX_SECONDS} 秒的整数`
            }
          }
          if (isVideoPromptField) {
            const hasStagingPlan = Boolean((shot.notes ?? '').trim())
            const durationPill = (
              <div className="flex flex-wrap items-center gap-1.5">
                {hasStagingPlan && (
                  <span
                    title="生成视频提示词时会自动继承上方「导演演出方案」中的主体表演、空间转场与层次景致设计"
                    className="inline-flex items-center gap-1 rounded-md border border-emerald-500/30 bg-emerald-500/10 px-2 py-0.5 text-[10px] text-emerald-200"
                  >
                    <Clapperboard size={10} className="shrink-0" aria-hidden="true" />
                    <span>已接入演出方案 · {seconds}秒</span>
                  </span>
                )}
                <span
                  title={recommendedDuration.reason}
                  className={cn(
                    'inline-flex items-center gap-1.5 rounded-md border px-2 py-0.5 text-[10px]',
                    recommendedDuration.exceedsMax
                      ? 'border-amber-500/35 bg-amber-500/12 text-amber-200'
                      : 'border-white/[0.08] bg-white/[0.04] text-zinc-300',
                  )}
                >
                  <Clock size={11} className="shrink-0 text-zinc-400" aria-hidden="true" />
                  <span>
                    建议 {recommendedDuration.seconds} 秒
                    <span className="hidden sm:inline text-zinc-400">（{recommendedDuration.reason}）</span>
                  </span>
                  {seconds !== recommendedDuration.seconds && (
                    <button
                      type="button"
                      disabled={saving}
                      onClick={(event) => {
                        event.stopPropagation()
                        onVideoSettingsChange({ seconds: recommendedDuration.seconds })
                      }}
                      className="cursor-pointer rounded bg-white/[0.12] px-1.5 py-0.5 text-[10px] font-medium text-white transition-colors hover:bg-white/[0.22] disabled:opacity-40"
                    >
                      应用
                    </button>
                  )}
                </span>
              </div>
            )

            return (
              <div key={`${promptScope}:${field}`} className="pt-0.5">
                <ModularVisualPromptEditor
                  key={`${promptScope}:${field}`}
                  label={label}
                  icon={<Icon size={14} aria-hidden="true" />}
                  value={value}
                  zhValue={shot.videoPromptZh ?? ''}
                  limit={max}
                  accessToken={accessToken}
                  projectId={projectId}
                  request={request}
                  field={draftField}
                  shotId={shotId ?? null}
                  disabled={saving}
                  readOnly={!editing}
                  allowDraftInReadOnly={Boolean(shotId)}
                  instructionMode={editing ? undefined : 'collapsible'}
                  unavailableReason={unavailableReason}
                  headerExtra={durationPill}
                  showFullPromptFooter
                  mentionOptions={videoMentionOptions}
                  onSelectMention={onSelectVideoMention}
                  onChange={(candidate) => onChange('videoPrompt', candidate)}
                  onChangeChinese={(zh) => onChange('videoPromptZh', zh)}
                  onChangeBilingual={(en, zh) => onChangePatch({ videoPrompt: en, videoPromptZh: zh })}
                  onDisplayStateChange={onVideoPromptStateChange}
                  onApplyAndSave={!editing && onSaveDraftPatch
                    ? (en, zh) => onSaveDraftPatch({ videoPrompt: en, videoPromptZh: zh ?? '' })
                    : undefined}
                />
              </div>
            )
          }

          if (isStagingField) {
            const stagingBlocks = parseStagingBlocks(value)
            const recommendedAssets = findRecommendedUnattachedAssets(value, videoMentionOptions)
            return (
              <PromptDraftControl
                key={`${promptScope}:${field}`}
                accessToken={accessToken}
                projectId={projectId}
                request={request}
                label={label}
                value={value}
                disabled={saving}
                readOnly={!editing}
                allowDraftInReadOnly={Boolean(shotId)}
                instructionMode={editing ? 'inline' : 'collapsible'}
                field={draftField}
                mentionOptions={videoMentionOptions}
                onSelectMention={onSelectVideoMention}
                unavailableReason={unavailableReason}
                onApply={(candidate) => {
                  onChange('notes', candidate)
                  onAutoAttachStagingAssets(candidate)
                }}
                onApplyAndSave={!editing && onSaveDraftPatch
                  ? async (candidate) => {
                      const ok = await onSaveDraftPatch({ notes: candidate })
                      if (ok) onAutoAttachStagingAssets(candidate)
                      return ok
                    }
                  : undefined}
              >
                {(trigger: ReactNode, feedback: ReactNode, binding, instructionBar: ReactNode) => (
                  <div className="space-y-1.5">
                    <dt className="flex flex-wrap items-center gap-2 text-xs font-medium text-zinc-300">
                      <Icon size={14} aria-hidden="true" className="text-zinc-400" />
                      <span>{label}</span>
                      <span className="rounded-md border border-white/[0.08] bg-white/[0.04] px-1.5 py-0.5 text-[10px] font-normal text-zinc-400">
                        视觉演出导演 · {seconds}秒
                      </span>
                      {trigger}
                    </dt>
                    {instructionBar && <dd>{instructionBar}</dd>}
                    <dd className="space-y-2">
                      {editing ? (
                        <MentionTextarea
                          rows={6}
                          aria-label={label}
                          maxLength={max}
                          placeholder="可手写或点击上方「AI 生成」由视觉演出导演补全；输入 @ 可直接关联参考图并彩色高亮…"
                          disabled={saving || binding.translating}
                          value={binding.value}
                          mentionOptions={videoMentionOptions}
                          mentionLang={PROMPT_LANGUAGE.ZH}
                          onSelectMention={onSelectVideoMention}
                          onValueChange={binding.onChange}
                          className="text-[13px] leading-relaxed"
                        />
                      ) : stagingBlocks.length > 0 ? (
                        <div className="space-y-2 rounded-xl border border-white/[0.08] bg-[#141418] px-3.5 py-3 text-[13px] leading-relaxed text-zinc-200">
                          {stagingBlocks.map((block, index) => (
                            <div key={`${block.tag}-${index}`} className="flex flex-col gap-1 sm:flex-row sm:items-baseline sm:gap-2.5">
                              <span className="inline-flex w-fit shrink-0 items-center rounded-md border border-white/[0.08] bg-white/[0.05] px-1.5 py-0.5 text-[11px] font-medium text-zinc-300">
                                {block.tag}
                              </span>
                              <span className="whitespace-pre-wrap text-zinc-200">
                                {renderHighlightedMentions(block.content, videoMentionOptions, { showInlineLabel: true })}
                              </span>
                            </div>
                          ))}
                        </div>
                      ) : (
                        <div className="whitespace-pre-wrap rounded-xl border border-dashed border-white/[0.08] bg-[#141418]/70 px-3.5 py-2.5 text-[13px] leading-relaxed text-zinc-300">
                          {binding.value
                            ? renderHighlightedMentions(binding.value, videoMentionOptions, { showInlineLabel: true })
                            : (
                              <span className="text-xs text-zinc-500">
                                暂无导演演出方案 — 点击上方 AI 图标，由「视觉演出导演」自动补全主体表演、镜内空间、层次景致与分秒节拍，并自动关联右侧参考图
                              </span>
                            )}
                        </div>
                      )}
                      {recommendedAssets.length > 0 && (
                        <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
                          <span className="text-[11px] text-zinc-500">未挂载推荐参考图：</span>
                          {recommendedAssets.map((option) => (
                            <button
                              key={option.id}
                              type="button"
                              disabled={saving}
                              onClick={() => {
                                onSelectVideoMention(option, PROMPT_LANGUAGE.ZH)
                              }}
                              className="inline-flex cursor-pointer items-center gap-1 rounded-lg border border-sky-400/25 bg-sky-500/10 px-2 py-0.5 text-[11px] text-sky-200 transition-colors hover:border-sky-400/45 hover:bg-sky-500/20 disabled:opacity-40"
                            >
                              <Plus size={11} aria-hidden="true" className="text-sky-300" />
                              <span>{option.label}</span>
                            </button>
                          ))}
                        </div>
                      )}
                    </dd>
                    {feedback && <dd>{feedback}</dd>}
                  </div>
                )}
              </PromptDraftControl>
            )
          }

          return null
        })}
      </dl>
    </fieldset>
  )
}
