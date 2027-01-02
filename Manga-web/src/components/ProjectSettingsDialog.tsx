import { useEffect, useState, type FormEvent } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  Check,
  Eye,
  LoaderCircle,
  Monitor,
  Shield,
  Sparkles,
  Type,
} from 'lucide-react'
import { createProject, updateProject } from '@/api/projectApi'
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
import ProjectArtStyleFields, { type ProjectArtStyle } from './ProjectArtStyleFields'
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

interface ProjectFormState extends ProjectArtStyle {
  name: string
  description: string
  coverUrl: string
  genre: string
  visualTheme: string
  aspectRatio: string
  visibilityScope: string
  status: string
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
    artStyleImagePrompt: project.artStyleImagePrompt || undefined,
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
  const [styleBusy, setStyleBusy] = useState(false)

  useEffect(() => {
    if (!open) return
    setForm(toFormState(project))
    setStyleBusy(false)
    setFieldErrors({})
  }, [open, project])

  const client = useQueryClient()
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

  const submitProject = (event: FormEvent) => {
    event.preventDefault()
    if (styleBusy || saveMutation.isPending) return
    if (!form.name.trim()) {
      setFieldErrors({ name: t('common.fieldRequired') })
      toast.warning(t('common.fieldRequired'), t('projects.field.name'))
      return
    }
    saveMutation.mutate({
      ...form,
      visualTheme: form.visualTheme.trim(),
      artStyle: form.artStyle || (form.artStyleImageUrl ? CUSTOM_ART_STYLE : ''),
      artStyleImagePrompt: form.artStyleImagePrompt?.trim() ?? '',
    })
  }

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
            <div className="grid grid-cols-1 gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.06fr)]">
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

                <div className="grid grid-cols-1 gap-2 sm:grid-cols-[1fr_auto]">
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

                {open && (
                  <ProjectArtStyleFields
                    key={project?.id}
                    accessToken={accessToken}
                    projectId={project?.id}
                    value={form}
                    previewUrl={form.artStyleImageUrl === project?.artStyleImageUrl ? project?.artStyleImagePreviewUrl : undefined}
                    onChange={patch => setForm(current => ({ ...current, ...patch }))}
                    onBusyChange={setStyleBusy}
                  />
                )}
              </div>
            </div>
          </div>

          <DialogFooter className="shrink-0 border-t border-white/[0.08] bg-[#101013] px-5 py-3">
            <Button variant="secondary" size="sm" onClick={() => onOpenChange(false)}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" size="sm" disabled={styleBusy || saveMutation.isPending}>
              {saveMutation.isPending && <LoaderCircle className="h-3.5 w-3.5 animate-spin" />}
              <span>{t(saveMutation.isPending ? 'common.saving' : 'common.save')}</span>
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
