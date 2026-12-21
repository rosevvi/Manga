import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Compass, Image as ImageIcon, UserRound, X } from 'lucide-react'
import { listProjectReferenceVisuals } from '@/api/projectAssetApi'
import { PROMPT_DRAFT_FIELD, PROMPT_LANGUAGE, type PromptLanguage } from '@/api/promptDraftApi'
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
  buildAutoRecommendedReferences,
  nextReferenceRole,
  resolveRecommendedImageSize,
  type AssetVisualReferenceItem,
  type ProjectReferenceVisualOption,
  type WorldVisualBibleResponse,
} from '@/types/worldVisualBible'
import { shortVisualKindLabel } from './ChapterAssetCatalog'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import ImageLightboxDialog from './ImageLightboxDialog'
import ModularVisualPromptEditor from './ModularVisualPromptEditor'
import type { BilingualDisplayState } from './PromptDraftControl'
import { buildPromptDraftResumeKey, clearPendingPromptDraft } from './pendingPromptDraftStore'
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
  prompt: string
  promptZh: string
  model: string
  size: string
  references: AssetVisualReferenceItem[]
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
  modelOptions?: ImageGenerationModelOption[]
  modelError?: string
  accessToken: string
  projectId: number | string
  chapterId: number | string
  onSave?: (
    assetId: number,
    visualId: number | null,
    payload: AssetVisualSavePayload,
  ) => Promise<AssetVisualSaveResult>
  onGenerate?: (visualId: number, promptLanguage?: PromptLanguage) => Promise<ManualCreativeRunReceipt | null>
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
  const { t, i18n } = useTranslation()
  const confirm = useWorkspaceConfirm()
  const locale = i18n.language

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
  const [projectRefsLoaded, setProjectRefsLoaded] = useState(false)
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

  // 1. 初始化项目级跨资产参考图与画风锚点（仅在项目或凭证变化时拉取一次，切换图片类型/所属对象绝不重复请求）
  useEffect(() => {
    let active = true
    setProjectRefsLoaded(false)
    Promise.all([
      listProjectReferenceVisuals(accessToken, projectId).catch(() => [] as ProjectReferenceVisualOption[]),
      getWorldVisualBible(accessToken, projectId).catch(() => null as WorldVisualBibleResponse | null),
    ]).then(([options, bibleResp]) => {
      if (!active) return
      setProjectRefOptions(options)
      setStyleAnchorVisualId(bibleResp?.styleAnchorVisualId ?? null)
      setProjectRefsLoaded(true)
    })
    return () => { active = false }
  }, [accessToken, projectId])

  // 2. 纯内存状态同步：新建图片且用户尚未手工调整参考图时，按当前对象/类型自动推荐母场景与画风锚点
  useEffect(() => {
    if (!projectRefsLoaded || referencesTouchedRef.current || savedId || readOnly) return
    const recommended = buildAutoRecommendedReferences({
      targetAssetId: owner.id,
      targetAssetKind: owner.assetKind,
      targetParentAssetId: owner.parentAssetId,
      visualKind: kind,
      options: projectRefOptions,
      styleAnchorVisualId,
    })
    if (recommended.length > 0) {
      setDraft((current) => (current.references.length > 0 ? current : { ...current, references: recommended }))
      setAutoPrefillNotice(t('assetDrawer.refs.autoPrefilled'))
    }
  }, [
    projectRefsLoaded,
    owner.id,
    owner.assetKind,
    owner.parentAssetId,
    kind,
    savedId,
    readOnly,
    projectRefOptions,
    styleAnchorVisualId,
    t,
  ])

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

  const changeDraft = (patch: Partial<AssetDraftFormState>) =>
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
          <header className="flex shrink-0 items-center justify-between gap-3 border-b border-white/[0.08] px-5 py-3.5">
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

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
              <AssetField label={t('assetDrawer.field.visualKind')}>
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{types.find((type) => type.value === kind)?.label ?? '—'}</span>
                ) : (
                  <WorkspaceSelect
                    label={t('assetDrawer.field.visualKind')}
                    value={kind}
                    options={types}
                    disabled={!creating || waiting}
                    onChange={(val) => setKind(String(val))}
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
                      setOwnerId(Number(id))
                      referencesTouchedRef.current = false
                      changeDraft({ references: [] })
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
                    placeholder={types.find((type) => type.value === kind)?.label}
                    onChange={(event) => changeDraft({ label: event.target.value })}
                  />
                )}
              </AssetField>
            </div>

            <ModularVisualPromptEditor
              key={`${promptScope}:prompt`}
              label={t('assetDrawer.field.prompt')}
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
              <AssetField label={t('assetDrawer.field.size')}>
                {readOnly ? (
                  <span className="text-xs text-zinc-200">{draft.size ? sizeLabel(draft.size) : '—'}</span>
                ) : (
                  <WorkspaceSelect
                    label={t('assetDrawer.field.size')}
                    value={size || ''}
                    options={sizes.map((value) => ({ value, label: sizeLabel(value) }))}
                    disabled={!sizes.length || waiting}
                    onChange={(value) => changeDraft({ size: String(value) })}
                  />
                )}
              </AssetField>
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
                    onChange={(model) => changeDraft({ model: String(model) })}
                  />
                )}
              </AssetField>
              <AssetField label={t('assetDrawer.field.generatedAt')}>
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
              <p className="text-xs text-zinc-400">{t('assetDrawer.selectRefModelHint')}</p>
            )}

            <ScriptAssetReferencesSection
              references={resolvedReferences}
              readOnly={readOnly}
              waiting={waiting}
              canQuickAttachAnchor={canQuickAttachAnchor}
              autoPrefillNotice={autoPrefillNotice}
              onQuickAttachAnchor={quickAttachStyleAnchor}
              onCycleRole={cycleReferenceRole}
              onRemoveReference={removeReference}
              onOpenPicker={() => setSelecting(true)}
            />
          </div>

          {!readOnly && (
            <ScriptAssetDrawerFooter
              creating={creating}
              waiting={waiting}
              translating={promptState.translating}
              hasPreview={Boolean(image?.preview)}
              hasDeleteHandler={Boolean(onDelete)}
              canGenerate={Boolean(selected && size)}
              activePromptText={activePromptText}
              promptLanguage={promptState.lang}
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
    <div className="space-y-1.5">
      <span className="block text-[11px] font-medium text-zinc-400">{label}</span>
      <div>{children}</div>
    </div>
  )
}
