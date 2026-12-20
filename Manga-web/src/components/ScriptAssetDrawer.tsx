import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import {
  Compass,
  Copy,
  Image as ImageIcon,
  LoaderCircle,
  Maximize2,
  Plus,
  RotateCw,
  Star,
  Trash2,
  UserRound,
  X,
} from 'lucide-react'
import { listProjectReferenceVisuals } from '@/api/projectAssetApi'
import { PROMPT_DRAFT_FIELD, PROMPT_LANGUAGE, type PromptLanguage } from '@/api/promptDraftApi'
import { getWorldVisualBible, setProjectStyleAnchor } from '@/api/worldVisualBibleApi'
import { toast } from '@/stores/toastStore'
import {
  ASSET_REFERENCE_ROLE_META,
  buildAutoRecommendedReferences,
  nextReferenceRole,
  resolveRecommendedImageSize,
  type AssetVisualReferenceItem,
  type ProjectReferenceVisualOption,
  type WorldVisualBibleResponse,
} from '@/types/worldVisualBible'
import ChapterAssetImage from './ChapterAssetImage'
import { shortVisualKindLabel } from './ChapterAssetCatalog'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import ImageLightboxDialog from './ImageLightboxDialog'
import ModularVisualPromptEditor from './ModularVisualPromptEditor'
import type { BilingualDisplayState } from './PromptDraftControl'
import { buildPromptDraftResumeKey, clearPendingPromptDraft } from './pendingPromptDraftStore'
import ScriptAssetReferencePicker from './ScriptAssetReferencePicker'
import { useWorkspaceConfirm } from './WorkspaceConfirmDialog'
import WorkspaceSelect from './WorkspaceSelect'
import {
  CHAPTER_IMAGE_LIMITS,
  flattenChapterImageGroups,
  type ChapterAssetView,
  type ChapterImageGroup,
  type ChapterVisualItem,
} from './scriptChapterAssetImages'
import { Dialog, DialogTitle, DrawerContent } from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'

interface ImageModelOption {
  provider: string
  configId?: number | null
  name: string
  model: string
  sizes?: string[]
  supportsReferences?: boolean
}

const modelKey = (model: { provider?: string | null; configId?: number | null; model?: string | null }) =>
  `${model.provider}:${model.configId || ''}:${model.model}`

const sizeLabel = (value: string) => {
  const [width, height] = value.split('x').map(Number)
  const ratio = width === height ? '1:1' : width > height ? '3:2' : '2:3'
  return `${width} × ${height}（${ratio}）`
}

interface ScriptAssetDrawerProps {
  asset: ChapterAssetView
  group: ChapterImageGroup
  image?: ChapterVisualItem | null
  /** 新建图片时的独立草稿槽位标识，支持同一分组并发生成多条提示词。 */
  draftSlotId?: string | null
  initialVisualKind?: string | null
  initialLabel?: string | null
  assets: ChapterAssetView[]
  projectAspectRatio?: string | null
  modelOptions?: ImageModelOption[]
  modelError?: string
  accessToken: string
  projectId: number | string
  chapterId: number | string
  onSave?: (assetId: number, visualId: number | null, payload: any) => Promise<any>
  onGenerate?: (visualId: number, promptLanguage?: PromptLanguage) => Promise<any>
  onBaseline?: (assetId: number, visualId: number) => Promise<void>
  onStyleAnchorChanged?: (next: WorldVisualBibleResponse) => void
  onDelete?: (assetId: number, visualId: number) => Promise<void>
  onClose?: (savedAssetId?: number | null, run?: any) => void
  readOnly?: boolean
}

