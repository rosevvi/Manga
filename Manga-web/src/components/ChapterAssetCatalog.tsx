import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { Box, ChevronDown, ChevronUp, Compass, Image as ImageIcon, Mountain, Plus, Star, UserRound, UsersRound } from 'lucide-react'
import { listChapterAssets, updateAssetVariant } from '@/api/projectAssetApi'
import { CHAPTER_ASSET_CATEGORY } from '@/constants/project'
import ChapterAssetImage from './ChapterAssetImage'
import AssetVariantDetails from './AssetVariantDetails'
import { sceneKinds } from './ScreenplayPanel'
import { defaultVariant } from './imageViewPrompt'
import { CREATIVE_PROJECT_CHANGED } from './creativeProjectEvents'
import { OPEN_CREATIVE_TASK } from './creativeTaskEvents'
import {
  chapterAssetView,
  flattenChapterImageGroups,
  type AssetVariant,
  type ChapterAssetView,
  type ChapterImageGroup,
  type ChapterVisualItem,
} from './scriptChapterAssetImages'
import WorkspaceSelect from './WorkspaceSelect'
import { Badge } from '@/components/ui/badge'
import { queryClient, queryKeys } from '@/lib/queryClient'
import { cn } from '@/lib/utils'

const ASSET_REFRESH_INTERVAL_MS = 3000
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
  variantId?: number
  selectVariant: (id: number) => void
  saveVariant: (variant: AssetVariant) => Promise<void>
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

/** 读取和选择章节资产，刷新待生成的图片。 */
export function useChapterAssetCatalog(
  accessToken: string,
  projectId: number | string,
  chapterId: number | string,
): ChapterAssetCatalogState {
  const [selection, setSelection] = useState<{ category: string; assetId: number | null }>(initialAssetSelection)
  const [selectedVariantId, selectVariant] = useState<number>()
  const [chapterAssets, setChapterAssets] = useState<any[] | null>(
    () => queryClient.getQueryData<any[]>(queryKeys.projects.chapterAssets(projectId, chapterId)) ?? null,
  )
  const [error, setError] = useState('')
  const request = useRef(0)

  const category = CHAPTER_ASSET_CATEGORIES.find((item) => item.value === selection.category)
    ?? CHAPTER_ASSET_CATEGORIES[0]

  const assets = useMemo(
    () => Object.fromEntries(
      CHAPTER_ASSET_CATEGORIES.map(({ value, kind }) => [
        value,
        (chapterAssets || [])
          .filter((item) => item.assetKind === kind)
          .map((item) => chapterAssetView(item, value)),
      ]),
    ) as Record<string, ChapterAssetView[]>,
    [chapterAssets],
  )

  const items = assets[category.value]
  const asset = items.find((item) => item.id === selection.assetId) || items[0]
  const variantId = asset && (asset.variants.find(item => item.id === selectedVariantId) ?? defaultVariant(asset) ?? asset.variants[0])?.id
  const hasPending = Boolean(chapterAssets?.some((item) => item.visuals.some((visual: any) => visual.busy)))

  const select = (value: string, assetId: number | null = null) => setSelection({ category: value, assetId })

  const refresh = useCallback(async () => {
    const stamp = ++request.current
    try {
      const result = await queryClient.fetchQuery({
        queryKey: queryKeys.projects.chapterAssets(projectId, chapterId),
        queryFn: () => listChapterAssets(accessToken, projectId, chapterId),
        staleTime: 0,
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
    void refresh()
    const onProjectChange = (event: Event) => {
      const detail = (event as CustomEvent).detail
      if (String(detail?.projectId) === String(projectId)) void refresh()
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

  const saveVariant = async (variant: AssetVariant) => {
    if (!asset) return
    const saved = await updateAssetVariant(accessToken, projectId, asset.id, variant)
    const updated = queryClient.setQueryData<any[]>(queryKeys.projects.chapterAssets(projectId, chapterId), rows =>
      rows?.map(row => row.id === asset.id
        ? { ...row, variants: row.variants.map((item: AssetVariant) => item.id === saved.id ? saved : item) }
        : row))
    if (updated) setChapterAssets(updated)
  }

  return { category, assets, items, asset, variantId, selectVariant, saveVariant, select, refresh, ready: chapterAssets !== null, error, setError }
}

interface ChapterAssetCatalogProps {
  catalog: ChapterAssetCatalogState
  sceneNameById?: Map<number, string>
  styleAnchorVisualId?: number | null
  onOpen: (group: ChapterImageGroup, image?: ChapterVisualItem) => void
  onAddImage?: (group: ChapterImageGroup) => void
  children?: ReactNode
}

/** 统一的章节资产展示（参考图风格：简洁胶囊分类切换 + 纯黑缩略图卡片）。 */
export default function ChapterAssetCatalog({
  catalog,
  sceneNameById,
  styleAnchorVisualId,
  onOpen,
  onAddImage,
  children,
}: ChapterAssetCatalogProps) {
  const { category, asset, items, select, ready, error, refresh } = catalog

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
          {catalog.variantId && <AssetVariantDetails
            key={catalog.variantId} asset={asset} variantId={catalog.variantId}
            onSelect={catalog.selectVariant} onSave={catalog.saveVariant}
          />}
          {asset.groups.map((group) => (
            <AssetImageGroup
              key={`${asset.id}-${group.id}`}
              group={group}
              baselineImageId={asset.primaryVisualId}
              styleAnchorVisualId={styleAnchorVisualId}
              onOpen={onOpen}
              onAdd={onAddImage}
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
            <dd className="min-w-0 break-words font-medium text-zinc-100">
              {asset.name}
              {asset.roleImportance && <span className="ml-1.5 text-zinc-400">{asset.roleImportance === 'PRIMARY' ? '主要' : '次要'}</span>}
              {asset.sceneRealityType && <span className="ml-1.5 text-zinc-400">{sceneKinds[asset.sceneRealityType as keyof typeof sceneKinds]}</span>}
            </dd>
          </div>
          {asset.aliases.length > 0 && <div className="grid grid-cols-[max-content_minmax(0,1fr)] gap-x-2">
            <dt className="text-zinc-500">别名</dt>
            <dd className="min-w-0 break-words text-zinc-300">{asset.aliases.join('、')}</dd>
          </div>}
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
  group,
  baselineImageId,
  styleAnchorVisualId,
  onOpen,
  onAdd,
  nested = false,
}: {
  group: ChapterImageGroup
  baselineImageId?: number | null
  styleAnchorVisualId?: number | null
  onOpen: (group: ChapterImageGroup, image?: ChapterVisualItem) => void
  onAdd?: (group: ChapterImageGroup) => void
  nested?: boolean
}) {
  const gallery = group.images.length || onAdd ? (
    <div className="grid grid-cols-[repeat(auto-fill,minmax(min(86px,100%),1fr))] gap-2 pt-2">
      {group.images.map((image) => {
        const isBaseline = baselineImageId === image.id
        const isStyleAnchor = styleAnchorVisualId === image.id
        const tileBusy = Boolean(image.busy)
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
          group={section}
          baselineImageId={baselineImageId}
          styleAnchorVisualId={styleAnchorVisualId}
          onOpen={onOpen}
          onAdd={onAdd}
          nested
        />
      ))}
    </details>
  )
}
