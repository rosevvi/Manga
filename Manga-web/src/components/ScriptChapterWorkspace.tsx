import ScreenplayPanel from './ScreenplayPanel'
import ScreenplayDialog from './ScreenplayDialog'
import ScreenplayHistory from './ScreenplayHistory'
import ScreenplayProgress from './ScreenplayProgress'
import { screenplayPolling, screenplayStatus } from './screenplayState'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { screenplayApi, type ChapterProduction } from '@/api/screenplayApi'
import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { BookOpen, Compass, History, Pencil, Plus, RotateCcw, Sparkles } from 'lucide-react'
import { generateAssetImage } from '@/api/creativeRunApi'
import { getWorldVisualBible } from '@/api/worldVisualBibleApi'
import { getErrorMessage } from '@/lib/errors'
import { queryKeys } from '@/lib/queryClient'
import { toast } from '@/stores/toastStore'
import type {
  ImageGenerationModelOption,
  ProjectSummary,
  ScriptWorkspaceChapter,
} from '@/types/project'
import { countFilledWorldBibleSections, type WorldVisualBibleResponse } from '@/types/worldVisualBible'
import {
  createProjectAsset,
  deleteAssetVisual,
  listProjectAssets,
  saveAssetVisual,
  setAssetPrimaryVisual,
  setChapterAsset,
  updateProjectAsset,
} from '@/api/projectAssetApi'
import { listImageGenerationOptions } from '@/api/generationApi'
import ChapterAssetCatalog, {
  CHAPTER_ASSET_CATEGORIES,
  useChapterAssetCatalog,
  type ChapterAssetCategory,
} from './ChapterAssetCatalog'
import ChapterAssetImage from './ChapterAssetImage'
import ChapterAssetExtractionStatus, { useChapterExtraction } from './ChapterAssetExtractionStatus'
import ChapterAssetEditor from './ChapterAssetEditor'
import ScriptAssetDrawer from './ScriptAssetDrawer'
import WorldVisualBibleDrawer from './WorldVisualBibleDrawer'
import { CREATIVE_PROJECT_CHANGED } from './creativeProjectEvents'
import { useWorkspaceConfirm } from './WorkspaceConfirmDialog'
import {
  flattenChapterImageGroups,
  type ChapterAssetView,
  type ChapterImageGroup,
  type ChapterVisualItem,
} from './scriptChapterAssetImages'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

const chapterTabs = [
  ['overview', '概览'],
  ['source', '原文'],
  ['optimized', '优化剧本'],
] as const
export type ScriptView = typeof chapterTabs[number][0]

interface ScriptChapterWorkspaceProps {
  chapter: ScriptWorkspaceChapter
  project?: ProjectSummary | null
  projectId: number | string
  accessToken: string
  sourcePanel?: (readOnly: boolean) => ReactNode
  view: ScriptView
  onViewChange: (view: ScriptView) => void
  editingSource: boolean
  onProductionChanged: () => void
  onShowAssets: () => void
  mobileView?: string
}