/** 统一查看图片资料，支持跨资产参考图（主体/画风锚点/场景联动）、母场景自动推荐与项目画风锚点设置。 */
export default function ScriptAssetDrawer({
  asset,
  group,
  image,
  draftSlotId,
  initialVisualKind,
  initialLabel,
  assets,
  projectAspectRatio,
  modelOptions = [],
  modelError,
  accessToken,
  projectId,
  chapterId,
  onSave,
  onGenerate,
  onBaseline,
  onStyleAnchorChanged,
  onDelete,
  onClose,
  readOnly = false,
}: ScriptAssetDrawerProps) {
  const { i18n } = useTranslation()
  const confirm = useWorkspaceConfirm()
  const locale = i18n.language
  const [ownerId, setOwnerId] = useState(asset.id)
  const [kind, setKind] = useState(image?.visualKind || initialVisualKind || group.types[0].value)
  const [savedId, setSavedId] = useState<number | null>(image?.id || null)
  const [draft, setDraft] = useState<{
    label: string
    prompt: string
    promptZh: string
    model: string
    size: string
    references: AssetVisualReferenceItem[]
  }>(() => {
    const initialRefs: AssetVisualReferenceItem[] = image?.references?.length
      ? image.references.map((item) => ({ referenceVisualId: item.referenceVisualId, role: item.role || 'SUBJECT' }))
      : (image?.referenceVisualIds || []).map((referenceVisualId) => ({
          referenceVisualId,
          role: 'SUBJECT' as const,
        }))
    return {
      label: image?.displayName || initialLabel || '',
      prompt: image?.prompt || '',
      promptZh: image?.promptZh || '',
      model: image?.provider
        ? modelKey({ provider: image.provider, configId: image.modelConfigId, model: image.modelName })
        : '',
      size: image?.imageWidth && image?.imageHeight ? `${image.imageWidth}x${image.imageHeight}` : '',
      references: initialRefs,
    }
  })
  const [projectRefOptions, setProjectRefOptions] = useState<ProjectReferenceVisualOption[]>([])
  const [styleAnchorVisualId, setStyleAnchorVisualId] = useState<number | null>(null)
  const [autoPrefillNotice, setAutoPrefillNotice] = useState('')
  const [selecting, setSelecting] = useState(false)
  const [previewExpanded, setPreviewExpanded] = useState(false)
  const [promptState, setPromptState] = useState<BilingualDisplayState>(() => ({
    lang: !image?.prompt?.trim() && Boolean(image?.promptZh?.trim()) ? PROMPT_LANGUAGE.ZH : PROMPT_LANGUAGE.EN,
    value: !image?.prompt?.trim() && Boolean(image?.promptZh?.trim()) ? (image?.promptZh ?? '') : (image?.prompt ?? ''),
    translating: false,
  }))
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [status, setStatus] = useState('')
  const referencesTouchedRef = useRef(Boolean(image))

  const creating = !savedId
  const owner = assets.find((item) => item.id === ownerId) || asset
  const groups = flattenChapterImageGroups(owner.groups)
  const types = groups.flatMap((item) => item.types.map((type) => ({ ...type, icon: ImageIcon })))

  useEffect(() => {
    let active = true
    Promise.all([
      listProjectReferenceVisuals(accessToken, projectId).catch(() => [] as ProjectReferenceVisualOption[]),
      getWorldVisualBible(accessToken, projectId).catch(() => null as WorldVisualBibleResponse | null),
    ]).then(([options, bibleResp]) => {
      if (!active) return
      setProjectRefOptions(options)
      const anchorId = bibleResp?.styleAnchorVisualId ?? null
      setStyleAnchorVisualId(anchorId)
      if (!referencesTouchedRef.current && !savedId && !readOnly) {
        const recommended = buildAutoRecommendedReferences({
          targetAssetId: owner.id,
          targetAssetKind: owner.assetKind,
          targetParentAssetId: owner.parentAssetId,
          visualKind: kind,
          options,
          styleAnchorVisualId: anchorId,
        })
        if (recommended.length > 0) {
          setDraft((current) => (current.references.length > 0 ? current : { ...current, references: recommended }))
          setAutoPrefillNotice('已自动关联母场景 / 项目画风锚点作为参考图，生成前可自由调整')
        }
      }
    })
    return () => { active = false }
  }, [accessToken, projectId, owner.id, owner.assetKind, owner.parentAssetId, kind, savedId, readOnly])

  const fallbackCurrentAssetOptions = useMemo<ProjectReferenceVisualOption[]>(() => (
    groups
      .flatMap((item) => item.images)
      .filter((entry) => entry.preview && entry.id !== savedId)
      .map((entry) => ({
        visualId: entry.id,
        assetId: owner.id,
        assetKind: (owner.assetKind as ProjectReferenceVisualOption['assetKind']) || 'CHARACTER',
        assetName: owner.name,
        visualKind: entry.visualKind,
        visualName: entry.label,
        parentAssetId: owner.parentAssetId ?? null,
        primaryVisual: owner.primaryVisualId === entry.id,
        projectStyleAnchor: styleAnchorVisualId === entry.id,
        previewUrl: entry.preview!.src,
      }))
  ), [groups, savedId, owner.id, owner.assetKind, owner.name, owner.parentAssetId, owner.primaryVisualId, styleAnchorVisualId])

  const allReferenceOptions = useMemo(() => {
    if (projectRefOptions.length > 0) return projectRefOptions
    return fallbackCurrentAssetOptions
  }, [projectRefOptions, fallbackCurrentAssetOptions])

  const optionByVisualId = useMemo(
    () => new Map(allReferenceOptions.map((opt) => [opt.visualId, opt])),
    [allReferenceOptions],
  )

  const resolvedReferences = useMemo(
    () => draft.references
      .map((item) => {
        const option = optionByVisualId.get(item.referenceVisualId)
        return option ? { ...item, option } : null
      })
      .filter((entry): entry is AssetVisualReferenceItem & { option: ProjectReferenceVisualOption } => Boolean(entry)),
    [draft.references, optionByVisualId],
  )

  const referenceVisualIds = useMemo(
    () => draft.references.map((item) => item.referenceVisualId),
    [draft.references],
  )

  const matchingModels = modelOptions.filter((item) => !draft.references.length || item.supportsReferences)
  const selected = matchingModels.find((item) => modelKey(item) === draft.model)
    || (!draft.model ? matchingModels.find((item) => item.configId) || matchingModels[0] : null)
  const sizes = selected?.sizes || []
  const recommendedSize = resolveRecommendedImageSize(sizes, kind, projectAspectRatio)
  const size = sizes.includes(draft.size) ? draft.size : (recommendedSize || sizes[0])
  const [imageWidth, imageHeight] = (size || draft.size || '').split('x').map(Number)
  const activeSlotId = savedId ? null : (draftSlotId ?? null)
  const promptScope = `${projectId}:${chapterId}:${owner.id}:${savedId ?? `${kind}:${activeSlotId ?? 'default'}`}`
  const promptTarget = {
    chapterId,
    assetId: owner.id,
    visualId: savedId ?? undefined,
    image: {
      visualKind: kind,
      prompt: draft.prompt,
      referenceVisualIds,
      references: draft.references,
      width: imageWidth || undefined,
      height: imageHeight || undefined,
    },
  }
  const promptResumeKey = buildPromptDraftResumeKey({
    projectId,
    field: PROMPT_DRAFT_FIELD.IMAGE_PROMPT,
    visualId: savedId,
    slotId: activeSlotId,
    request: promptTarget,
  })
  const promptPendingMeta = {
    projectId: String(projectId),
    field: PROMPT_DRAFT_FIELD.IMAGE_PROMPT,
    assetId: owner.id,
    visualId: savedId,
    visualKind: kind,
    slotId: activeSlotId,
    label: draft.label.trim() || shortVisualKindLabel(kind),
  }
  const waiting = Boolean(busy || image?.busy)
  const isCurrentStyleAnchor = Boolean(savedId && styleAnchorVisualId === savedId)
  const canQuickAttachAnchor = Boolean(
    !readOnly
    && styleAnchorVisualId
    && styleAnchorVisualId !== savedId
    && !draft.references.some((item) => item.referenceVisualId === styleAnchorVisualId)
    && draft.references.length < CHAPTER_IMAGE_LIMITS.references
    && optionByVisualId.has(styleAnchorVisualId),
  )
  const activePromptText = promptState.lang === PROMPT_LANGUAGE.ZH
    ? (draft.promptZh.trim() || promptState.value.trim())
    : draft.prompt.trim()
  const generatedAt = image?.generatedAt
  const timeLabel = generatedAt
    ? new Date(generatedAt).toLocaleString(locale, { dateStyle: 'short', timeStyle: 'short' })
    : '—'

  const dismiss = () => {
    if (!busy) onClose?.(!image && savedId ? owner.id : null)
  }

  const changeDraft = (patch: Partial<typeof draft>) =>
    setDraft((current) => ({ ...current, ...patch }))

  const updateReferences = (next: AssetVisualReferenceItem[]) => {
    referencesTouchedRef.current = true
    setAutoPrefillNotice('')
    changeDraft({ references: next })
  }

  const cycleReferenceRole = (referenceVisualId: number) => {
    updateReferences(draft.references.map((item) => (
      item.referenceVisualId === referenceVisualId
        ? { ...item, role: nextReferenceRole(item.role) }
        : item
    )))
  }

  const removeReference = (referenceVisualId: number) => {
    updateReferences(draft.references.filter((item) => item.referenceVisualId !== referenceVisualId))
  }

  const quickAttachStyleAnchor = () => {
    if (!styleAnchorVisualId || !canQuickAttachAnchor) return
    updateReferences([...draft.references, { referenceVisualId: styleAnchorVisualId, role: 'STYLE_ANCHOR' }])
  }

  const submit = async (generate: boolean) => {
    if (!onSave) return
    setBusy(true)
    setError('')
    setStatus('')
    try {
      const model = selected || modelOptions.find((item) => modelKey(item) === draft.model)
      const resolvedPromptZh = draft.promptZh || (promptState.lang === PROMPT_LANGUAGE.ZH ? promptState.value : '')
      const result = await onSave(owner.id, savedId, {
        visualKind: kind,
        displayName: draft.label,
        prompt: draft.prompt,
        promptZh: resolvedPromptZh,
        negativePrompt: '',
        negativePromptZh: '',
        provider: model?.provider ?? image?.provider ?? null,
        modelConfigId: model ? model.configId : image?.modelConfigId ?? null,
        modelName: model?.model ?? image?.modelName ?? null,
        imageWidth: imageWidth || null,
        imageHeight: imageHeight || null,
        referenceVisualIds,
        references: draft.references,
      })
      clearPendingPromptDraft(promptResumeKey)
      setSavedId(result.id)
      const run = generate && onGenerate ? await onGenerate(result.id, promptState.lang) : null
      onClose?.(owner.id, run)
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, generate ? '发起生图失败' : '保存图片设定失败')
    } finally {
      setBusy(false)
    }
  }

  const setPrimary = async () => {
    if (!onBaseline || !savedId) return
    setBusy(true)
    setError('')
    try {
      await onBaseline(owner.id, savedId)
      setStatus('已设为基准图')
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, '设置基准图失败')
    } finally {
      setBusy(false)
    }
  }

  const toggleProjectStyleAnchor = async () => {
    if (!savedId || !image?.preview) return
    setBusy(true)
    setError('')
    try {
      const nextId = isCurrentStyleAnchor ? null : savedId
      const updated = await setProjectStyleAnchor(accessToken, projectId, nextId)
      setStyleAnchorVisualId(updated.styleAnchorVisualId ?? null)
      onStyleAnchorChanged?.(updated)
      notifyCreativeProjectChanged(projectId)
      const msg = nextId ? '已设为项目画风锚点，后续新建场景与实景图将自动推荐对齐此画风' : '已取消项目画风锚点'
      setStatus(msg)
      toast.success(msg)
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, '更新项目画风锚点失败')
    } finally {
      setBusy(false)
    }
  }

  const remove = async () => {
    if (!onDelete || !savedId || waiting) return
    const targetName = draft.label.trim() || image?.label || types.find((type) => type.value === kind)?.label || '该图片'
    const isPrimary = owner.primaryVisualId === savedId
    const confirmed = await confirm({
      title: '删除图片',
      message: isPrimary
        ? `「${targetName}」当前为该对象的基准图，删除后将清空基准图设置且无法恢复，确定删除吗？`
        : `确定删除「${targetName}」吗？删除后无法恢复，已被分镜采用的画面不受影响。`,
      confirmLabel: '确认删除',
      danger: true,
    })
    if (!confirmed) return
    setBusy(true)
    setError('')
    setStatus('')
    try {
      await onDelete(owner.id, savedId)
      toast.success('图片已删除')
      onClose?.(owner.id)
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, '删除图片失败')
    } finally {
      setBusy(false)
    }
  }

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(activePromptText)
      setStatus('提示词已复制')
    } catch {
      const message = '复制失败，请手动选择提示词'
      setError(message)
      toast.error(message)
    }
  }

  return (
    <>
      <Dialog
        open
        onOpenChange={(open) => {
          if (!open) dismiss()
        }}
      >
        <DrawerContent
          hideClose
          className="max-w-[660px] gap-0 p-0"
        >
          <header className="flex shrink-0 items-center justify-between gap-3 border-b border-white/[0.08] px-5 py-3.5">
            <div className="flex items-center gap-2">
              <DialogTitle className="text-[15px] font-semibold text-zinc-50">
                {creating ? '添加生成' : '图片详情'}
              </DialogTitle>
              {isCurrentStyleAnchor && (
                <span className="inline-flex items-center gap-1 rounded-md border border-amber-400/35 bg-amber-500/15 px-2 py-0.5 text-[10px] font-medium text-amber-200">
                  <Compass size={10} />
                  项目画风锚点
                </span>
              )}
            </div>
            <div className="flex items-center gap-2">
              {!readOnly && !creating && (
                <Button variant="secondary" size="sm" disabled={waiting} onClick={() => { void submit(false) }}>
                  保存设置
                </Button>
              )}
              <Button
                variant="ghost"
                size="icon"
                aria-label="关闭图片详情"
                autoFocus
                onClick={dismiss}
              >
                <X size={16} />
              </Button>
            </div>
          </header>

          <div className="min-h-0 flex-1 space-y-4 overflow-y-auto px-5 py-4 text-[13px]">
            <figure className="overflow-hidden rounded-xl border border-white/[0.08] bg-[#0a0a0c]">
              <div className="group/preview relative grid h-44 w-full place-items-center overflow-hidden sm:h-52">
                {image?.preview ? (
                  <>
                    <button
                      type="button"
                      aria-label="放大查看图片"
                      onClick={() => setPreviewExpanded(true)}
                      className="relative h-full w-full cursor-zoom-in focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                    >
                      <ChapterAssetImage
                        preview={image.preview}
                        alt={image.label}
                        busy={waiting}
                        busyLabel="正在生成图片…"
                        className="object-contain"
                      />
                    </button>
                    <button
                      type="button"
                      aria-label="查看大图"
                      title="查看大图"
                      onClick={() => setPreviewExpanded(true)}
                      className="absolute right-2.5 top-2.5 z-10 inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-lg border border-white/[0.16] bg-black/65 text-zinc-200 shadow-lg backdrop-blur-md transition-all hover:scale-105 hover:border-white/[0.35] hover:bg-black/85 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                    >
                      <Maximize2 size={14} aria-hidden="true" />
                    </button>
                  </>
                ) : waiting ? (
                  <span role="status" className="inline-flex flex-col items-center gap-2 text-xs text-amber-300">
                    <LoaderCircle size={24} aria-hidden="true" className="animate-spin" />
                    正在生成图片…
                  </span>
                ) : (
                  <span className="inline-flex flex-col items-center gap-2 text-xs text-zinc-500">
                    <ImageIcon size={24} aria-hidden="true" />
                    待生成预览
                  </span>
                )}
              </div>
            </figure>

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
              <AssetField label="图片类型">
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{types.find((type) => type.value === kind)?.label ?? '—'}</span>
                ) : (
                  <WorkspaceSelect
                    label="图片类型"
                    value={kind}
                    options={types}
                    disabled={!creating || waiting}
                    onChange={(val) => setKind(String(val))}
                  />
                )}
              </AssetField>
              <AssetField label="所属对象">
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{owner.name}</span>
                ) : (
                  <WorkspaceSelect
                    label="所属对象"
                    value={owner.id}
                    options={assets.map((item) => ({ value: item.id, label: item.name, icon: UserRound }))}
                    disabled={!creating || waiting}
                    onChange={(id) => {
                      setOwnerId(Number(id))
                      referencesTouchedRef.current = false
                      changeDraft({ references: [] })
                    }}
                  />
                )}
              </AssetField>
              <AssetField label="图片名称">
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{image?.displayName || '—'}</span>
                ) : (
                  <Input
                    aria-label="图片名称"
                    maxLength={120}
                    disabled={waiting}
                    value={draft.label}
                    placeholder={types.find((type) => type.value === kind)?.label}
                    onChange={(event) => changeDraft({ label: event.target.value })}
                  />
                )}
              </AssetField>
            </div>

            <ModularVisualPromptEditor
              key={`${promptScope}:prompt`}
              label="提示词"
              required
              value={draft.prompt}
              zhValue={draft.promptZh}
              limit={CHAPTER_IMAGE_LIMITS.prompt}
              accessToken={accessToken}
              projectId={projectId}
              request={{ ...promptTarget, field: PROMPT_DRAFT_FIELD.IMAGE_PROMPT }}
              field={PROMPT_DRAFT_FIELD.IMAGE_PROMPT}
              visualKind={kind}
              visualId={savedId}
              resumeKey={promptResumeKey}
              pendingMeta={promptPendingMeta}
              disabled={waiting}
              readOnly={readOnly}
              onChange={(prompt) => changeDraft({ prompt })}
              onChangeChinese={(promptZh) => changeDraft({ promptZh })}
              onChangeBilingual={(prompt, promptZh) => changeDraft({ prompt, promptZh })}
              onDisplayStateChange={setPromptState}
            />

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
              <AssetField label="尺寸 / 比例">
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{draft.size ? sizeLabel(draft.size) : '—'}</span>
                ) : (
                  <WorkspaceSelect
                    label="尺寸 / 比例"
                    value={size || ''}
                    options={sizes.map((value) => ({ value, label: sizeLabel(value) }))}
                    disabled={!sizes.length || waiting}
                    onChange={(value) => changeDraft({ size: String(value) })}
                  />
                )}
              </AssetField>
              <AssetField label="风格 / 模型">
                {readOnly ? (
                  <span className="text-xs text-zinc-200">
                    {[image?.provider, image?.modelName].filter(Boolean).join(' · ') || '—'}
                  </span>
                ) : (
                  <WorkspaceSelect
                    label="风格 / 模型"
                    value={selected ? modelKey(selected) : ''}
                    options={matchingModels.map((option) => ({
                      value: modelKey(option),
                      label: `${option.name} · ${option.model}`,
                    }))}
                    disabled={waiting || !matchingModels.length}
                    onChange={(model) => changeDraft({ model: String(model) })}
                  />
                )}
              </AssetField>
              <AssetField label="生成时间">
                <span className="text-xs text-zinc-300">
                  {generatedAt ? <time dateTime={generatedAt}>{timeLabel}</time> : '—'}
                </span>
              </AssetField>
            </div>

            {modelError && (
              <p role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
                {modelError}
              </p>
            )}
            {!readOnly && draft.references.length > 0 && !selected && (
              <p className="text-xs text-zinc-400">请选择支持参考图的模型。</p>
            )}

            <section aria-label="参考图" className="space-y-2.5 border-t border-white/[0.07] pt-3.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
                  <span>参考图（支持跨资产联动）</span>
                  <small className="text-zinc-500">{resolvedReferences.length}</small>
                </h3>
                {canQuickAttachAnchor && (
                  <button
                    type="button"
                    disabled={waiting}
                    onClick={quickAttachStyleAnchor}
                    className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-amber-400/30 bg-amber-500/10 px-2 py-0.5 text-[11px] font-medium text-amber-200 transition-colors hover:bg-amber-500/20 disabled:opacity-45"
                  >
                    <Compass size={11} />
                    <span>+ 带入项目画风锚点</span>
                  </button>
                )}
              </div>
              {autoPrefillNotice && (
                <p className="rounded-lg border border-emerald-400/20 bg-emerald-500/[0.07] px-2.5 py-1.5 text-[11px] text-emerald-200">
                  {autoPrefillNotice}
                </p>
              )}
              <div className="grid grid-cols-3 gap-2.5 sm:grid-cols-4">
                {resolvedReferences.map(({ referenceVisualId, role, option }) => {
                  const roleMeta = ASSET_REFERENCE_ROLE_META[role] || ASSET_REFERENCE_ROLE_META.SUBJECT
                  return (
                    <div
                      key={referenceVisualId}
                      className="group/ref relative flex flex-col gap-1.5 rounded-xl border border-white/[0.08] bg-[#16161a] p-1.5"
                    >
                      <span className="relative grid aspect-[4/3] w-full place-items-center overflow-hidden rounded-lg bg-[#0d0d10]">
                        <ChapterAssetImage preview={{ src: option.previewUrl }} alt={`${option.assetName} · ${option.visualName}`} compact />
                        {!readOnly && (
                          <button
                            type="button"
                            aria-label={`移除参考图 ${option.assetName}`}
                            disabled={waiting}
                            onClick={() => removeReference(referenceVisualId)}
                            className="absolute right-1 top-1 inline-flex h-4 w-4 cursor-pointer items-center justify-center rounded bg-black/75 text-zinc-300 opacity-0 transition-opacity hover:bg-black hover:text-white group-hover/ref:opacity-100"
                          >
                            <X size={10} />
                          </button>
                        )}
                      </span>
                      <span className="truncate text-[11px] font-medium text-zinc-200">{option.assetName}</span>
                      <span className="-mt-1 truncate text-[10px] text-zinc-500">{option.visualName}</span>
                      {readOnly ? (
                        <span className={cn('truncate rounded border px-1.5 py-0.5 text-center text-[10px] font-medium', roleMeta.badgeClassName)}>
                          {roleMeta.shortLabel}
                        </span>
                      ) : (
                        <button
                          type="button"
                          disabled={waiting}
                          title={`${roleMeta.hint}（点击切换参考角色）`}
                          onClick={() => cycleReferenceRole(referenceVisualId)}
                          className={cn(
                            'w-full cursor-pointer truncate rounded-md border px-1.5 py-0.5 text-center text-[10px] font-medium transition-opacity hover:opacity-90 disabled:opacity-50',
                            roleMeta.badgeClassName,
                          )}
                        >
                          {roleMeta.shortLabel} ↻
                        </button>
                      )}
                    </div>
                  )
                })}
                {!readOnly && (
                  <button
                    type="button"
                    aria-haspopup="dialog"
                    disabled={waiting}
                    onClick={() => setSelecting(true)}
                    className="flex aspect-[4/3] cursor-pointer flex-col items-center justify-center gap-1.5 self-start rounded-xl border border-dashed border-white/[0.15] bg-[#141418] text-xs text-zinc-400 transition-colors hover:border-white/[0.3] hover:text-zinc-100 disabled:opacity-45"
                  >
                    <Plus size={17} aria-hidden="true" />
                    <span>选择参考图</span>
                  </button>
                )}
              </div>
              {readOnly && !resolvedReferences.length && <p className="text-xs text-zinc-500">暂无参考图</p>}
            </section>
          </div>

          {!readOnly && (
            <footer className="space-y-2 border-t border-white/[0.08] bg-[#111113] px-5 py-3.5">
              {status && <span role="status" className="block text-xs text-emerald-400">{status}</span>}
              {error && (
                <p role="alert" className="rounded-lg border border-red-500/30 bg-red-500/10 px-3 py-1.5 text-xs text-red-300">
                  {error}
                </p>
              )}
              <div className="flex flex-wrap items-center justify-end gap-2">
                {!creating && onDelete && (
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    disabled={waiting}
                    onClick={() => { void remove() }}
                    className="mr-auto text-zinc-400 hover:bg-red-500/12 hover:text-red-300"
                  >
                    <Trash2 size={13} />
                    <span>删除图片</span>
                  </Button>
                )}
                <span
                  className={
                    promptState.lang === PROMPT_LANGUAGE.ZH
                      ? 'rounded-md border border-emerald-500/30 bg-emerald-500/10 px-2 py-1 text-[10px] font-medium text-emerald-300'
                      : 'rounded-md border border-white/[0.1] bg-white/[0.04] px-2 py-1 text-[10px] text-zinc-400'
                  }
                >
                  {promptState.lang === PROMPT_LANGUAGE.ZH ? '发送语言：中文' : '发送语言：英文'}
                </span>
                <Button variant="outline" size="sm" disabled={!activePromptText} onClick={() => { void copy() }}>
                  <Copy size={13} />
                  <span>复制提示词</span>
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={waiting || promptState.translating || !selected || !size || !activePromptText}
                  onClick={() => { void submit(true) }}
                >
                  {waiting ? <LoaderCircle size={13} className="animate-spin" /> : <RotateCw size={13} />}
                  <span>{waiting ? '生成处理中' : image?.preview ? '重新生成' : '生成图片'}</span>
                </Button>
                {!creating && image?.preview && (
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    disabled={waiting}
                    onClick={() => { void toggleProjectStyleAnchor() }}
                    className={cn(
                      isCurrentStyleAnchor
                        ? 'border-amber-400/40 bg-amber-500/15 text-amber-200 hover:bg-amber-500/25'
                        : 'border-white/[0.12] text-zinc-200 hover:border-amber-400/35 hover:text-amber-200',
                    )}
                  >
                    <Compass size={13} />
                    <span>{isCurrentStyleAnchor ? '已设为画风锚点' : '设为画风锚点'}</span>
                  </Button>
                )}
                {creating ? (
                  <Button size="sm" disabled={waiting} onClick={() => { void submit(false) }}>
                    保存草稿
                  </Button>
                ) : (
                  <Button
                    size="sm"
                    disabled={waiting || !image?.preview || owner.primaryVisualId === savedId}
                    onClick={() => { void setPrimary() }}
                  >
                    <Star size={13} />
                    <span>{owner.primaryVisualId === savedId ? '当前基准图' : '设为基准图'}</span>
                  </Button>
                )}
              </div>
            </footer>
          )}
        </DrawerContent>
      </Dialog>

      {selecting && (
        <ScriptAssetReferencePicker
          assetId={owner.id}
          assetKind={owner.assetKind}
          assetName={owner.name}
          parentAssetId={owner.parentAssetId}
          currentVisualId={savedId}
          options={allReferenceOptions}
          selectedItems={draft.references}
          onClose={() => setSelecting(false)}
          onConfirm={updateReferences}
        />
      )}

      {previewExpanded && image?.preview?.src && (
        <ImageLightboxDialog
          src={image.preview.src}
          title={`${owner.name} · ${draft.label || image.label}`}
          subtitle={image.imageWidth && image.imageHeight ? `${image.imageWidth} × ${image.imageHeight}` : undefined}
          onClose={() => setPreviewExpanded(false)}
        />
      )}
    </>
  )
}

function AssetField({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="space-y-1.5">
      <span className="block text-[11px] font-medium text-zinc-400">{label}</span>
      <div>{children}</div>
    </div>
  )
}
