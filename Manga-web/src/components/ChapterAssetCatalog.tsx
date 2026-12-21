import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { Box, ChevronDown, ChevronUp, Compass, Image as ImageIcon, LoaderCircle, Mountain, Plus, Sparkles, Star, UserRound, UsersRound, X } from 'lucide-react'
import { listChapterAssets } from '@/api/projectAssetApi'
import { getPromptDraft, PROMPT_DRAFT_FIELD } from '@/api/promptDraftApi'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { getErrorStatus } from '@/lib/errors'
import { CHAPTER_ASSET_CATEGORY } from '@/constants/project'
import ChapterAssetImage from './ChapterAssetImage'
import { CREATIVE_PROJECT_CHANGED } from './creativeProjectEvents'
import { OPEN_CREATIVE_TASK } from './creativeTaskEvents'
import {
  clearPendingPromptDraft,
  listPendingPromptDrafts,
  PENDING_PROMPT_DRAFTS_CHANGED,
  updatePendingPromptDraftStatus,
  type PendingPromptDraftEntry,
} from './pendingPromptDraftStore'
import {
  chapterAssetView,
  flattenChapterImageGroups,
  type ChapterAssetView,
  type ChapterImageGroup,
  type ChapterVisualItem,
} from './scriptChapterAssetImages'
import WorkspaceSelect from './WorkspaceSelect'
import { Badge } from '@/components/ui/badge'
import { queryClient, queryKeys } from '@/lib/queryClient'
import { cn } from '@/lib/utils'

const ASSET_REFRESH_INTERVAL_MS = 3000
const PROMPT_DRAFT_POLL_INTERVAL_MS = 2500
const ASSET_DETAIL_COLLAPSE_CHARS = 56
const { CHARACTER, SCENE, PROP } = CHAPTER_ASSET_CATEGORY

/** 判断单条资产描述文本是否超出缩略阈值（或包含换行），需要默认折叠并提供展开按钮。 */
export function shouldCollapseAssetDetail(
  value?: string | null,
  threshold = ASSET_DETAIL_COLLAPSE_CHARS,
): boolean {
  const trimmed = value?.trim() || ''
  if (!trimmed) return false
  return trimmed.length > threshold || trimmed.includes('\n')
}

const VISUAL_KIND_SHORT_LABEL: Record<string, string> = {
  FRONT: '正面',
  SIDE: '侧面',
  BACK: '背面',
  TURNAROUND: '三视图',
  EXPRESSIONS: '表情集',
  STATE: '状态图',
  CONTEXT: '场景图',
  SCENE_DESIGN: '场景设定图',
  PROP_DESIGN: '道具设定图',
}

export function shortVisualKindLabel(visualKind?: string | null): string {
  if (!visualKind) return '新图片'
  return VISUAL_KIND_SHORT_LABEL[visualKind] || visualKind
}

export const CHAPTER_ASSET_CATEGORIES = Object.freeze([
  { value: CHARACTER, kind: 'CHARACTER', label: '角色', overviewTitle: '主要角色', icon: UsersRound },
  { value: SCENE, kind: 'SCENE', label: '场景', overviewTitle: '场景', icon: Mountain },
  { value: PROP, kind: 'PROP', label: '道具', overviewTitle: '道具', icon: Box },
])

export type ChapterAssetCategory = (typeof CHAPTER_ASSET_CATEGORIES)[number]

export interface ChapterAssetCatalogState {
  category: ChapterAssetCategory
  assets: Record<string, ChapterAssetView[]>
  items: ChapterAssetView[]
  asset: ChapterAssetView | undefined
  pendingPromptDrafts: PendingPromptDraftEntry[]
  select: (value: string, assetId?: number | null) => void
  refresh: () => Promise<void>
  ready: boolean
  error: string
  setError: (message: string) => void
}

function initialAssetSelection(): { category: string; assetId: number | null } {
  if (typeof window === 'undefined') return { category: CHARACTER, assetId: null }
  const query = new URLSearchParams(window.location.search)
  const rawCategory = query.get('assetCategory')
  const validCategory = CHAPTER_ASSET_CATEGORIES.some((item) => item.value === rawCategory)
    ? rawCategory!
    : CHARACTER
  const rawAssetId = query.get('assetId')
  const parsedId = rawAssetId && /^\d+$/.test(rawAssetId) ? Number(rawAssetId) : null
  return { category: validCategory, assetId: parsedId }
}

