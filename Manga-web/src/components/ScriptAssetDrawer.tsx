import { useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Copy, Image as ImageIcon, LoaderCircle, Maximize2, Plus, RotateCw, Star, Trash2, UserRound, X } from 'lucide-react'
import { PROMPT_DRAFT_FIELD } from '@/api/promptDraftApi'
import { toast } from '@/stores/toastStore'
import ChapterAssetImage from './ChapterAssetImage'
import { shortVisualKindLabel } from './ChapterAssetCatalog'
import ImageLightboxDialog from './ImageLightboxDialog'
import ModularVisualPromptEditor from './ModularVisualPromptEditor'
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
  modelOptions?: ImageModelOption[]
  modelError?: string
  accessToken: string
  projectId: number | string
  chapterId: number | string
  onSave?: (assetId: number, visualId: number | null, payload: any) => Promise<any>
  onGenerate?: (visualId: number) => Promise<any>
  onBaseline?: (assetId: number, visualId: number) => Promise<void>
  onDelete?: (assetId: number, visualId: number) => Promise<void>
  onClose?: (savedAssetId?: number | null, run?: any) => void
  readOnly?: boolean
}

/** 统一查看图片资料，剧本编辑态可以保存设置并提交生成（Obsidian 抽屉式弹窗）。 */
export default function ScriptAssetDrawer({
  asset,
  group,
  image,
  draftSlotId,
  initialVisualKind,
  initialLabel,
  assets,
  modelOptions = [],
  modelError,
  accessToken,
  projectId,
  chapterId,
  onSave,
  onGenerate,
  onBaseline,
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
  const [draft, setDraft] = useState(() => ({
    label: image?.displayName || initialLabel || '',
    prompt: image?.prompt || '',
    promptZh: image?.promptZh || '',
    model: image?.provider
      ? modelKey({ provider: image.provider, configId: image.modelConfigId, model: image.modelName })
      : '',
    size: image?.imageWidth && image?.imageHeight ? `${image.imageWidth}x${image.imageHeight}` : '',
    referenceVisualIds: image?.referenceVisualIds || [],
  }))
  const [selecting, setSelecting] = useState(false)
  const [previewExpanded, setPreviewExpanded] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [status, setStatus] = useState('')

  const creating = !savedId
  const owner = assets.find((item) => item.id === ownerId) || asset
  const groups = flattenChapterImageGroups(owner.groups)
  const types = groups.flatMap((item) => item.types.map((type) => ({ ...type, icon: ImageIcon })))
  const referenceGroups = groups
    .map((item) => ({
      ...item,
      images: item.images.filter((entry) => entry.preview && entry.id !== savedId),
    }))
    .filter((item) => item.images.length)
  const references = referenceGroups
    .flatMap((item) => item.images)
    .filter((entry) => draft.referenceVisualIds.includes(entry.id))
  const matchingModels = modelOptions.filter((item) => !references.length || item.supportsReferences)
  const selected = matchingModels.find((item) => modelKey(item) === draft.model)
    || (!draft.model ? matchingModels.find((item) => item.configId) || matchingModels[0] : null)
  const sizes = selected?.sizes || []
  const size = sizes.includes(draft.size) ? draft.size : sizes[0]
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
      referenceVisualIds: draft.referenceVisualIds,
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
  const generatedAt = image?.generatedAt
  const timeLabel = generatedAt
    ? new Date(generatedAt).toLocaleString(locale, { dateStyle: 'short', timeStyle: 'short' })
    : '—'

  const dismiss = () => {
    if (!busy) onClose?.(!image && savedId ? owner.id : null)
  }

  const changeDraft = (patch: Partial<typeof draft>) =>
    setDraft((current) => ({ ...current, ...patch }))

  const submit = async (generate: boolean) => {
    if (!onSave) return
    setBusy(true)
    setError('')
    setStatus('')
    try {
      const model = selected || modelOptions.find((item) => modelKey(item) === draft.model)
      const result = await onSave(owner.id, savedId, {
        visualKind: kind,
        displayName: draft.label,
        prompt: draft.prompt,
        promptZh: draft.promptZh,
        negativePrompt: '',
        negativePromptZh: '',
        provider: model?.provider ?? image?.provider ?? null,
        modelConfigId: model ? model.configId : image?.modelConfigId ?? null,
        modelName: model?.model ?? image?.modelName ?? null,
        imageWidth: imageWidth || null,
        imageHeight: imageHeight || null,
        referenceVisualIds: draft.referenceVisualIds,
      })
      clearPendingPromptDraft(promptResumeKey)
      setSavedId(result.id)
      const run = generate && onGenerate ? await onGenerate(result.id) : null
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
      await navigator.clipboard.writeText(draft.prompt)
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
          className="max-w-[640px] gap-0 p-0"
        >
          <header className="flex shrink-0 items-center justify-between gap-3 border-b border-white/[0.08] px-5 py-3.5">
            <DialogTitle className="text-[15px] font-semibold text-zinc-50">
              {creating ? '添加生成' : '图片详情'}
            </DialogTitle>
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
                    onChange={(id) => { setOwnerId(Number(id)); changeDraft({ referenceVisualIds: [] }) }}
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
            {!readOnly && references.length > 0 && !selected && (
              <p className="text-xs text-zinc-400">请选择支持参考图的模型。</p>
            )}

            <section aria-label="参考图" className="space-y-2.5 border-t border-white/[0.07] pt-3.5">
              <h3 className="flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
                <span>参考图</span>
                <small className="text-zinc-500">{references.length}</small>
              </h3>
              <div className="grid grid-cols-3 gap-2.5 sm:grid-cols-4">
                {references.map((item) => {
                  const content = (
                    <>
                      <span className="relative grid aspect-square w-full place-items-center overflow-hidden rounded-lg bg-[#0d0d10]">
                        <ChapterAssetImage preview={item.preview} />
                      </span>
                      <span className="truncate text-[11px] text-zinc-300">{item.label}</span>
                    </>
                  )
                  return readOnly ? (
                    <div key={item.id} className="flex flex-col gap-1.5 rounded-xl border border-white/[0.08] bg-[#16161a] p-1.5">
                      {content}
                    </div>
                  ) : (
                    <button
                      key={item.id}
                      type="button"
                      aria-haspopup="dialog"
                      aria-label={`更换参考图 ${item.label}`}
                      disabled={waiting}
                      onClick={() => setSelecting(true)}
                      className="flex cursor-pointer flex-col gap-1.5 rounded-xl border border-white/[0.08] bg-[#16161a] p-1.5 text-left transition-colors hover:border-white/[0.2]"
                    >
                      {content}
                    </button>
                  )
                })}
                {!readOnly && (
                  <button
                    type="button"
                    aria-haspopup="dialog"
                    disabled={waiting}
                    onClick={() => setSelecting(true)}
                    className="flex aspect-square cursor-pointer flex-col items-center justify-center gap-1.5 rounded-xl border border-dashed border-white/[0.15] bg-[#141418] text-xs text-zinc-400 transition-colors hover:border-white/[0.3] hover:text-zinc-100 disabled:opacity-45"
                  >
                    <Plus size={17} aria-hidden="true" />
                    <span>选择参考图</span>
                  </button>
                )}
              </div>
              {readOnly && !references.length && <p className="text-xs text-zinc-500">暂无参考图</p>}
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
                <Button variant="outline" size="sm" disabled={!draft.prompt.trim()} onClick={() => { void copy() }}>
                  <Copy size={13} />
                  <span>复制提示词</span>
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={waiting || !selected || !size || !draft.prompt.trim()}
                  onClick={() => { void submit(true) }}
                >
                  {waiting ? <LoaderCircle size={13} className="animate-spin" /> : <RotateCw size={13} />}
                  <span>{waiting ? '生成处理中' : image?.preview ? '重新生成' : '生成图片'}</span>
                </Button>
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
          assetName={owner.name}
          groups={referenceGroups}
          selectedIds={draft.referenceVisualIds}
          onClose={() => setSelecting(false)}
          onConfirm={(referenceVisualIds) => changeDraft({ referenceVisualIds })}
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