/** 章节概要与资产工作区共享当前选中的对象，图片详情按需展开（Obsidian 纯黑三栏中的中栏与右栏）。 */
export default function ScriptChapterWorkspace({
  chapter,
  project,
  projectId,
  accessToken,
  sourcePanel,
  view,
  onViewChange,
  editingSource,
  onProductionChanged,
  onShowAssets,
  mobileView = 'content',
}: ScriptChapterWorkspaceProps) {
  const { i18n } = useTranslation()
  const locale = i18n.language
  const [detail, setDetail] = useState<{
    assetId: number
    groupId: string
    imageId?: number
  } | null>(null)
  const [editor, setEditor] = useState<{
    category: ChapterAssetCategory
    asset?: ChapterAssetView
  } | null>(null)
  const [modelOptions, setModelOptions] = useState<ImageGenerationModelOption[]>([])
  const [modelError, setModelError] = useState('')
  const [worldBible, setWorldBible] = useState<WorldVisualBibleResponse | null>(null)
  const [worldBibleOpen, setWorldBibleOpen] = useState(false)

  const catalog = useChapterAssetCatalog(accessToken, projectId, chapter.id)
  const { category, assets, items, asset, select, refresh, setError } = catalog
  const editingAsset = editor?.asset && (assets[editor.category.value].find(item => item.id === editor.asset?.id) ?? editor.asset)

  const loadWorldBible = useCallback(async () => {
    try {
      const data = await getWorldVisualBible(accessToken, projectId)
      setWorldBible(data)
    } catch {
      // 圣经加载失败不阻塞主剧本编辑体验
    }
  }, [accessToken, projectId])

  useEffect(() => {
    void loadWorldBible()
    const onProjectChanged = (event: Event) => {
      const eventDetail = (event as CustomEvent).detail
      if (String(eventDetail?.projectId) === String(projectId)) {
        void loadWorldBible()
      }
    }
    window.addEventListener(CREATIVE_PROJECT_CHANGED, onProjectChanged)
    return () => window.removeEventListener(CREATIVE_PROJECT_CHANGED, onProjectChanged)
  }, [projectId, loadWorldBible])

  const sceneNameById = useMemo(() => {
    const map = new Map<number, string>()
    for (const scene of worldBible?.sceneTopology ?? []) {
      map.set(scene.assetId, scene.displayName)
    }
    for (const scene of assets.scenes ?? []) {
      if (!map.has(scene.id)) map.set(scene.id, scene.name)
    }
    return map
  }, [worldBible?.sceneTopology, assets.scenes])

  const parentSceneOptions = useMemo(
    () => [...sceneNameById.entries()].map(([id, name]) => ({ value: String(id), label: name })),
    [sceneNameById],
  )
  const bibleFilledCount = useMemo(() => countFilledWorldBibleSections(worldBible?.bible), [worldBible?.bible])
  const detailAsset = detail ? items.find((item) => item.id === detail.assetId) : undefined
  const detailGroup = detailAsset
    ? flattenChapterImageGroups(detailAsset.groups).find((item) => item.id === detail?.groupId)
    : undefined
  const detailImage = detailGroup?.images.find((item) => item.id === detail?.imageId)

  const coverUrl = project?.coverPreviewUrl || project?.coverUrl
  const client = useQueryClient()
  const confirm = useWorkspaceConfirm()
  const [dialog, setDialog] = useState<{ original: ChapterProduction; edit: boolean } | null>(null)
  const [historyVersion, setHistoryVersion] = useState<number | null>(null)
  const api = screenplayApi(accessToken, projectId, chapter.id)
  const screenplayKey = ['projects', 'screenplay', String(projectId), chapter.id, chapter.revision]
  const screenplay = useQuery({
    queryKey: screenplayKey,
    queryFn: ({ signal }) => api.get(signal),
    refetchInterval: query => query.state.status === 'error' ? false : screenplayPolling(query.state.data),
    refetchOnMount: 'always',
  })
  const change = useMutation({
    mutationFn: api.update,
    onMutate: () => client.cancelQueries({ queryKey: screenplayKey }),
    onSuccess: (data, request) => {
      client.setQueryData(screenplayKey, data)
      setDialog(null)
      setHistoryVersion(null)
      if (!editingSource) onViewChange(request.action === 'original' ? 'source' : 'optimized')
      if (request.action === 'save') toast.success('已保存并使用优化稿')
      if (request.action === 'restore') toast.success(`已恢复为新稿 v${data.editionNumber}`)
    },
    onError: error => {
      if (!dialog) toast.error(getErrorMessage(error))
      void screenplay.refetch()
    },
  })
  const production = screenplay.data
  const extraction = useChapterExtraction(accessToken, projectId, chapter.id, !!production?.ready, refresh)
  const status = production && screenplayStatus(production)
  const processing = status === 'PENDING' || status === 'RUNNING'
  const editable = production?.canEdit && !screenplay.isError
  const disabled = editingSource || processing || change.isPending
  const script = production?.script
  const analysisCurrent = production?.analysis.status === 'COMPLETED'
  const current = analysisCurrent && production.scriptCurrent
  const optimized = current && production.ready && production.mode === 'OPTIMIZED'
  const synopsis = (optimized && script?.synopsis?.trim()) || (analysisCurrent && production.summary?.trim()) || chapter.synopsis?.trim()
  const previousVersion = useRef<number | null>(null)
  useEffect(() => {
    if (!production) return
    const last = previousVersion.current
    previousVersion.current = production.version
    if (last !== null && last !== production.version && !processing) {
      onProductionChanged()
      void client.invalidateQueries({ queryKey: queryKeys.projects.overview(projectId) })
    }
  }, [client, production, processing, projectId, onProductionChanged])

  const openDialog = (edit: boolean) => {
    change.reset()
    if (production) setDialog({ original: production, edit })
  }
  const useOriginal = async () => {
    if (!production || !(await confirm({
      title: '按原文制作？',
      message: '资产识别将使用本章原文。已生成的优化稿会保留。',
      confirmLabel: '使用原文',
    }))) return
    change.mutate({ action: 'original', expectedVersion: production.version })
  }
  const updated = chapter.updatedAt ? Date.parse(chapter.updatedAt) : Number.NaN
  const detailOpen = Boolean(detail)

  useEffect(() => {
    if (!detailOpen) return undefined
    let active = true
    listImageGenerationOptions(accessToken)
      .then((result) => {
        if (active) {
          setModelOptions(result)
          setModelError('')
        }
      })
      .catch((failure: unknown) => {
        if (active) setModelError(getErrorMessage(failure))
      })
    return () => { active = false }
  }, [accessToken, detailOpen])

  const chooseAsset = (value: string, assetId: number) => {
    select(value, assetId)
    onShowAssets()
  }

  const openImage = (group: ChapterImageGroup, image?: ChapterVisualItem) => {
    if (!asset) return
    setDetail(
      image
        ? { assetId: asset.id, groupId: group.id, imageId: image.id }
        : { assetId: asset.id, groupId: group.id },
    )
  }

  const saveAsset = async (fields: Record<string, unknown>) => {
    if (!editor) return
    let id = editor.asset?.id
    if (id) {
      await updateProjectAsset(accessToken, projectId, id, fields)
    } else {
      ({ id } = await createProjectAsset(accessToken, projectId, {
        fields,
        assetKind: editor.category.kind,
        chapterId: chapter.id,
      }))
    }
    await Promise.all([refresh(), loadWorldBible()])
    if (id) chooseAsset(editor.category.value, id)
  }

  const linkAsset = async (id: number | string, attached: boolean) => {
    await setChapterAsset(accessToken, projectId, chapter.id, id, attached)
    await refresh()
    if (attached && editor) chooseAsset(editor.category.value, Number(id))
  }

  const availableAssets = async () => {
    if (!editor) return []
    const all = await listProjectAssets(accessToken, projectId)
    return all
      .filter(
        (item) => item.assetKind === editor.category.kind
          && !assets[editor.category.value].some((linked) => linked.id === item.id),
      )
      .map((item) => ({ value: item.id, label: item.displayName }))
  }

  const updatePrimary = async (assetId: number, visualId: number) => {
    await setAssetPrimaryVisual(accessToken, projectId, assetId, visualId)
    await refresh()
  }

  const removeVisual = (assetId: number, visualId: number) =>
    deleteAssetVisual(accessToken, projectId, assetId, visualId)

  const hideContentOnMobile = mobileView !== 'content' ? 'hidden lg:flex' : 'flex'
  const hideAssetsOnMobile = mobileView !== 'assets' ? 'hidden lg:block' : 'block'

  return (
    <>
      <div className={`${hideContentOnMobile} min-w-0 flex-col lg:h-full lg:min-h-0 lg:overflow-hidden`}>
        <section
          aria-label="章节剧本"
          className="flex min-w-0 flex-1 flex-col gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4 lg:min-h-0 lg:overflow-y-auto lg:overscroll-contain"
        >
          <header className="flex flex-wrap items-center justify-between gap-2.5 border-b border-white/[0.08] pb-3">
            <div className="min-w-0 space-y-0.5">
              <h2 className="truncate text-lg font-semibold text-zinc-50">{chapter.title}</h2>
              {Number.isFinite(updated) && chapter.updatedAt && (
                <time dateTime={chapter.updatedAt} className="block text-[11px] text-zinc-500">
                  更新于 {new Date(updated).toLocaleString(locale, { dateStyle: 'short', timeStyle: 'short' })}
                </time>
              )}
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Button
                variant="outline"
                size="sm"
                onClick={() => setWorldBibleOpen(true)}
                className={cn(
                  'border-white/[0.1] text-zinc-200 hover:border-amber-400/35 hover:text-amber-100',
                  bibleFilledCount > 0 && 'border-amber-400/25 bg-amber-500/[0.06]',
                )}
              >
                <Compass size={14} aria-hidden="true" className={bibleFilledCount > 0 ? 'text-amber-300' : 'text-zinc-400'} />
                <span>世界美术圣经</span>
                {bibleFilledCount > 0 && (
                  <span className="rounded bg-amber-500/20 px-1 py-0.5 text-[10px] font-medium text-amber-200">
                    {bibleFilledCount}/5
                  </span>
                )}
              </Button>
              {editable && <ChapterAssetExtractionStatus task={extraction} version={production.version}
                disabled={disabled || !production.ready} />}
            </div>
          </header>

          {screenplay.isError ? (
            <div role="alert" className="flex flex-wrap items-center justify-between gap-2 text-xs text-red-300">
              {getErrorMessage(screenplay.error)}
              <Button size="sm" variant="secondary" onClick={() => void screenplay.refetch()}>重新读取进度</Button>
            </div>
          ) : production ? (
            <ScreenplayProgress state={production} attempt={extraction.attempt} />
          ) : <p role="status" className="text-xs text-zinc-400">正在读取制作进度…</p>}

          <div className="flex flex-wrap items-center justify-between gap-2">
            <div role="tablist" aria-label="剧本视图" className="flex rounded-lg bg-black/30 p-1">
              {chapterTabs.map(([key, label]) => (
                <button type="button" key={key} role="tab" aria-selected={view === key}
                  onClick={() => onViewChange(key)}
                  className={cn('cursor-pointer rounded-md px-3 py-1.5 text-xs font-medium transition-colors',
                    view === key ? 'bg-white/10 text-zinc-50' : 'text-zinc-400 hover:text-zinc-200')}>
                  {label}
                </button>
              ))}
            </div>
            {editable && !processing && (
              <div className="flex flex-wrap gap-1">
                {production.mode !== 'ORIGINAL' && (
                  <Button size="sm" variant="ghost" disabled={disabled} onClick={() => void useOriginal()}>按原文制作</Button>
                )}
                {!optimized && current && script && (
                  <Button size="sm" variant="outline" disabled={disabled}
                    onClick={() => change.mutate({ action: 'save', expectedVersion: production.version, script })}>
                    {status === 'FAILED' ? '恢复上次优化稿' : '使用优化稿'}
                  </Button>
                )}
                {status === 'FAILED' && !production.edited ? (
                  <Button size="sm" variant="secondary" disabled={disabled}
                    onClick={() => change.mutate({ action: 'render', expectedVersion: production.version })}>
                    <RotateCcw size={14} />重试失败阶段
                  </Button>
                ) : status !== 'BLOCKED' && (
                  <Button size="sm" variant="secondary" disabled={disabled} onClick={() => openDialog(false)}>
                    <Sparkles size={14} />
                    {status === 'STALE' ? '更新剧本' : status === 'FAILED' ? '重试失败阶段' : script ? '重新优化' : '优化剧本'}
                  </Button>
                )}
              </div>
            )}
          </div>
          {view === 'source' ? sourcePanel?.(!editable) : view === 'optimized' ? (
            script ? (
              <>
                <div className="flex flex-wrap items-center gap-2 text-xs text-zinc-400">
                  <span className="mr-auto">{script.scenes.length} 场 · {optimized ? '当前制作稿' : processing ? '更新前的稿件' : '未用于当前制作'}</span>
                  {production.editionNumber > 1 && (
                    <Button size="sm" variant="ghost" onClick={() => setHistoryVersion(production.version)}>
                      <History size={13} />历史稿
                    </Button>
                  )}
                  {editable && current && (
                    <Button size="sm" variant="outline" disabled={disabled} onClick={() => openDialog(true)}>
                      <Pencil size={13} />编辑优化稿
                    </Button>
                  )}
                </div>
                <ScreenplayPanel script={script} />
              </>
            ) : (
              <div role="status" className="rounded-xl border border-dashed border-white/10 px-4 py-12 text-center text-xs text-zinc-400">
                {processing ? '优化完成后将在这里显示剧本。' : '暂无优化稿'}
              </div>
            )
          ) : (
            <>
              <section className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#151519] p-3.5">
                <h3 className="flex items-center gap-1.5 border-b border-white/[0.07] pb-2 text-[13px] font-semibold text-zinc-100">
                  <BookOpen size={14} aria-hidden="true" className="text-zinc-400" />
                  <span>章节概要</span>
                  {optimized && <span className="ml-auto text-[11px] font-normal text-zinc-400">来自优化剧本</span>}
                </h3>
                <div className="grid grid-cols-[clamp(90px,22%,150px)_minmax(0,1fr)] items-start gap-3">
                  <div className="relative grid aspect-[4/3] w-full place-items-center overflow-hidden rounded-lg border border-white/[0.08] bg-[#0b0b0d]">
                    <ChapterAssetImage preview={coverUrl ? { src: coverUrl } : null} alt="项目封面" />
                  </div>
                  <dl className="min-w-0 space-y-1.5 text-xs leading-relaxed">
                    <div className="grid grid-cols-[max-content_minmax(0,1fr)] gap-x-2.5">
                      <dt className="text-zinc-500">章节名称</dt>
                      <dd className="min-w-0 break-words font-medium text-zinc-100">{chapter.title}</dd>
                    </div>
                    <div className="grid grid-cols-[max-content_minmax(0,1fr)] gap-x-2.5">
                      <dt className="text-zinc-500">章节摘要</dt>
                      <dd className="min-w-0 whitespace-pre-wrap break-words text-zinc-300">
                        {synopsis || '暂无章节摘要'}
                      </dd>
                    </div>
                  </dl>
                </div>
              </section>

              <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                {CHAPTER_ASSET_CATEGORIES.map((item) => (
                  <OverviewAssetList
                    key={item.value}
                    category={item}
                    items={assets[item.value]}
                    sceneNameById={sceneNameById}
                    onSelect={chooseAsset}
                    onAdd={() => setEditor({ category: item })}
                  />
                ))}
              </div>
            </>
          )}
        </section>
      </div>

      <aside
        aria-label="章节资产"
        className={`${hideAssetsOnMobile} min-w-0 rounded-2xl border border-white/[0.08] bg-[#111113] p-3 lg:h-full lg:min-h-0 lg:overflow-y-auto lg:overscroll-contain`}
      >
        <ChapterAssetCatalog
          catalog={catalog}
          sceneNameById={sceneNameById}
          styleAnchorVisualId={worldBible?.styleAnchorVisualId}
          onOpen={openImage}
          onAddImage={openImage}
        >
          <div className="flex flex-wrap gap-1.5">
            <Button variant="secondary" size="sm" onClick={() => setEditor({ category })}>
              <Plus size={13} />
              <span>添加{category.label}</span>
            </Button>
            {asset && (
              <Button variant="outline" size="sm" onClick={() => setEditor({ category, asset })}>
                编辑资料
              </Button>
            )}
            {asset && (
              <Button
                variant="ghost"
                size="sm"
                className="hover:bg-red-500/12 hover:text-red-300"
                onClick={() => {
                  void linkAsset(asset.id, false).catch((failure: unknown) => setError(getErrorMessage(failure)))
                }}
              >
                移出本章
              </Button>
            )}
          </div>
        </ChapterAssetCatalog>
      </aside>

      {dialog && <ScreenplayDialog original={dialog.original} edit={dialog.edit} busy={change.isPending}
        error={change.error ? getErrorMessage(change.error) : ''}
        onChange={change.mutate} onClose={() => setDialog(null)} />}

      {historyVersion !== null && production && (
        <ScreenplayHistory api={api} chapterId={chapter.id} state={production} busy={change.isPending}
          disabled={disabled || !editable || historyVersion !== production.version}
          onRestore={editionId => change.mutate({ action: 'restore', editionId, expectedVersion: historyVersion })}
          onClose={() => setHistoryVersion(null)} />
      )}

      {detailAsset && detailGroup && (
        <ScriptAssetDrawer
          initialVariantId={catalog.variantId}
          key={detail?.imageId || detailGroup.id}
          asset={detailAsset}
          group={detailGroup}
          image={detailImage}
          assets={items}
          projectAspectRatio={project?.aspectRatio}
          modelOptions={modelOptions}
          modelError={modelError}
          accessToken={accessToken}
          projectId={projectId}
          onSave={(assetId, visualId, payload) => saveAssetVisual(accessToken, projectId, assetId, visualId, payload)}
          onBaseline={updatePrimary}
          onStyleAnchorChanged={setWorldBible}
          onDelete={removeVisual}
          onGenerate={id => generateAssetImage(accessToken, projectId, id)}
          onClose={(savedAssetId, run) => {
            setDetail(null)
            if (savedAssetId) {
              chooseAsset(category.value, savedAssetId)
              void refresh()
            }
            if (run) toast.success('图片生成任务已提交，成功后自动设为当前版本')
          }}
        />
      )}

      {editor && (
        <ChapterAssetEditor
          category={editor.category}
          asset={editingAsset}
          parentSceneOptions={parentSceneOptions}
          loadAvailable={availableAssets}
          onSave={saveAsset}
          onAttach={(id) => linkAsset(id, true)}
          onClose={() => setEditor(null)}
        />
      )}

      {worldBibleOpen && (
        <WorldVisualBibleDrawer
          accessToken={accessToken}
          projectId={projectId}
          initialData={worldBible}
          onUpdated={(next) => {
            setWorldBible(next)
            void refresh()
          }}
          onClose={() => setWorldBibleOpen(false)}
        />
      )}
    </>
  )
}