/** 剧本和分镜共用章节资产的读取、选择和待生成图片刷新。 */
export function useChapterAssetCatalog(
  accessToken: string,
  projectId: number | string,
  chapterId: number | string,
): ChapterAssetCatalogState {
  const [selection, setSelection] = useState<{ category: string; assetId: number | null }>(initialAssetSelection)
  const [chapterAssets, setChapterAssets] = useState<any[] | null>(
    () => queryClient.getQueryData<any[]>(queryKeys.projects.chapterAssets(projectId, chapterId)) ?? null,
  )
  const [pendingPromptDrafts, setPendingPromptDrafts] = useState<PendingPromptDraftEntry[]>(() =>
    listPendingPromptDrafts(projectId).filter((entry) => entry.field === PROMPT_DRAFT_FIELD.IMAGE_PROMPT),
  )
  const [error, setError] = useState('')
  const request = useRef(0)

  const syncPendingPromptDrafts = useCallback(() => {
    setPendingPromptDrafts(
      listPendingPromptDrafts(projectId).filter((entry) => entry.field === PROMPT_DRAFT_FIELD.IMAGE_PROMPT),
    )
  }, [projectId])

  useEffect(() => {
    syncPendingPromptDrafts()
    window.addEventListener(PENDING_PROMPT_DRAFTS_CHANGED, syncPendingPromptDrafts)
    window.addEventListener('storage', syncPendingPromptDrafts)
    return () => {
      window.removeEventListener(PENDING_PROMPT_DRAFTS_CHANGED, syncPendingPromptDrafts)
      window.removeEventListener('storage', syncPendingPromptDrafts)
    }
  }, [syncPendingPromptDrafts])

  const runningPromptDrafts = useMemo(
    () => pendingPromptDrafts.filter((entry) => entry.status !== 'READY'),
    [pendingPromptDrafts],
  )
  const runningPromptDraftsRef = useRef(runningPromptDrafts)
  runningPromptDraftsRef.current = runningPromptDrafts
  const runningPromptSignature = runningPromptDrafts.map((entry) => `${entry.key}:${entry.runId}`).join('|')

  // 后台轮询正在生成的提示词草稿，抽屉关闭后仍能感知完成并切为就绪态
  useEffect(() => {
    if (!accessToken || !projectId || !runningPromptSignature) return undefined
    let disposed = false
    let timer: number | undefined

    const poll = async () => {
      const current = runningPromptDraftsRef.current
      if (!current.length) return
      await Promise.all(
        current.map(async (entry) => {
          try {
            const draft = await getPromptDraft(accessToken, projectId, entry.runId)
            if (disposed) return
            if (draft.status === 'COMPLETED') {
              updatePendingPromptDraftStatus(entry.key, entry.runId, 'READY')
            } else if (CREATIVE_TERMINAL_STATUSES.has(draft.status)) {
              clearPendingPromptDraft(entry.key, entry.runId)
            }
          } catch (failure: unknown) {
            if (disposed) return
            const status = getErrorStatus(failure) ?? 0
            if (status === 400 || status === 403 || status === 404) {
              clearPendingPromptDraft(entry.key, entry.runId)
            }
          }
        }),
      )
      if (!disposed && runningPromptDraftsRef.current.length > 0) {
        timer = window.setTimeout(() => { void poll() }, PROMPT_DRAFT_POLL_INTERVAL_MS)
      }
    }

    timer = window.setTimeout(() => { void poll() }, PROMPT_DRAFT_POLL_INTERVAL_MS)
    return () => {
      disposed = true
      window.clearTimeout(timer)
    }
  }, [accessToken, projectId, runningPromptSignature])

  const runningAssetIds = useMemo(
    () => new Set(runningPromptDrafts.map((entry) => entry.assetId).filter((id): id is number => id != null)),
    [runningPromptDrafts],
  )

  const category = CHAPTER_ASSET_CATEGORIES.find((item) => item.value === selection.category)
    ?? CHAPTER_ASSET_CATEGORIES[0]

  const assets = useMemo(
    () => Object.fromEntries(
      CHAPTER_ASSET_CATEGORIES.map(({ value, kind }) => [
        value,
        (chapterAssets || [])
          .filter((item) => item.assetKind === kind)
          .map((item) => {
            const view = chapterAssetView(item, value)
            return runningAssetIds.has(view.id) ? { ...view, generating: true } : view
          }),
      ]),
    ) as Record<string, ChapterAssetView[]>,
    [chapterAssets, runningAssetIds],
  )

  const items = assets[category.value]
  const asset = items.find((item) => item.id === selection.assetId) || items[0]
  const hasPending = Boolean(chapterAssets?.some((item) => item.visuals.some((visual: any) => visual.busy)))

  const select = (value: string, assetId: number | null = null) => setSelection({ category: value, assetId })

  const refresh = useCallback(async (force = true) => {
    const stamp = ++request.current
    try {
      const result = await queryClient.fetchQuery({
        queryKey: queryKeys.projects.chapterAssets(projectId, chapterId),
        queryFn: () => listChapterAssets(accessToken, projectId, chapterId),
        ...(force ? { staleTime: 0 } : {}),
      })
      if (stamp === request.current) {
        setChapterAssets(result)
        setError('')
      }
    } catch (failure) {
      if (stamp === request.current) {
        setError(failure instanceof Error ? failure.message : String(failure))
      }
    }
  }, [accessToken, projectId, chapterId])

  useEffect(() => {
    const cached = queryClient.getQueryData<any[]>(queryKeys.projects.chapterAssets(projectId, chapterId)) ?? null
    setChapterAssets(cached)
    void refresh(false)
    const onProjectChange = (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (String(detail?.projectId) === String(projectId)) void refresh(true)
    }
    window.addEventListener(CREATIVE_PROJECT_CHANGED, onProjectChange)
    window.addEventListener(OPEN_CREATIVE_TASK, onProjectChange)
    return () => {
      request.current += 1
      window.removeEventListener(CREATIVE_PROJECT_CHANGED, onProjectChange)
      window.removeEventListener(OPEN_CREATIVE_TASK, onProjectChange)
    }
  }, [projectId, chapterId, refresh])

  useEffect(() => {
    if (!hasPending) return undefined
    let stopped = false
    let timer: number | undefined
    const poll = async () => {
      await refresh()
      if (!stopped) timer = window.setTimeout(poll, ASSET_REFRESH_INTERVAL_MS)
    }
    timer = window.setTimeout(poll, ASSET_REFRESH_INTERVAL_MS)
    return () => { stopped = true; window.clearTimeout(timer) }
  }, [hasPending, refresh])

  return { category, assets, items, asset, pendingPromptDrafts, select, refresh, ready: chapterAssets !== null, error, setError }
}

