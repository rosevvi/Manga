import { useEffect, useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  Check,
  Eye,
  ImageOff,
  LoaderCircle,
  Monitor,
  Palette,
  Shield,
  Sparkles,
  Type,
} from 'lucide-react'
import type { ArtStylePreset } from '@/api/systemConfigApi'
import { createProject, getArtStylePresets, updateProject } from '@/api/projectApi'
import {
  CUSTOM_ART_STYLE,
  PROJECT_ASPECT_RATIOS,
  PROJECT_LIMITS,
  PROJECT_STATUS,
  PROJECT_TYPES,
  VISUAL_THEMES,
  PROJECT_VISIBILITY_SCOPE,
} from '@/constants/project'
import { toast } from '@/stores/toastStore'
import ImageInput from '@/components/ImageInput'
import MediaImage from '@/components/MediaImage'
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Label } from '@/components/ui/label'
import { cn } from '@/lib/utils'

interface ProjectFormState {
  name: string
  description: string
  coverUrl: string
  genre: string
  visualTheme: string
  aspectRatio: string
  visibilityScope: string
  status: string
  artStyle: string
  artStyleDescription: string
  artStyleImagePrompt: string
  artStyleImageUrl: string
}

const EMPTY_PROJECT: ProjectFormState = {
  name: '',
  description: '',
  coverUrl: '',
  genre: PROJECT_TYPES[0],
  visualTheme: '',
  aspectRatio: PROJECT_ASPECT_RATIOS[0].value,
  visibilityScope: PROJECT_VISIBILITY_SCOPE.PRIVATE,
  status: PROJECT_STATUS.DRAFT,
  artStyle: '',
  artStyleDescription: '',
  artStyleImagePrompt: '',
  artStyleImageUrl: '',
}

const VISIBILITY_OPTIONS = [
  { value: PROJECT_VISIBILITY_SCOPE.PRIVATE, labelKey: 'projectVisibility.PRIVATE', icon: Shield },
  { value: PROJECT_VISIBILITY_SCOPE.TEAM, labelKey: 'projectVisibility.TEAM', icon: Eye },
  { value: PROJECT_VISIBILITY_SCOPE.PUBLIC, labelKey: 'projectVisibility.PUBLIC', icon: Sparkles },
] as const

function toFormState(project?: any | null): ProjectFormState {
  if (!project) return EMPTY_PROJECT
  return {
    name: project.name ?? '',
    description: project.description ?? '',
    coverUrl: project.coverUrl ?? '',
    genre: project.genre ?? PROJECT_TYPES[0],
    visualTheme: project.visualTheme ?? '',
    aspectRatio: project.aspectRatio ?? PROJECT_ASPECT_RATIOS[0].value,
    visibilityScope: project.visibilityScope ?? PROJECT_VISIBILITY_SCOPE.PRIVATE,
    status: project.status ?? PROJECT_STATUS.DRAFT,
    artStyle: project.artStyle ?? '',
    artStyleDescription: project.artStyleDescription ?? '',
    artStyleImagePrompt: project.artStyleImagePrompt ?? '',
    artStyleImageUrl: project.artStyleImageUrl ?? '',
  }
}

interface ProjectSettingsDialogProps {
  open: boolean
  accessToken: string
  project?: any | null
  onOpenChange: (open: boolean) => void
  onSaved?: (savedProject: any, wasCreate: boolean) => void | Promise<unknown>
}

