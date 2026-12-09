import { useEffect, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { BookOpen, FileText, Plus } from 'lucide-react'
import { createManualRun } from '@/api/creativeRunApi'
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
import { CREATIVE_OPERATION, CREATIVE_PERMISSION, CREATIVE_RESOURCE } from '@/constants/creative'
import ChapterAssetCatalog, {
  CHAPTER_ASSET_CATEGORIES,
  useChapterAssetCatalog,
  type ChapterAssetCategory,
} from './ChapterAssetCatalog'
import ChapterAssetImage from './ChapterAssetImage'
import ChapterAssetExtractionStatus from './ChapterAssetExtractionStatus'
import ChapterAssetEditor from './ChapterAssetEditor'
import { openCreativeTask } from './creativeTaskEvents'
import type { PendingPromptDraftEntry } from './pendingPromptDraftStore'
import ScriptAssetDrawer from './ScriptAssetDrawer'
import {
  flattenChapterImageGroups,
  type ChapterAssetView,
  type ChapterImageGroup,
  type ChapterVisualItem,
} from './scriptChapterAssetImages'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

interface ScriptChapterWorkspaceProps {
  chapter: any
  project: any
  projectId: number | string
  accessToken: string
  sourcePanel?: ReactNode
  onOpenSource: () => void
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
  onOpenSource,
  onShowAssets,
  mobileView = 'content',
}: ScriptChapterWorkspaceProps) {
  const { i18n } = useTranslation()
  const locale = i18n.language
  const [detail, setDetail] = useState<{
    assetId: number
    groupId: string
    imageId?: number
    draftSlotId?: string
    initialKind?: string
    initialLabel?: string
  } | null>(null)
  const [editor, setEditor] = useState<{ category: ChapterAssetCategory; asset?: ChapterAssetView } | null>(null)
  const [modelOptions, setModelOptions] = useState<any[]>([])
  const [modelError, setModelError] = useState('')

  const catalog = useChapterAssetCatalog(accessToken, projectId, chapter.id)
  const { category, assets, items, asset, select, refresh, setError } = catalog
  const detailAsset = detail ? items.find((item) => item.id === detail.assetId) : undefined
  const detailGroup = detailAsset
    ? flattenChapterImageGroups(detailAsset.groups).find((item) => item.id === detail?.groupId)
    : undefined
  const detailImage = detailGroup?.images.find((item) => item.id === detail?.imageId)

  const coverUrl = project?.coverPreviewUrl || project?.coverUrl
  const synopsis = chapter.synopsis?.trim()
  const updated = Date.parse(chapter.updatedAt)

  useEffect(() => {
    if (!detail) return undefined
    let active = true
    listImageGenerationOptions(accessToken)
      .then((result) => {
        if (active) {
          setModelOptions(result)
          setModelError('')
        }
      })
      .catch((failure: Error) => {
        if (active) setModelError(failure.message)
      })
    return () => { active = false }
  }, [accessToken, detail])

  const chooseAsset = (value: string, assetId: number) => {
    select(value, assetId)
    onShowAssets()
  }

  const openImage = (group: ChapterImageGroup, image?: ChapterVisualItem) => {
    if (!asset) return
    setDetail(
      image
        ? { assetId: asset.id, groupId: group.id, imageId: image.id }
        : { assetId: asset.id, groupId: group.id, draftSlotId: globalThis.crypto.randomUUID() },
    )
  }

  const openPendingDraft = (group: ChapterImageGroup, draft: PendingPromptDraftEntry) => {
    if (!asset) return
    setDetail({
      assetId: asset.id,
      groupId: group.id,
      draftSlotId: draft.slotId ?? undefined,
      initialKind: draft.visualKind ?? undefined,
      initialLabel: draft.label ?? undefined,
    })
  }

  const saveAsset = async (fields: Record<string, string>) => {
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
    await refresh()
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
        (item: any) => item.assetKind === editor.category.kind
          && !assets[editor.category.value].some((linked) => linked.id === item.id),
      )
      .map((item: any) => ({ value: item.id, label: item.displayName }))
  }

  const startGeneration = (visualId: number) => createManualRun(accessToken, {
    requestId: globalThis.crypto.randomUUID(),
    projectId,
    operationType: CREATIVE_OPERATION.GENERATE_ASSET_IMAGE,
    target: { resourceType: CREATIVE_RESOURCE.ASSET_VISUAL, resourceId: visualId },
    permissionPolicy: CREATIVE_PERMISSION.PROPOSE_CHANGES,
    instruction: '生成资产图片',
  })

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
        {sourcePanel || (
          <section
            aria-label="章节概览"
            className="flex min-w-0 flex-1 flex-col gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4 lg:min-h-0 lg:overflow-y-auto lg:overscroll-contain"
          >
            <header className="flex flex-wrap items-center justify-between gap-2.5 border-b border-white/[0.08] pb-3">
              <div className="min-w-0 space-y-0.5">
                <h2 className="truncate text-lg font-semibold text-zinc-50">{chapter.title}</h2>
                {Number.isFinite(updated) && (
                  <time dateTime={chapter.updatedAt} className="block text-[11px] text-zinc-500">
                    更新于 {new Date(updated).toLocaleString(locale, { dateStyle: 'short', timeStyle: 'short' })}
                  </time>
                )}
              </div>
              <Button variant="secondary" size="sm" onClick={onOpenSource}>
                <FileText size={14} aria-hidden="true" />
                <span>查看原文</span>
              </Button>
            </header>

            <ChapterAssetExtractionStatus
              accessToken={accessToken}
              projectId={projectId}
              chapterId={chapter.id}
              onComplete={refresh}
            />

            <section className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#151519] p-3.5">
              <h3 className="flex items-center gap-1.5 border-b border-white/[0.07] pb-2 text-[13px] font-semibold text-zinc-100">
                <BookOpen size={14} aria-hidden="true" className="text-zinc-400" />
                <span>章节概要</span>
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

            {/* 还原原版 2 列卡片网格：主要角色 / 场景并排，道具在下 */}
            <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
              {CHAPTER_ASSET_CATEGORIES.map((item) => (
                <OverviewAssetList
                  key={item.value}
                  category={item}
                  items={assets[item.value]}
                  onSelect={chooseAsset}
                  onAdd={() => setEditor({ category: item })}
                />
              ))}
            </div>
          </section>
        )}
      </div>

      <aside
        aria-label="章节资产"
        className={`${hideAssetsOnMobile} min-w-0 rounded-2xl border border-white/[0.08] bg-[#111113] p-3 lg:h-full lg:min-h-0 lg:overflow-y-auto lg:overscroll-contain`}
      >
        <ChapterAssetCatalog
          catalog={catalog}
          onOpen={openImage}
          onAddImage={openImage}
          onOpenPendingDraft={openPendingDraft}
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
                  void linkAsset(asset.id, false).catch((failure: Error) => setError(failure.message))
                }}
              >
                移出本章
              </Button>
            )}
          </div>
        </ChapterAssetCatalog>
      </aside>

      {detailAsset && detailGroup && (
        <ScriptAssetDrawer
          key={detail?.imageId || (detail?.draftSlotId ? `slot:${detail.draftSlotId}` : detailGroup.id)}
          asset={detailAsset}
          group={detailGroup}
          image={detailImage}
          draftSlotId={detail?.draftSlotId}
          initialVisualKind={detail?.initialKind}
          initialLabel={detail?.initialLabel}
          assets={items}
          modelOptions={modelOptions}
          modelError={modelError}
          accessToken={accessToken}
          projectId={projectId}
          chapterId={chapter.id}
          onSave={(assetId, visualId, payload) => saveAssetVisual(accessToken, projectId, assetId, visualId, payload)}
          onBaseline={updatePrimary}
          onDelete={removeVisual}
          onGenerate={startGeneration}
          onClose={(savedAssetId, run) => {
            setDetail(null)
            if (savedAssetId) {
              chooseAsset(category.value, savedAssetId)
              void refresh()
            }
            if (run) openCreativeTask(run.runId, projectId)
          }}
        />
      )}

      {editor && (
        <ChapterAssetEditor
          category={editor.category}
          asset={editor.asset}
          loadAvailable={availableAssets}
          onSave={saveAsset}
          onAttach={(id) => linkAsset(id, true)}
          onClose={() => setEditor(null)}
        />
      )}
    </>
  )
}

function OverviewAssetList({
  category,
  items,
  onSelect,
  onAdd,
}: {
  category: ChapterAssetCategory
  items: ChapterAssetView[]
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