interface ChapterAssetCatalogProps {
  catalog: ChapterAssetCatalogState
  sceneNameById?: Map<number, string>
  styleAnchorVisualId?: number | null
  onOpen: (group: ChapterImageGroup, image?: ChapterVisualItem) => void
  onAddImage?: (group: ChapterImageGroup) => void
  onOpenPendingDraft?: (group: ChapterImageGroup, draft: PendingPromptDraftEntry) => void
  children?: ReactNode
}

/** 统一的章节资产展示（参考图风格：简洁胶囊分类切换 + 纯黑缩略图卡片）。 */
export default function ChapterAssetCatalog({
  catalog,
  sceneNameById,
  styleAnchorVisualId,
  onOpen,
  onAddImage,
  onOpenPendingDraft,
  children,
}: ChapterAssetCatalogProps) {
  const { category, asset, items, pendingPromptDrafts, select, ready, error, refresh } = catalog

  return (
    <div className="space-y-2.5 text-[13px]">
      <header className="flex items-center gap-2">
        <div
          role="group"
          aria-label="资产类别"
          className="inline-flex min-w-0 flex-1 gap-1 rounded-xl border border-white/[0.08] bg-[#0b0b0d] p-1"
        >
          {CHAPTER_ASSET_CATEGORIES.map(({ value, label }) => {
            const active = value === category.value
            return (
              <button
                key={value}
                type="button"
                aria-pressed={active}
                onClick={() => select(value)}
                className={cn(
                  'h-7 min-w-0 flex-1 cursor-pointer rounded-lg px-2 text-xs font-medium transition-all duration-150',
                  active
                    ? 'bg-white text-zinc-950 shadow-xs'
                    : 'text-zinc-400 hover:bg-white/[0.05] hover:text-zinc-100',
                )}
              >
                {label}
              </button>
            )
          })}
        </div>

        {asset && (
          <div className="w-[132px] shrink-0">
            <WorkspaceSelect
              label={`当前${category.label}`}
              value={asset.id}
              options={items.map((item) => ({ value: item.id, label: item.name }))}
              onChange={(assetId) => select(category.value, Number(assetId))}
            />
          </div>
        )}
      </header>

      {children}

      {error && (
        <p
          role="alert"
          className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300"
        >
          <span>{error}</span>
          <button
            type="button"
            onClick={() => { void refresh() }}
            className="cursor-pointer rounded-md border border-white/15 bg-white/10 px-2 py-0.5 text-[11px] text-zinc-100"
          >
            重新读取
          </button>
        </p>
      )}

      {asset ? (
        <div className="space-y-3">
          <AssetInformation
            key={asset.id}
            category={category}
            asset={asset}
            parentSceneName={asset.parentAssetId ? sceneNameById?.get(asset.parentAssetId) : undefined}
            onOpen={onOpen}
          />
          {asset.groups.map((group) => (
            <AssetImageGroup
              key={`${asset.id}-${group.id}`}
              assetId={asset.id}
              group={group}
              baselineImageId={asset.primaryVisualId}
              styleAnchorVisualId={styleAnchorVisualId}
              pendingPromptDrafts={pendingPromptDrafts}
              onOpen={onOpen}
              onAdd={onAddImage}
              onOpenPendingDraft={onOpenPendingDraft}
            />
          ))}
        </div>
      ) : !error ? (
        <p className="rounded-xl border border-dashed border-white/[0.08] py-8 text-center text-xs text-zinc-500">
          {ready ? `暂无${category.label}资产` : '正在读取章节资产…'}
        </p>
      ) : null}
    </div>
  )
}