/** 项目创建与编辑共用弹窗：基础规格、简介、封面与画风参考统一维护。 */
export default function ProjectSettingsDialog({
  open,
  accessToken,
  project,
  onOpenChange,
  onSaved,
}: ProjectSettingsDialogProps) {
  const { t } = useTranslation()
  const [form, setForm] = useState<ProjectFormState>(() => toFormState(project))
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<'name', string>>>({})
  const [artStyleMode, setArtStyleMode] = useState<'preset' | 'custom'>(
    project?.artStyle === CUSTOM_ART_STYLE ? 'custom' : 'preset',
  )

  useEffect(() => {
    if (!open) return
    setForm(toFormState(project))
    setArtStyleMode(project?.artStyle === CUSTOM_ART_STYLE ? 'custom' : 'preset')
    setFieldErrors({})
  }, [open, project])

  const client = useQueryClient()
  const presetsQuery = useQuery({
    queryKey: ['art-style-presets', accessToken, project?.id],
    staleTime: 0,
    queryFn: () => getArtStylePresets(accessToken, project?.id),
    enabled: Boolean(open && accessToken),
  })

  const saveMutation = useMutation({
    mutationFn: async (payload: ProjectFormState) => {
      if (project?.id) {
        return updateProject(accessToken, project.id, payload)
      }
      return createProject(accessToken, payload)
    },
    onSuccess: async (savedProject) => {
      const wasCreate = !project?.id
      if (project?.id) {
        void client.invalidateQueries({ queryKey: ['studio-style', String(project.id)] })
        void client.invalidateQueries({ queryKey: ['style-board', String(project.id)] })
      }
      onOpenChange(false)
      toast.success(wasCreate ? '项目已创建' : '项目设置已保存')
      await onSaved?.(savedProject, wasCreate)
    },
    onError: (err: Error) => {
      toast.error(err.message, project?.id ? '保存项目失败' : '创建项目失败')
    },
  })

  const updateForm = <K extends keyof ProjectFormState>(field: K, value: ProjectFormState[K]) => {
    setForm((current) => ({ ...current, [field]: value }))
    if (field === 'name' && fieldErrors.name) {
      setFieldErrors({})
    }
  }

  const selectPreset = (preset: ArtStylePreset) => {
    setForm((current) => ({
      ...current,
      artStyle: current.artStyle === preset.key ? '' : preset.key,
      artStyleDescription: '',
      artStyleImagePrompt: '',
      artStyleImageUrl: '',
    }))
  }

  const switchArtStyleMode = (mode: 'preset' | 'custom') => {
    setArtStyleMode(mode)
    setForm((current) => ({
      ...current,
      artStyle: mode === 'custom' ? CUSTOM_ART_STYLE : '',
      artStyleDescription: mode === 'custom' ? current.artStyleDescription : '',
      artStyleImagePrompt: mode === 'custom' ? current.artStyleImagePrompt : '',
      artStyleImageUrl: mode === 'custom' ? current.artStyleImageUrl : '',
    }))
  }

  const submitProject = (event: FormEvent) => {
    event.preventDefault()
    if (!form.name.trim()) {
      setFieldErrors({ name: t('common.fieldRequired') })
      toast.warning(t('common.fieldRequired'), t('projects.field.name'))
      return
    }
    saveMutation.mutate({
      ...form,
      artStyle: artStyleMode === 'custom' ? CUSTOM_ART_STYLE : form.artStyle,
      artStyleDescription: artStyleMode === 'custom' ? form.artStyleDescription : '',
      visualTheme: form.visualTheme.trim(),
      artStyleImagePrompt: form.artStyleImagePrompt,
      artStyleImageUrl: artStyleMode === 'custom' ? form.artStyleImageUrl : '',
    })
  }

  const artStylePresets = presetsQuery.data ?? []
  const selectedPreset = artStyleMode === 'preset'
    ? artStylePresets.find((preset: ArtStylePreset) => preset.key === form.artStyle) ?? null
    : null

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent
        closeLabel={t('common.close')}
        className="flex max-h-[92dvh] max-w-[960px] flex-col gap-0 overflow-hidden p-0"
      >
        <form onSubmit={submitProject} noValidate className="flex min-h-0 flex-1 flex-col">
          <DialogHeader className="shrink-0 border-b border-white/[0.08] px-5 py-3 pr-12">
            <div className="flex items-center gap-2.5">
              <span className="text-[10px] font-medium tracking-[0.16em] text-zinc-500 uppercase">
                {t('projects.editorEyebrow')}
              </span>
              <span className="h-3 w-px bg-white/[0.12]" aria-hidden="true" />
              <DialogTitle className="truncate text-base">
                {project?.id ? form.name || t('projects.editTitle') : t('projects.createTitle')}
              </DialogTitle>
            </div>
          </DialogHeader>

          <div className="min-h-0 flex-1 overflow-y-auto px-5 py-3.5">
            <div className="grid grid-cols-1 gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.08fr)]">
              <div className="space-y-3">
                <div className="space-y-1">
                  <Label htmlFor="project-name" className="text-xs">{t('projects.field.name')}</Label>
                  <Input
                    id="project-name"
                    maxLength={PROJECT_LIMITS.name}
                    value={form.name}
                    onChange={(event) => updateForm('name', event.target.value)}
                    className="h-8.5 text-[13px]"
                  />
                  {fieldErrors.name && <p className="text-[11px] text-red-400">{fieldErrors.name}</p>}
                </div>

                <section aria-label={t('projects.field.genre')} className="space-y-1.5">
                  <Label className="inline-flex items-center gap-1.5 text-xs">
                    <Type size={12} className="text-zinc-400" />
                    {t('projects.field.genre')}
                  </Label>
                  <div className="flex flex-wrap gap-1.5">
                    {PROJECT_TYPES.map((type) => {
                      const active = form.genre === type
                      return (
                        <button
                          key={type}
                          type="button"
                          onClick={() => updateForm('genre', type)}
                          className={cn(
                            'inline-flex h-7 cursor-pointer items-center gap-1 rounded-lg border px-2.5 text-xs font-medium transition-all duration-150',
                            active
                              ? 'border-white/40 bg-white text-zinc-950'
                              : 'border-white/[0.08] bg-[#16161a] text-zinc-300 hover:border-white/[0.18] hover:text-white',
                          )}
                        >
                          {active && <Check size={11} />}
                          <span>{type}</span>
                        </button>
                      )
                    })}
                  </div>
                </section>

                <section aria-label={t('projects.field.aspectRatio')} className="space-y-1.5">
                  <Label className="inline-flex items-center gap-1.5 text-xs">
                    <Monitor size={12} className="text-zinc-400" />
                    {t('projects.field.aspectRatio')}
                  </Label>
                  <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-4">
                    {PROJECT_ASPECT_RATIOS.map((ratio) => {
                      const active = form.aspectRatio === ratio.value
                      return (
                        <button
                          key={ratio.value}
                          type="button"
                          onClick={() => updateForm('aspectRatio', ratio.value)}
                          className={cn(
                            'flex cursor-pointer flex-col items-start rounded-lg border px-2.5 py-1.5 text-left transition-all duration-150',
                            active
                              ? 'border-white/40 bg-white/[0.1] text-white'
                              : 'border-white/[0.08] bg-[#16161a] text-zinc-300 hover:border-white/[0.18]',
                          )}
                        >
                          <strong className="text-xs font-semibold">{t(ratio.labelKey)}</strong>
                          <span className="text-[10px] leading-tight text-zinc-500">{t(ratio.descriptionKey)}</span>
                        </button>
                      )
                    })}
                  </div>
                </section>

                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <section className="space-y-1.5">
                    <Label className="inline-flex items-center gap-1.5 text-xs">
                      <Sparkles size={12} className="text-zinc-400" />
                      {t('projects.field.status')}
                    </Label>
                    <div className="flex flex-wrap gap-1">
                      {Object.values(PROJECT_STATUS).map((status) => {
                        const active = form.status === status
                        return (
                          <button
                            key={status}
                            type="button"
                            onClick={() => updateForm('status', status)}
                            className={cn(
                              'inline-flex h-7 cursor-pointer items-center gap-1 rounded-lg border px-2 text-[11px] font-medium transition-all',
                              active
                                ? 'border-white/40 bg-white text-zinc-950'
                                : 'border-white/[0.08] bg-[#16161a] text-zinc-300 hover:border-white/[0.18]',
                            )}
                          >
                            {active && <Check size={11} />}
                            <span>{t(`projectStatus.${status}`)}</span>
                          </button>
                        )
                      })}
                    </div>
                  </section>

                  <section className="space-y-1.5">
                    <Label className="inline-flex items-center gap-1.5 text-xs">
                      <Shield size={12} className="text-zinc-400" />
                      {t('projects.field.visibility')}
                    </Label>
                    <div className="flex flex-wrap gap-1">
                      {VISIBILITY_OPTIONS.map(({ value, labelKey, icon: Icon }) => {
                        const active = form.visibilityScope === value
                        return (
                          <button
                            key={value}
                            type="button"
                            onClick={() => updateForm('visibilityScope', value)}
                            className={cn(
                              'inline-flex h-7 cursor-pointer items-center gap-1 rounded-lg border px-2 text-[11px] font-medium transition-all',
                              active
                                ? 'border-white/40 bg-white text-zinc-950'
                                : 'border-white/[0.08] bg-[#16161a] text-zinc-300 hover:border-white/[0.18]',
                            )}
                          >
                            <Icon size={11} />
                            <span>{t(labelKey)}</span>
                          </button>
                        )
                      })}
                    </div>
                  </section>
                </div>

                <div className="space-y-1">
                  <Label htmlFor="project-desc" className="text-xs">{t('projects.field.description')}</Label>
                  <Textarea
                    id="project-desc"
                    maxLength={PROJECT_LIMITS.description}
                    rows={3}
                    value={form.description}
                    onChange={(event) => updateForm('description', event.target.value)}
                    className="min-h-[76px] text-xs leading-relaxed"
                  />
                </div>
              </div>

              <div className="space-y-3">
                <ImageInput
                  compact
                  label={<Label className="text-xs">{t('projects.field.cover')}</Label>}
                  accessToken={accessToken}
                  value={form.coverUrl}
                  previewUrl={form.coverUrl === project?.coverUrl ? project?.coverPreviewUrl : undefined}
                  maxLength={PROJECT_LIMITS.coverUrl}
                  uploadSubDir="project-covers"
                  onChange={(value: string) => updateForm('coverUrl', value)}
                  placeholder={t('projects.uploadUrlPlaceholder')}
                />

                <section className="space-y-2">
                  <Label htmlFor="project-theme" className="text-xs">题材风格</Label>
                  <div className="flex flex-wrap gap-1.5">
                    {VISUAL_THEMES.map(theme => (
                      <Button key={theme} size="sm" variant={form.visualTheme === theme ? 'default' : 'outline'}
                        className="h-7 rounded-lg px-2.5 text-xs" aria-pressed={form.visualTheme === theme}
                        onClick={() => updateForm('visualTheme', form.visualTheme === theme ? '' : theme)}>
                        {theme}
                      </Button>
                    ))}
                  </div>
                  <Input id="project-theme" className="h-8 text-xs" value={form.visualTheme}
                    maxLength={PROJECT_LIMITS.visualTheme} placeholder="也可自定义，如唐代历史、都市仙侠"
                    onChange={event => updateForm('visualTheme', event.target.value)} />
                </section>

                <section
                  aria-label="画面媒介"
                  className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#141418] p-3"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <Label className="inline-flex items-center gap-1.5 text-xs">
                      <Palette size={12} className="text-zinc-400" />
                      画面媒介
                    </Label>
                    <div
                      role="group"
                      aria-label="画面媒介"
                      className="inline-flex gap-1 rounded-lg border border-white/[0.08] bg-[#0b0b0d] p-0.5"
                    >
                      <button
                        type="button"
                        onClick={() => switchArtStyleMode('preset')}
                        className={cn(
                          'h-6 cursor-pointer rounded-md px-2 text-[11px] font-medium transition-colors',
                          artStyleMode === 'preset' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
                        )}
                      >
                        {t('projects.artStylePreset')}
                      </button>
                      <button
                        type="button"
                        onClick={() => switchArtStyleMode('custom')}
                        className={cn(
                          'h-6 cursor-pointer rounded-md px-2 text-[11px] font-medium transition-colors',
                          artStyleMode === 'custom' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
                        )}
                      >
                        {t('projects.artStyleCustom')}
                      </button>
                    </div>
                  </div>

                  <p className="text-[11px] leading-relaxed text-zinc-400">
                    各类资产共用核心画风。建议写明线条、上色与写实程度，构图和布光按图设置。修改只影响新建议稿。
                  </p>
                  {artStyleMode === 'preset' ? (
                    presetsQuery.isLoading ? (
                      <div className="py-6 text-center text-xs text-zinc-500">{t('common.loading')}</div>
                    ) : (
                      <div className="space-y-2.5">
                        {presetsQuery.isError && <p role="alert" className="text-xs text-red-300">画面媒介加载失败，请稍后重试。</p>}
                        {!presetsQuery.isError && !artStylePresets.length && (
                          <p className="py-3 text-xs text-zinc-400">暂无启用的画面媒介，仍可选择自定义。</p>
                        )}
                        <div className="grid max-h-[210px] grid-cols-3 gap-2 overflow-y-auto pr-0.5 sm:grid-cols-4">
                          {artStylePresets.map((preset: ArtStylePreset) => {
                            const active = form.artStyle === preset.key
                            return (
                              <button
                                key={preset.key}
                                type="button"
                                onClick={() => selectPreset(preset)}
                                className={cn(
                                  'flex cursor-pointer flex-col overflow-hidden rounded-lg border bg-[#111113] text-left transition-all',
                                  active
                                    ? 'border-white/60 ring-1 ring-white/40'
                                    : 'border-white/[0.08] hover:border-white/[0.2]',
                                )}
                              >
                                <span className="relative grid aspect-[16/10] w-full place-items-center overflow-hidden bg-[#19191d]">
                                  <MediaImage
                                    src={preset.previewUrl || preset.referenceImagePath}
                                    fallback={
                                      <div className="flex h-full w-full items-center justify-center text-zinc-600">
                                        <ImageOff size={15} />
                                      </div>
                                    }
                                    className="absolute inset-0 h-full w-full object-cover"
                                  />
                                </span>
                                <strong title={preset.name} className="max-w-full truncate px-2 py-1 text-[11px] font-medium text-zinc-200">
                                  {preset.name}{!preset.enabled && ' · 已停用'}
                                </strong>
                              </button>
                            )
                          })}
                        </div>

                        {selectedPreset && (
                          <div className="space-y-2 rounded-lg border border-white/[0.08] bg-[#101014] p-2.5 text-[11px]">
                            <div className="flex flex-wrap items-center justify-between gap-1.5">
                              <span className="font-medium text-zinc-200">
                                项目核心画风 · {selectedPreset.name}
                              </span>
                              <span className="rounded bg-emerald-500/12 px-1.5 py-0.5 text-[10px] text-emerald-300">
                                统一用于各类资产
                              </span>
                            </div>
                            {!selectedPreset.enabled && <p className="text-amber-300">此媒介已停用，当前项目仍可继续使用。</p>}
                            {selectedPreset.description && <p className="leading-relaxed text-zinc-400">{selectedPreset.description}</p>}
                            <div className="space-y-1 pt-0.5">
                              <Label className="text-[10px] text-zinc-400">
                                核心画风（留空沿用预设）
                              </Label>
                              <Textarea
                                maxLength={PROJECT_LIMITS.artStyleImagePrompt}
                                rows={2}
                                value={form.artStyleImagePrompt}
                                placeholder={selectedPreset.imagePromptZh}
                                onChange={(event) => updateForm('artStyleImagePrompt', event.target.value)}
                                className="min-h-20 resize-y text-xs leading-relaxed"
                              />
                            </div>
                            <details className="space-y-1.5 leading-relaxed text-zinc-400">
                              <summary className="cursor-pointer text-zinc-300">查看预设与画风排除项</summary>
                              <p className="whitespace-pre-wrap break-words">{selectedPreset.imagePromptZh}</p>
                              {selectedPreset.sheetStylePromptZh && !form.artStyleImagePrompt.trim() && (
                                <p>白底设定图补充 · {selectedPreset.sheetStylePromptZh}</p>
                              )}
                              {selectedPreset.negativePromptZh && <p>避免 · {selectedPreset.negativePromptZh}</p>}
                            </details>
                          </div>
                        )}
                      </div>
                    )
                  ) : (
                    <div className="space-y-2.5">
                      <ImageInput
                        compact
                        label={<Label className="text-[11px]">{t('projects.field.artStyleImageUrl')}</Label>}
                        accessToken={accessToken}
                        value={form.artStyleImageUrl}
                        previewUrl={
                          form.artStyleImageUrl === project?.artStyleImageUrl
                            ? project?.artStyleImagePreviewUrl
                            : undefined
                        }
                        maxLength={PROJECT_LIMITS.artStyleImageUrl}
                        uploadSubDir="art-style-references"
                        previewClassName="h-20"
                        onChange={(value: string) => updateForm('artStyleImageUrl', value)}
                        placeholder={t('projects.uploadUrlPlaceholder')}
                      />
                      <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                        <div className="space-y-1">
                          <Label className="text-[11px]">{t('projects.field.artStyleImagePrompt')}</Label>
                          <Textarea
                            maxLength={PROJECT_LIMITS.artStyleImagePrompt}
                            rows={2}
                            value={form.artStyleImagePrompt}
                            placeholder="例如，细线勾勒，透明水彩薄涂，柔和明暗，简化细碎纹理。"
                            onChange={(event) => updateForm('artStyleImagePrompt', event.target.value)}
                            className="min-h-[60px] text-xs"
                          />
                        </div>
                        <div className="space-y-1">
                          <Label className="text-[11px]">{t('projects.field.artStyleDescription')}</Label>
                          <Textarea
                            maxLength={PROJECT_LIMITS.artStyleDescription}
                            rows={2}
                            value={form.artStyleDescription}
                            onChange={(event) => updateForm('artStyleDescription', event.target.value)}
                            className="min-h-[60px] text-xs"
                          />
                        </div>
                      </div>
                    </div>
                  )}
                </section>
              </div>
            </div>
          </div>

          <DialogFooter className="shrink-0 border-t border-white/[0.08] bg-[#101013] px-5 py-3">
            <Button variant="secondary" size="sm" onClick={() => onOpenChange(false)}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" size="sm" disabled={saveMutation.isPending}>
              {saveMutation.isPending && <LoaderCircle className="h-3.5 w-3.5 animate-spin" />}
              <span>{t(saveMutation.isPending ? 'common.saving' : 'common.save')}</span>
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
