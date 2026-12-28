import { useEffect, useMemo, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Compass, UserRound, X } from 'lucide-react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { studioApi, type StyleEdition, type StyleSample } from '@/api/studioApi'
import AssetVersions from './AssetVersions'
import { confirmedSamples, slotFor, writeReferenceHints } from './imageStyle'
import { composeImageViewPrompt, defaultVariant, readImageRequest, writeImageRequest } from './imageViewPrompt'
import { useStudioStyleQuery, useStyleBoard } from './useImagePrompt'
import { getImageViewPresets } from '@/api/systemConfigApi'
import { listProjectReferenceVisuals } from '@/api/projectAssetApi'
import { getWorldVisualBible, setProjectStyleAnchor } from '@/api/worldVisualBibleApi'
import { getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import type {
  AssetVisualSavePayload,
  AssetVisualSaveResult,
  ImageGenerationModelOption,
  ManualCreativeRunReceipt,
} from '@/types/project'
import {
  ASSET_REFERENCE_ROLE_META,
  buildAutoRecommendedReferences,
  imageSizeLabel,
  nextReferenceRole,
  resolveRecommendedImageSize,
  type AssetArtGuide,
  type AssetVisualReferenceItem,
  type ProjectReferenceVisualOption,
  type WorldVisualBibleResponse,
} from '@/types/worldVisualBible'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import ImageLightboxDialog from './ImageLightboxDialog'
import ModularVisualPromptEditor from './ModularVisualPromptEditor'
import ScriptAssetDrawerFooter from './ScriptAssetDrawerFooter'
import ScriptAssetPreviewBanner from './ScriptAssetPreviewBanner'
import ScriptAssetReferencePicker from './ScriptAssetReferencePicker'
import ScriptAssetReferencesSection, { type ResolvedAssetReference } from './ScriptAssetReferencesSection'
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

interface AssetDraftFormState {
  label: string
  prompt?: string
  request: string
  variantId?: number | null
  viewTemplateId?: number | null
  model: string
  size: string
  references: AssetVisualReferenceItem[]
}

const modelKey = (model: { provider?: string | null; configId?: number | null; model?: string | null }) =>
  `${model.provider}:${model.configId || ''}:${model.model}`

const referenceLimit = (model?: ImageGenerationModelOption) =>
  model?.supportsReferences && model.referenceSizes?.length ? model.maxReferenceImages ?? 0 : 0

interface ScriptAssetDrawerProps {
  asset: ChapterAssetView
  group: ChapterImageGroup
  image?: ChapterVisualItem | null
  trialSamples?: StyleEdition['samples']
  initialVisualKind?: string
  initialVariantId?: number
  initialLabel?: string
  assets: ChapterAssetView[]
  projectAspectRatio?: string | null
  modelOptions?: ImageGenerationModelOption[]
  modelError?: string
  accessToken: string
  projectId: number | string
  onSave?: (
    assetId: number,
    visualId: number | null,
    payload: AssetVisualSavePayload,
  ) => Promise<AssetVisualSaveResult>
  onGenerate?: (visualId: number) => Promise<ManualCreativeRunReceipt | null>
  onBaseline?: (assetId: number, visualId: number) => Promise<void>
  onStyleAnchorChanged?: (next: WorldVisualBibleResponse) => void
  onDelete?: (assetId: number, visualId: number) => Promise<void>
  onClose?: (savedAssetId?: number | null, run?: ManualCreativeRunReceipt | null) => void
  readOnly?: boolean
}

/** 统一查看图片资料，支持跨资产参考图（主体/画风锚点/场景联动）、母场景自动推荐与项目画风锚点设置。 */
export default function ScriptAssetDrawer({
  asset,
  group,
  image,
  trialSamples,
  initialVisualKind,
  initialVariantId,
  initialLabel,
  assets,
  projectAspectRatio,
  modelOptions = [],
  modelError,
  accessToken,
  projectId,
  onSave,
  onGenerate,
  onBaseline,
  onStyleAnchorChanged,
  onDelete,
  onClose,
  readOnly = false,
}: ScriptAssetDrawerProps) {
  const { t } = useTranslation()
  const confirm = useWorkspaceConfirm()
  const client = useQueryClient()

  const [ownerId, setOwnerId] = useState(asset.id)
  const [kind, setKind] = useState(image?.visualKind || initialVisualKind || group.types[0].value)
  const [savedId, setSavedId] = useState<number | null>(image?.id || null)
  const [draft, setDraft] = useState<AssetDraftFormState>(() => {
    const initialRefs: AssetVisualReferenceItem[] = image?.references?.length
      ? image.references.map((item) => ({ referenceVisualId: item.referenceVisualId, role: item.role || 'SUBJECT' }))
      : (image?.referenceVisualIds || []).map((referenceVisualId) => ({
          referenceVisualId,
          role: 'SUBJECT' as const,
        }))
    return {
      label: image?.displayName || initialLabel || '',
      prompt: image ? image.prompt ?? '' : undefined,
      request: '',
      variantId: image ? image.variantId ?? null : initialVariantId,
      viewTemplateId: image ? image.viewTemplateId ?? null : undefined,
      model: image?.provider
        ? modelKey({ provider: image.provider, configId: image.modelConfigId, model: image.modelName })
        : '',
      size: image?.imageWidth && image?.imageHeight ? `${image.imageWidth}x${image.imageHeight}` : '',
      references: initialRefs,
    }
  })

  const [projectRefOptions, setProjectRefOptions] = useState<ProjectReferenceVisualOption[]>([])
  const [guides, setGuides] = useState<Record<string, AssetArtGuide | undefined>>()
  const [styleAnchorVisualId, setStyleAnchorVisualId] = useState<number | null>(null)
  const [selecting, setSelecting] = useState(false)
  const [previewExpanded, setPreviewExpanded] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [status, setStatus] = useState('')

  const creating = !savedId
  const owner = assets.find((item) => item.id === ownerId) || asset
  const groups = flattenChapterImageGroups(owner.groups)
  const types = groups.flatMap(item => item.types)
  const art = useStudioStyleQuery(accessToken, projectId, !readOnly)
  const views = useQuery({
    queryKey: ['image-view-presets', accessToken],
    queryFn: () => getImageViewPresets(accessToken),
  })
  const templates = (views.data ?? []).filter(item => item.visualKind === kind)
  const variant = draft.variantId === undefined ? defaultVariant(owner) : owner.variants.find(item => item.id === draft.variantId)
  const template = draft.viewTemplateId === undefined ? templates[0] : templates.find(item => item.id === draft.viewTemplateId)
  const templateId = template?.id ?? draft.viewTemplateId ?? null
  const guide = guides?.[owner.assetKind ?? '']
  const loadingPreset = views.isPending || art.isPending || !guides
  const activePromptText = composeImageViewPrompt({
    prompt: draft.prompt, request: draft.request,
    asset: owner, variant, style: art.data?.style, instruction: guide?.instruction ?? undefined, framing: template?.prompt,
  })
  const request = readImageRequest(activePromptText)
  const overLimit = activePromptText.length > CHAPTER_IMAGE_LIMITS.prompt

  // 1. 初始化项目级跨资产参考图与画风锚点（仅在项目或凭证变化时拉取一次，切换图片类型/所属对象绝不重复请求）
  useEffect(() => {
    let active = true
    Promise.all([
      listProjectReferenceVisuals(accessToken, projectId).catch(() => [] as ProjectReferenceVisualOption[]),
      getWorldVisualBible(accessToken, projectId).catch(() => null as WorldVisualBibleResponse | null),
    ]).then(([options, bibleResp]) => {
      if (!active) return
      setProjectRefOptions(options)
      setGuides(bibleResp?.bible?.guides ?? {})
      setStyleAnchorVisualId(bibleResp?.styleAnchorVisualId ?? null)
    })
    return () => { active = false }
  }, [accessToken, projectId])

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

  const allReferenceOptions = useMemo(
    () => (projectRefOptions.length > 0 ? projectRefOptions : fallbackCurrentAssetOptions),
    [projectRefOptions, fallbackCurrentAssetOptions],
  )

  const optionByVisualId = useMemo(
    () => new Map(allReferenceOptions.map((opt) => [opt.visualId, opt])),
    [allReferenceOptions],
  )

  const resolvedReferences = useMemo<ResolvedAssetReference[]>(
    () => draft.references
      .map((item) => {
        const option = optionByVisualId.get(item.referenceVisualId)
        return option ? { ...item, option } : null
      })
      .filter((entry): entry is ResolvedAssetReference => Boolean(entry)),
    [draft.references, optionByVisualId],
  )

  const matchingModels = modelOptions.filter(item => !!item.configId)
  const selected = matchingModels.find((item) => modelKey(item) === draft.model)

  const limit = referenceLimit(selected)
  const references = selected && !limit ? [] : draft.references
  const sizes = (references.length ? selected?.referenceSizes : selected?.sizes) ?? []
  const board = useStyleBoard(accessToken, projectId)
  const slot = slotFor(owner.assetKind, kind)
  const samples = confirmedSamples(board.data)
  const activeSampleId = (sample?: StyleSample) =>
    sample && optionByVisualId.get(sample.visualId)?.artifactId === sample.artifactId ? sample.visualId : undefined
  const sampleId = activeSampleId(samples[slot])
  const guideId = guide?.visualId ?? sampleId
  const suggested = buildAutoRecommendedReferences({
    targetAssetId: owner.id,
    targetAssetKind: owner.assetKind,
    targetParentAssetId: owner.parentAssetId,
    visualKind: kind,
    options: projectRefOptions.filter(option => option.visualId !== savedId),
    styleAnchorVisualId,
    guideVisualId: guideId,
    subjectVisualId: activeSampleId(trialSamples?.CHARACTER),
    sceneVisualId: activeSampleId(trialSamples?.SCENE),
  }).slice(0, limit)
  const recommendedSize = resolveRecommendedImageSize(sizes, kind, projectAspectRatio)
  const size = sizes.includes(draft.size) ? draft.size : sizes.length === 1 ? sizes[0] : ''
  const [imageWidth, imageHeight] = size.split('x').map(Number)
  const waiting = Boolean(busy || image?.busy)
  const isCurrentStyleAnchor = Boolean(savedId && styleAnchorVisualId === savedId)
  const canQuickAttachAnchor = Boolean(
    !readOnly
    && styleAnchorVisualId
    && styleAnchorVisualId !== savedId
    && !draft.references.some((item) => item.referenceVisualId === styleAnchorVisualId)
    && draft.references.length < limit
    && optionByVisualId.has(styleAnchorVisualId),
  )
  const dismiss = () => {
    if (!busy) onClose?.(!image && savedId ? owner.id : null)
  }

  const changeDraft = (patch: Partial<AssetDraftFormState>) =>
    setDraft((current) => ({ ...current, ...patch }))

  const refill = async () => {
    if (activePromptText.trim() && !await confirm({
      title: '按设定重填提示词？', message: '将按当前画风、形态和视图模板替换原文，保留补充要求。', confirmLabel: '重填提示词',
    })) return
    changeDraft({ prompt: undefined, request })
  }

  const updateReferences = (next: AssetVisualReferenceItem[]) => {
    if (next.length > limit && next.length >= draft.references.length) {
      toast.warning('当前模型最多使用 ' + limit + ' 张参考图')
      return
    }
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

  const appendReferenceHints = () => {
    const hints = draft.references.map(({ role }) =>
      ASSET_REFERENCE_ROLE_META[role].label + '，' + ASSET_REFERENCE_ROLE_META[role].hint)
    const prompt = writeReferenceHints(activePromptText, hints)
    if (prompt.length > CHAPTER_IMAGE_LIMITS.prompt) {
      toast.warning('提示词已超出长度限制，请先精简内容')
      return
    }
    changeDraft({ prompt })
  }

  const submit = async (generate: boolean, upload?: File) => {
    if (!onSave) return
    if (overLimit) {
      toast.warning('提示词已超出长度限制，请先精简内容')
      return
    }
    setBusy(true)
    setError('')
    setStatus('')
    try {
      const model = selected || modelOptions.find((item) => modelKey(item) === draft.model)
      const result = await onSave(owner.id, savedId, {
        visualKind: kind,
        variantId: variant?.id ?? null,
        viewTemplateId: templateId,
        displayName: draft.label || template?.name || '',
        prompt: activePromptText,
        negativePrompt: '',
        provider: model?.provider ?? image?.provider ?? null,
        modelConfigId: model ? model.configId : image?.modelConfigId ?? null,
        modelName: model?.model ?? image?.modelName ?? null,
        imageWidth: imageWidth || null,
        imageHeight: imageHeight || null,
        referenceVisualIds: references.map(item => item.referenceVisualId),
        references,
      })
      setSavedId(result.id)
      changeDraft({ prompt: activePromptText, variantId: variant?.id ?? null, viewTemplateId: templateId })
      if (upload) {
        await studioApi(accessToken, projectId).upload(result.id, upload)
        await client.invalidateQueries({ queryKey: ['visual-versions', projectId, result.id] })
        toast.success('已上传候选图，点击「使用此图」可切换为当前版本')
        return
      }
      const run = generate && onGenerate ? await onGenerate(result.id) : null
      onClose?.(owner.id, run)
    } catch (failure: unknown) {
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message, generate ? t('assetDrawer.error.generateFailed') : t('assetDrawer.error.saveFailed'))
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
      setStatus(t('assetDrawer.status.primarySet'))
    } catch (failure: unknown) {
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message, t('assetDrawer.error.primaryFailed'))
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
      const msg = nextId ? t('assetDrawer.status.anchorSet') : t('assetDrawer.status.anchorCleared')
      setStatus(msg)
      toast.success(msg)
    } catch (failure: unknown) {
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message, t('assetDrawer.error.anchorFailed'))
    } finally {
      setBusy(false)
    }
  }

  const remove = async () => {
    if (!onDelete || !savedId || waiting) return
    const targetName = draft.label.trim()
      || image?.label
      || types.find((type) => type.value === kind)?.label
      || t('assetDrawer.confirm.fallbackTarget')
    const isPrimary = owner.primaryVisualId === savedId
    const confirmed = await confirm({
      title: t('assetDrawer.confirm.deleteTitle'),
      message: isPrimary
        ? t('assetDrawer.confirm.deletePrimaryMessage', { name: targetName })
        : t('assetDrawer.confirm.deleteMessage', { name: targetName }),
      confirmLabel: t('assetDrawer.confirm.deleteBtn'),
      danger: true,
    })
    if (!confirmed) return
    setBusy(true)
    setError('')
    setStatus('')
    try {
      await onDelete(owner.id, savedId)
      toast.success(t('assetDrawer.toast.deleted'))
      onClose?.(owner.id)
    } catch (failure: unknown) {
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message, t('assetDrawer.error.deleteFailed'))
    } finally {
      setBusy(false)
    }
  }

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(activePromptText)
      setStatus(t('assetDrawer.status.promptCopied'))
    } catch {
      const message = t('assetDrawer.error.copyFailed')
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
        <DrawerContent hideClose className="max-w-[660px] gap-0 p-0">
          <header className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-b border-white/[0.08] px-5 py-3.5">
            <div className="flex items-center gap-2">
              <DialogTitle className="text-[15px] font-semibold text-zinc-50">
                {creating ? t('assetDrawer.title.create') : t('assetDrawer.title.detail')}
              </DialogTitle>
              {isCurrentStyleAnchor && (
                <span className="inline-flex items-center gap-1 rounded-md border border-amber-400/35 bg-amber-500/15 px-2 py-0.5 text-[10px] font-medium text-amber-200">
                  <Compass size={10} />
                  {t('assetDrawer.styleAnchorBadge')}
                </span>
              )}
            </div>
            <div className="flex items-center gap-2">
              {!readOnly && onSave && <label className="inline-flex h-8 cursor-pointer items-center rounded-md border border-white/10 px-2.5 text-xs hover:bg-white/5 focus-within:ring-1">
                上传候选图
                <input className="sr-only" type="file" accept="image/png,image/jpeg,image/webp" disabled={waiting}
                  onChange={e => {
                    const file = e.target.files?.[0]
                    if (file) void submit(false, file)
                    e.target.value = ''
                  }} />
              </label>}
              {!readOnly && !creating && (
                <Button variant="secondary" size="sm" disabled={waiting} onClick={() => { void submit(false) }}>
                  {t('assetDrawer.saveSettings')}
                </Button>
              )}
              <Button
                variant="ghost"
                size="icon"
                aria-label={t('assetDrawer.closeAria')}
                autoFocus
                onClick={dismiss}
              >
                <X size={16} />
              </Button>
            </div>
          </header>

          <div className="min-h-0 flex-1 space-y-4 overflow-y-auto px-5 py-4 text-[13px]">
            <ScriptAssetPreviewBanner
              image={image}
              waiting={waiting}
              onExpandPreview={() => setPreviewExpanded(true)}
            />

            {savedId && <AssetVersions token={accessToken} project={projectId} id={savedId} slot={slot} waiting={waiting}
              readOnly={readOnly} onUsePrompt={prompt => changeDraft({ prompt })} onAdopt={() => onClose?.(owner.id)} />}

            <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 max-sm:[&>*:last-child]:col-span-full">
              <AssetField label={t('assetDrawer.field.visualKind')}>
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{types.find((type) => type.value === kind)?.label ?? '—'}</span>
                ) : (
                  <WorkspaceSelect
                    label={t('assetDrawer.field.visualKind')}
                    value={kind}
                    options={types}
                    disabled={!creating || waiting}
                    onChange={(val) => {
                      setKind(val)
                      changeDraft({ viewTemplateId: undefined })
                    }}
                  />
                )}
              </AssetField>
              <AssetField label={t('assetDrawer.field.owner')}>
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{owner.name}</span>
                ) : (
                  <WorkspaceSelect
                    label={t('assetDrawer.field.owner')}
                    value={owner.id}
                    options={assets.map((item) => ({ value: item.id, label: item.name, icon: UserRound }))}
                    disabled={!creating || waiting}
                    onChange={(id) => {
                      const next = assets.find(item => item.id === id)
                      if (!next) return
                      setOwnerId(next.id)
                      const nextTypes = flattenChapterImageGroups(next.groups).flatMap(item => item.types)
                      if (!nextTypes.some(item => item.value === kind)) {
                        setKind(nextTypes[0].value)
                        changeDraft({ viewTemplateId: undefined })
                      }
                      changeDraft({ references: [], variantId: undefined })
                    }}
                  />
                )}
              </AssetField>
              <AssetField label={t('assetDrawer.field.name')}>
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{image?.displayName || '—'}</span>
                ) : (
                  <Input
                    aria-label={t('assetDrawer.field.name')}
                    maxLength={120}
                    disabled={waiting}
                    value={draft.label}
                    placeholder={template?.name || types.find((type) => type.value === kind)?.label}
                    onChange={(event) => changeDraft({ label: event.target.value })}
                  />
                )}
              </AssetField>
            </div>

            <div className="grid grid-cols-2 gap-3">
              <AssetField label="资产形态">
                <WorkspaceSelect<number | string> label="资产形态" value={variant?.id ?? ''}
                  options={[{ value: '', label: '基础设定' }, ...owner.variants.map(item => ({ value: item.id, label: item.stateName }))]}
                  disabled={readOnly || waiting || !owner.variants.length}
                  onChange={id => changeDraft({ variantId: id ? Number(id) : null })} />
              </AssetField>
              <AssetField label="视图模板">
                <WorkspaceSelect<number | string> label="视图模板" value={templateId ?? ''}
                  options={[
                    { value: '', label: views.isPending ? '正在加载模板…' : '不使用模板' },
                    ...templates.map(item => ({ value: item.id, label: item.name })),
                    ...(templateId && !template ? [{ value: templateId, label: views.isPending ? '正在加载模板…' : '原模板不可用' }] : []),
                  ]}
                  disabled={readOnly || waiting || views.isPending || (!templates.length && !templateId)}
                  onChange={id => changeDraft({ viewTemplateId: id ? Number(id) : null })} />
              </AssetField>
            </div>
            {!readOnly && (
              <div className="space-y-2">
                <AssetField label="补充要求">
                  <Input aria-label="补充要求" value={request} placeholder="可选，直接写入下方提示词" disabled={waiting}
                    onChange={e => changeDraft(draft.prompt === undefined
                      ? { request: e.target.value } : { prompt: writeImageRequest(draft.prompt, e.target.value) })} />
                </AssetField>
                <div className="flex items-center justify-between gap-2 text-[11px] leading-relaxed text-zinc-400">
                  <span>{draft.prompt !== undefined
                    ? '已保留原文，重填后才会套用新设定。'
                    : loadingPreset ? '正在读取画风与设定…' : '已按设定填写，手动编辑后保留原文。'}</span>
                  <Button size="sm" variant="secondary" disabled={waiting || loadingPreset || draft.prompt === undefined}
                    onClick={() => void refill()}>按设定重填</Button>
                </div>
                {(art.isError || views.isError) && <p className="text-xs text-amber-200" role="alert">
                  {art.isError && '项目画风加载失败。'}{views.isError && '视图模板加载失败。'}仍可手写完整提示词。
                </p>}
              </div>
            )}
            <ModularVisualPromptEditor
              key={kind}
              label={t('assetDrawer.field.prompt')}
              required
              value={activePromptText}
              limit={CHAPTER_IMAGE_LIMITS.prompt}
              style={art.data?.style}
              visualKind={kind}
              disabled={waiting}
              readOnly={readOnly}
              onChange={(prompt) => changeDraft({ prompt })}
            />
            <p className="text-[11px] text-zinc-400">生成时按完整原文发送，包含已锁定的画风首行。</p>

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <AssetField label={t('assetDrawer.field.model')}>
                {readOnly ? (
                  <span className="text-xs text-zinc-200">
                    {[image?.provider, image?.modelName].filter(Boolean).join(' · ') || '—'}
                  </span>
                ) : (
                  <WorkspaceSelect
                    label={t('assetDrawer.field.model')}
                    value={selected ? modelKey(selected) : ''}
                    options={matchingModels.map((option) => ({
                      value: modelKey(option),
                      label: `${option.name} · ${option.model}`,
                    }))}
                    disabled={waiting || !matchingModels.length}
                    onChange={async (model) => {
                      const option = matchingModels.find(item => modelKey(item) === String(model))
                      const nextLimit = referenceLimit(option)
                      if (nextLimit && draft.references.length > nextLimit) {
                        if (!await confirm({ title: '需要调整参考图', message: '保留现有图片，减少到新模型上限后才能生成。', confirmLabel: '切换模型' })) return
                      }
                      if (references.length && !nextLimit) {
                        if (!await confirm({ title: '切换为纯文字生成', message: '已选参考图将暂停使用，切回后可恢复。', confirmLabel: '切换模型' })) return
                      }
                      changeDraft({ model: String(model) })
                    }}
                  />
                )}
              </AssetField>
              <AssetField label={t('assetDrawer.field.size')}>
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{draft.size ? imageSizeLabel(draft.size) : '—'}</span>
                ) : (
                  <WorkspaceSelect
                    label={t('assetDrawer.field.size')}
                    value={size || ''}
                    options={sizes.map((value) => ({ value, label: imageSizeLabel(value) + (recommendedSize === value ? ' · 推荐' : '') }))}
                    disabled={!sizes.length || waiting}
                    onChange={(value) => changeDraft({ size: String(value) })}
                  />
                )}
              </AssetField>
            </div>

            {selected && !sizes.length && <p className="text-xs text-amber-200">当前生成方式没有可用尺寸，请检查所选模型的能力限定。</p>}
            {selected && references.length > limit &&
              <p className="text-xs text-amber-200">该模型最多支持 {limit} 张参考图，请调整已选图片或切换模型。</p>}
            {modelError && (
              <p role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
                {modelError}
              </p>
            )}
            {!readOnly && draft.references.length > 0 && !selected && (
              <p className="text-xs text-zinc-400">{t('assetDrawer.selectRefModelHint')}</p>
            )}

            {limit > 0 && !readOnly && suggested.length > 0 && !draft.references.length &&
              <div className="flex items-center gap-2">
                {suggested.map(item => {
                  const option = optionByVisualId.get(item.referenceVisualId)
                  return option && <img key={option.visualId} src={resolveMediaUrl(option.previewUrl)}
                    alt={option.assetName + ' · ' + option.visualName} title={option.assetName + ' · ' + option.visualName}
                    className="size-10 rounded-md border border-white/10 bg-black object-contain" />
                })}
                <Button type="button" variant="secondary" size="sm" className="text-xs" disabled={waiting}
                  onClick={() => updateReferences(suggested)}>
                  {suggested[0].referenceVisualId === sampleId ? '使用画风样板' : suggested[0].referenceVisualId === guideId ? '使用分类参考图' : '使用推荐参考图'} · {suggested.length} 张
                </Button>
              </div>}
            {(limit > 0 || readOnly && draft.references.length > 0) && <ScriptAssetReferencesSection
              references={resolvedReferences}
              readOnly={readOnly}
              waiting={waiting}
              canQuickAttachAnchor={canQuickAttachAnchor}
              autoPrefillNotice={'实际发送 ' + draft.references.length + ' / ' + limit + ' 张'}
              onQuickAttachAnchor={quickAttachStyleAnchor}
              onCycleRole={cycleReferenceRole}
              onRemoveReference={removeReference}
              onOpenPicker={() => setSelecting(true)}
            />}
            {limit > 0 && !readOnly && draft.references.length > 0 && (
              <Button type="button" size="sm" variant="secondary" className="text-xs" disabled={waiting}
                onClick={appendReferenceHints}>将参考图用途写入提示词</Button>
            )}
          </div>

          {!readOnly && (
            <ScriptAssetDrawerFooter
              creating={creating}
              waiting={waiting}
              hasPreview={Boolean(image?.preview)}
              hasDeleteHandler={Boolean(onDelete)}
              canGenerate={Boolean(selected && size && references.length <= limit && activePromptText.trim()
                && !overLimit && (!loadingPreset || draft.prompt !== undefined))}
              activePromptText={activePromptText}
              isCurrentStyleAnchor={isCurrentStyleAnchor}
              isCurrentPrimary={owner.primaryVisualId === savedId}
              status={status}
              error={error}
              onDelete={() => { void remove() }}
              onCopyPrompt={() => { void copy() }}
              onGenerate={() => { void submit(true) }}
              onToggleStyleAnchor={() => { void toggleProjectStyleAnchor() }}
              onSaveDraft={() => { void submit(false) }}
              onSetPrimary={() => { void setPrimary() }}
            />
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
    <div className="min-w-0 space-y-1.5">
      <span className="block text-[11px] font-medium text-zinc-400">{label}</span>
      <div>{children}</div>
    </div>
  )
}