function AssetInformation({
  category,
  asset,
  parentSceneName,
  onOpen,
}: {
  category: ChapterAssetCategory
  asset: ChapterAssetView
  parentSceneName?: string
  onOpen: (group: ChapterImageGroup, image?: ChapterVisualItem) => void
}) {
  const [expandedFields, setExpandedFields] = useState<Record<string, boolean>>({})
  const Icon = category.value === CHARACTER ? UserRound : category.icon
  const groups = flattenChapterImageGroups(asset.groups)
  const coverGroup = groups.find((group) => group.images.some((image) => image.id === asset.primaryVisualId && image.preview))
    || groups.find((group) => group.images.some((image) => image.preview))
  const cover = coverGroup?.images.find((image) => image.id === asset.primaryVisualId && image.preview)
    || coverGroup?.images.find((image) => image.preview)
  const collapsibleKeys = useMemo(
    () => asset.details.filter(([, value]) => shouldCollapseAssetDetail(value)).map(([key]) => key),
    [asset.details],
  )
  const allExpanded = collapsibleKeys.length > 0 && collapsibleKeys.every((key) => Boolean(expandedFields[key]))

  const toggleField = (key: string) => {
    setExpandedFields((prev) => ({ ...prev, [key]: !prev[key] }))
  }

  const toggleAllFields = () => {
    const nextState = !allExpanded
    setExpandedFields(Object.fromEntries(collapsibleKeys.map((key) => [key, nextState])))
  }

  return (
    <section className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#141418] p-3">
      <div className="flex items-center justify-between gap-2">
        <h3 className="flex items-center gap-1.5 text-[13px] font-semibold text-zinc-100">
          <Icon size={14} aria-hidden="true" className="shrink-0 text-zinc-400" />
          <span>{category.label}信息</span>
        </h3>
        {collapsibleKeys.length > 0 && (
          <button
            type="button"
            aria-expanded={allExpanded}
            onClick={toggleAllFields}
            className="inline-flex cursor-pointer items-center gap-0.5 rounded-md px-1.5 py-0.5 text-[11px] text-zinc-400 transition-colors hover:bg-white/[0.06] hover:text-zinc-100"
          >
            <span>{allExpanded ? '全部收起' : '全部展开'}</span>
            {allExpanded ? (
              <ChevronUp size={12} aria-hidden="true" />
            ) : (
              <ChevronDown size={12} aria-hidden="true" />
            )}
          </button>
        )}
      </div>
      <div className="grid grid-cols-[clamp(76px,26%,108px)_minmax(0,1fr)] items-start gap-2.5">
        {cover && coverGroup ? (
          <button
            type="button"
            aria-label={`查看图片 ${asset.name}`}
            onClick={() => onOpen(coverGroup, cover)}
            className="relative grid aspect-square w-full cursor-pointer place-items-center overflow-hidden rounded-lg border border-white/[0.1] bg-[#0b0b0d] transition-colors hover:border-white/35"
          >
            <ChapterAssetImage preview={cover.preview} compact />
          </button>
        ) : (
          <div className="relative grid aspect-square w-full place-items-center overflow-hidden rounded-lg border border-white/[0.08] bg-[#0b0b0d]">
            <ChapterAssetImage preview={asset.preview} compact />
          </div>
        )}
        <dl className="min-w-0 space-y-1.5 text-[11px] leading-relaxed">
          <div className="grid grid-cols-[max-content_minmax(0,1fr)] gap-x-2">
            <dt className="text-zinc-500">名称</dt>
            <dd className="min-w-0 break-words font-medium text-zinc-100">{asset.name}</dd>
          </div>
          {asset.details.map(([key, value]) => {
            const collapsible = shouldCollapseAssetDetail(value)
            const isExpanded = Boolean(expandedFields[key])
            return (
              <div key={key} className="grid grid-cols-[max-content_minmax(0,1fr)] gap-x-2">
                <dt className="text-zinc-500">{key}</dt>
                <dd className="min-w-0 break-words text-zinc-300">
                  {collapsible ? (
                    <>
                      <span
                        onClick={!isExpanded ? () => toggleField(key) : undefined}
                        className={cn(
                          'block whitespace-pre-wrap break-words',
                          !isExpanded && 'line-clamp-2 cursor-pointer transition-colors hover:text-zinc-100',
                        )}
                      >
                        {value}
                      </span>
                      <button
                        type="button"
                        aria-expanded={isExpanded}
                        onClick={() => toggleField(key)}
                        className="mt-0.5 inline-flex cursor-pointer items-center gap-0.5 text-[10px] font-medium text-indigo-300/90 transition-colors hover:text-indigo-200"
                      >
                        <span>{isExpanded ? '收起' : '展开'}</span>
                        {isExpanded ? (
                          <ChevronUp size={11} aria-hidden="true" />
                        ) : (
                          <ChevronDown size={11} aria-hidden="true" />
                        )}
                      </button>
                    </>
                  ) : (
                    value
                  )}
                </dd>
              </div>
            )
          })}
          {asset.role && (
            <div className="grid grid-cols-[max-content_minmax(0,1fr)] items-center gap-x-2">
              <dt className="text-zinc-500">角色定位</dt>
              <dd><Badge variant="default" className="px-2 py-0 text-[10px]">{asset.role}</Badge></dd>
            </div>
          )}
          {category.value === SCENE && (
            <div className="grid grid-cols-[max-content_minmax(0,1fr)] items-center gap-x-2">
              <dt className="text-zinc-500">空间归属</dt>
              <dd>
                <span className={cn(
                  'inline-flex items-center rounded border px-1.5 py-0 text-[10px] font-medium',
                  parentSceneName
                    ? 'border-emerald-400/25 bg-emerald-500/10 text-emerald-200'
                    : 'border-white/[0.1] bg-white/[0.04] text-zinc-300',
                )}>
                  {parentSceneName ? `归属 · ${parentSceneName}` : '顶层 / 母场景'}
                </span>
              </dd>
            </div>
          )}
        </dl>
      </div>
    </section>
  )
}