function OverviewAssetList({
  category,
  items,
  sceneNameById,
  onSelect,
  onAdd,
}: {
  category: ChapterAssetCategory
  items: ChapterAssetView[]
  sceneNameById?: Map<number, string>
  onSelect: (categoryValue: string, assetId: number) => void
  onAdd: () => void
}) {
  const Icon = category.icon
  const isScene = category.value === 'scenes'
  return (
    <section className="min-w-0 space-y-2.5 rounded-xl border border-white/[0.08] bg-[#151519] p-3">
      <div className="flex items-center gap-1.5">
        <h3 className="flex items-center gap-1.5 text-[13px] font-semibold text-zinc-100">
          <Icon size={14} aria-hidden="true" className="shrink-0 text-zinc-400" />
          <span>{category.overviewTitle}</span>
          <small className="text-[11px] font-normal text-zinc-500">{items.length}</small>
        </h3>
        <Button
          variant="ghost"
          size="icon"
          aria-label={`添加${category.label}`}
          onClick={onAdd}
          className="ml-auto h-6 w-6"
        >
          <Plus size={13} />
        </Button>
      </div>

      {items.length ? (
        <div
          className="grid grid-cols-[repeat(auto-fill,minmax(min(64px,100%),1fr))] gap-2"
          data-category={category.value}
        >
          {items.map((item) => (
            <button
              key={item.id}
              type="button"
              aria-label={`查看${category.label} ${item.name}`}
              onClick={() => onSelect(category.value, item.id)}
              className="group flex min-w-0 cursor-pointer flex-col items-stretch gap-1 bg-transparent p-0 text-center transition-opacity hover:opacity-95"
            >
              <span
                className={cn(
                  'relative grid w-full place-items-center overflow-hidden rounded-lg border transition-colors',
                  isScene ? 'aspect-[4/3]' : 'aspect-square',
                  item.generating
                    ? 'border-amber-400/45 bg-amber-500/[0.06] ring-1 ring-amber-400/20'
                    : 'border-white/[0.09] bg-[#0b0b0d] group-hover:border-white/35',
                )}
              >
                <ChapterAssetImage preview={item.preview} busy={item.generating} compact />
              </span>
              <strong className="truncate text-[11px] font-medium leading-tight text-zinc-200">{item.name}</strong>
              {item.generating ? (
                <small className="truncate text-[10px] leading-tight text-amber-300">生成中…</small>
              ) : item.role ? (
                <small className="truncate text-[10px] leading-tight text-zinc-500">{item.role}</small>
              ) : isScene && item.parentAssetId && sceneNameById?.get(item.parentAssetId) ? (
                <small className="truncate text-[10px] leading-tight text-emerald-300/80">
                  {sceneNameById.get(item.parentAssetId)}
                </small>
              ) : null}
            </button>
          ))}
        </div>
      ) : (
        <p className="py-1 text-xs text-zinc-500">暂无{category.label}</p>
      )}
    </section>
  )
}