function AssetImageGroup({
  assetId,
  group,
  baselineImageId,
  styleAnchorVisualId,
  pendingPromptDrafts,
  onOpen,
  onAdd,
  onOpenPendingDraft,
  nested = false,
}: {
  assetId: number
  group: ChapterImageGroup
  baselineImageId?: number | null
  styleAnchorVisualId?: number | null
  pendingPromptDrafts: PendingPromptDraftEntry[]
  onOpen: (group: ChapterImageGroup, image?: ChapterVisualItem) => void
  onAdd?: (group: ChapterImageGroup) => void
  onOpenPendingDraft?: (group: ChapterImageGroup, draft: PendingPromptDraftEntry) => void
  nested?: boolean
}) {
  const groupKindSet = useMemo(() => new Set(group.types.map((type) => type.value)), [group.types])
  const pendingNewDrafts = useMemo(
    () => pendingPromptDrafts.filter(
      (entry) => entry.visualId == null
        && entry.assetId === assetId
        && Boolean(entry.visualKind && groupKindSet.has(entry.visualKind)),
    ),
    [pendingPromptDrafts, assetId, groupKindSet],
  )
  const runningVisualIds = useMemo(
    () => new Set(
      pendingPromptDrafts
        .filter((entry) => entry.visualId != null && entry.status !== 'READY')
        .map((entry) => entry.visualId!),
    ),
    [pendingPromptDrafts],
  )

  const gallery = group.images.length || pendingNewDrafts.length || onAdd ? (
    <div className="grid grid-cols-[repeat(auto-fill,minmax(min(86px,100%),1fr))] gap-2 pt-2">
      {group.images.map((image) => {
        const isBaseline = baselineImageId === image.id
        const isStyleAnchor = styleAnchorVisualId === image.id
        const tileBusy = Boolean(image.busy || runningVisualIds.has(image.id))
        return (
          <button
            key={image.id}
            type="button"
            aria-label={`查看图片 ${image.label}`}
            aria-haspopup="dialog"
            onClick={() => onOpen(group, image)}
            className="group/tile flex min-w-0 cursor-pointer flex-col items-stretch gap-1 bg-transparent p-0 text-center transition-opacity hover:opacity-95"
          >
            <span
              data-baseline={isBaseline || undefined}
              className={cn(
                'relative grid aspect-[4/3] w-full place-items-center overflow-hidden rounded-lg border bg-[#0b0b0d] transition-colors',
                tileBusy
                  ? 'border-amber-400/45 bg-amber-500/[0.06] ring-1 ring-amber-400/20'
                  : isStyleAnchor
                    ? 'border-amber-400/60 ring-1 ring-amber-400/25'
                    : isBaseline
                      ? 'border-white/60 ring-1 ring-white/25'
                      : 'border-white/[0.09] group-hover/tile:border-white/35',
              )}
            >
              <ChapterAssetImage preview={image.preview} busy={tileBusy} compact />
              {isBaseline && (
                <span
                  title="基准图"
                  className="absolute left-1 top-1 z-[2] inline-flex h-[17px] w-[17px] items-center justify-center rounded bg-white text-zinc-950 shadow"
                >
                  <Star size={10} aria-hidden="true" className="fill-current" />
                </span>
              )}
              {isStyleAnchor && (
                <span
                  title="项目画风锚点"
                  className="absolute right-1 top-1 z-[2] inline-flex h-[17px] w-[17px] items-center justify-center rounded bg-amber-400 text-zinc-950 shadow"
                >
                  <Compass size={10} aria-hidden="true" />
                </span>
              )}
            </span>
            <span className="truncate text-[11px] font-medium leading-tight text-zinc-200">{image.label}</span>
            {!tileBusy && !image.preview && (
              <small className="text-[10px] leading-tight text-zinc-500">待生成</small>
            )}
          </button>
        )
      })}
      {pendingNewDrafts.map((draft) => {
        const ready = draft.status === 'READY'
        const tileLabel = draft.label?.trim() || shortVisualKindLabel(draft.visualKind)
        return (
          <div key={draft.key} className="group/pending relative flex min-w-0 flex-col items-stretch gap-1 text-center">
            <button
              type="button"
              aria-label={ready ? `查看已生成提示词 ${tileLabel}` : `正在生成提示词 ${tileLabel}`}
              title={ready ? '提示词已生成，点击继续' : '正在生成提示词，点击查看'}
              aria-haspopup="dialog"
              onClick={() => (onOpenPendingDraft ? onOpenPendingDraft(group, draft) : onAdd?.(group))}
              className="flex min-w-0 cursor-pointer flex-col items-stretch gap-1 bg-transparent p-0 text-center transition-opacity hover:opacity-95"
            >
              <span
                className={cn(
                  'relative grid aspect-[4/3] w-full place-items-center overflow-hidden rounded-lg border transition-colors',
                  ready
                    ? 'border-emerald-400/45 bg-emerald-500/[0.07] ring-1 ring-emerald-400/20'
                    : 'border-amber-400/45 bg-amber-500/[0.06] ring-1 ring-amber-400/20',
                )}
              >
                {ready ? (
                  <Sparkles size={17} aria-hidden="true" className="text-emerald-300" />
                ) : (
                  <LoaderCircle size={18} aria-hidden="true" className="animate-spin text-amber-300" />
                )}
              </span>
              <span className="truncate text-[11px] font-medium leading-tight text-zinc-200">{tileLabel}</span>
              {ready && (
                <small className="text-[10px] leading-tight text-emerald-300/90">提示词就绪</small>
              )}
            </button>
            <button
              type="button"
              aria-label={`移除待保存草稿 ${tileLabel}`}
              title="移除该草稿"
              onClick={(event) => {
                event.stopPropagation()
                clearPendingPromptDraft(draft.key, draft.runId)
              }}
              className="absolute right-1 top-1 z-[3] inline-flex h-4 w-4 cursor-pointer items-center justify-center rounded bg-black/70 text-zinc-400 opacity-0 transition-opacity hover:bg-black/90 hover:text-white group-hover/pending:opacity-100"
            >
              <X size={10} aria-hidden="true" />
            </button>
          </div>
        )
      })}
      {onAdd && (
        <button
          type="button"
          aria-label={`${group.title} 添加生成`}
          aria-haspopup="dialog"
          onClick={() => onAdd(group)}
          className="flex aspect-[4/3] min-w-0 cursor-pointer flex-col items-center justify-center gap-0.5 self-start rounded-lg border border-dashed border-white/[0.16] bg-[#101014] p-1 text-[11px] text-zinc-400 transition-colors hover:border-white/35 hover:bg-white/[0.04] hover:text-zinc-100"
        >
          <Plus size={15} aria-hidden="true" />
          <span>添加生成</span>
        </button>
      )}
    </div>
  ) : (
    <p className="pt-2 text-xs text-zinc-500">暂无图片</p>
  )

  if (nested) {
    return (
      <section className="mt-2.5 border-t border-white/[0.07] pt-2.5">
        <h4 className="flex items-center gap-1.5 text-[11px] font-medium text-zinc-400">
          <span>{group.title}</span>
        </h4>
        {gallery}
      </section>
    )
  }

  return (
    <details open className="group/section rounded-xl border border-white/[0.08] bg-[#141418] p-3">
      <summary className="flex cursor-pointer list-none items-center gap-1.5 text-[13px] font-semibold text-zinc-100">
        <ImageIcon size={14} aria-hidden="true" className="shrink-0 text-zinc-400" />
        <span>{group.title}</span>
        <small className="text-[11px] font-normal text-zinc-500">{group.images.length}</small>
        <ChevronDown
          size={14}
          aria-hidden="true"
          className="ml-auto text-zinc-500 transition-transform group-open/section:rotate-180"
        />
      </summary>
      {gallery}
      {group.sections?.map((section) => (
        <AssetImageGroup
          key={section.id}
          assetId={assetId}
          group={section}
          baselineImageId={baselineImageId}
          styleAnchorVisualId={styleAnchorVisualId}
          pendingPromptDrafts={pendingPromptDrafts}
          onOpen={onOpen}
          onAdd={onAdd}
          onOpenPendingDraft={onOpenPendingDraft}
          nested
        />
      ))}
    </details>
  )
}
