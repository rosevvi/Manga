import { useState, type FormEvent } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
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
import { createProject, deleteProject, getArtStylePresets, updateProject } from '@/api/projectApi'
import {
  CUSTOM_ART_STYLE,
  PROJECT_ASPECT_RATIOS,
  PROJECT_LIMITS,
  PROJECT_STATUS,
  PROJECT_TYPES,
  PROJECT_VISIBILITY_SCOPE,
} from '@/constants/project'
import { toast } from '@/stores/toastStore'
import ImageInput from '@/components/ImageInput'
import MediaImage from '@/components/MediaImage'
import { useWorkspaceConfirm } from '@/components/WorkspaceConfirmDialog'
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
import ProjectDirectory from './ProjectDirectory'

interface ProjectFormState {
  name: string
  description: string
  coverUrl: string
  genre: string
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

interface ProjectModuleProps {
  accessToken?: string | null
  projects: any[]
  loading: boolean
  error?: string
  onProjectsChanged: () => void | Promise<unknown>
  onOpenProject: (project: any) => void
}

/** 项目列表与单屏双栏创建/编辑弹窗（TS + Tailwind + shadcn Dialog + TanStack Query + 悬浮 Toast）。 */
export default function ProjectModule({
  accessToken,
  projects,
  loading,
  error,
  onProjectsChanged,
  onOpenProject,
}: ProjectModuleProps) {
  const { t } = useTranslation()
  const confirm = useWorkspaceConfirm()
  const token = accessToken ?? ''
  const [editorOpen, setEditorOpen] = useState(false)
  const [editingProject, setEditingProject] = useState<any>(null)
  const [form, setForm] = useState<ProjectFormState>(EMPTY_PROJECT)
  const [actionError, setActionError] = useState('')
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<'name', string>>>({})
  const [artStyleMode, setArtStyleMode] = useState<'preset' | 'custom'>('preset')

  const presetsQuery = useQuery<any[]>({
    queryKey: ['art-style-presets', token],
    queryFn: () => getArtStylePresets(token),
    enabled: Boolean(editorOpen && token),
  })

  const saveMutation = useMutation({
    mutationFn: async (payload: ProjectFormState) => {
      if (editingProject) {
        return updateProject(token, editingProject.id, payload)
      }
      return createProject(token, payload)
    },
    onSuccess: async (savedProject) => {
      await onProjectsChanged()
      const wasCreate = !editingProject
      closeEditor()
      toast.success(wasCreate ? '项目已创建' : '项目设置已保存')
      if (wasCreate && savedProject?.id) onOpenProject(savedProject)
    },
    onError: (err: Error) => {
      toast.error(err.message, editingProject ? '保存项目失败' : '创建项目失败')
    },
  })

  const deleteMutation = useMutation({
    mutationFn: (projectId: number) => deleteProject(token, projectId),
    onSuccess: async () => {
      await onProjectsChanged()
      setActionError('')
      toast.success('项目已删除')
    },
    onError: (err: Error) => {
      setActionError(err.message)
      toast.error(err.message, '删除项目失败')
    },
  })

  const openCreate = () => {
    setEditingProject(null)
    setArtStyleMode('preset')
    setForm(EMPTY_PROJECT)
    setActionError('')
    setFieldErrors({})
    setEditorOpen(true)
  }

  const openEdit = (project: any) => {
    setEditingProject(project)
    setArtStyleMode(project.artStyle === CUSTOM_ART_STYLE ? 'custom' : 'preset')
    setForm({
      name: project.name,
      description: project.description ?? '',
      coverUrl: project.coverUrl ?? '',
      genre: project.genre ?? PROJECT_TYPES[0],
      aspectRatio: project.aspectRatio ?? PROJECT_ASPECT_RATIOS[0].value,
      visibilityScope: project.visibilityScope ?? PROJECT_VISIBILITY_SCOPE.PRIVATE,
      status: project.status,
      artStyle: project.artStyle ?? '',
      artStyleDescription: project.artStyleDescription ?? '',
      artStyleImagePrompt: project.artStyleImagePrompt ?? '',
      artStyleImageUrl: project.artStyleImageUrl ?? '',
    })
    setActionError('')
    setFieldErrors({})
    setEditorOpen(true)
  }

  const closeEditor = () => {
    setEditorOpen(false)
    setEditingProject(null)
    setFieldErrors({})
  }

  const updateForm = <K extends keyof ProjectFormState>(field: K, value: ProjectFormState[K]) => {
    setForm((current) => ({ ...current, [field]: value }))
    if (field === 'name' && fieldErrors.name) {
      setFieldErrors({})
    }
  }

  const selectPreset = (preset: any) => {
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
      artStyleImagePrompt: artStyleMode === 'custom' ? form.artStyleImagePrompt : '',
      artStyleImageUrl: artStyleMode === 'custom' ? form.artStyleImageUrl : '',
    })
  }

  const removeProject = async (project: any) => {
    const accepted = await confirm({
      title: t('confirm.deleteProjectTitle'),
      message: t('projects.deleteConfirm', { name: project.name }),
      confirmLabel: t('common.delete'),
      danger: true,
    })
    if (!accepted) return
    deleteMutation.mutate(project.id)
  }

  const artStylePresets = presetsQuery.data ?? []

  return (
    <section aria-labelledby="projects-title">
      <ProjectDirectory
        projects={projects}
        loading={loading}
        error={error}
        actionError={!editorOpen ? actionError : ''}
        onOpen={onOpenProject}
        onCreate={openCreate}
        onEdit={openEdit}
        onDelete={removeProject}
      />

      <Dialog open={editorOpen} onOpenChange={(open) => { if (!open) closeEditor() }}>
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
                  {editingProject ? form.name || t('projects.editTitle') : t('projects.createTitle')}
                </DialogTitle>
              </div>
            </DialogHeader>

            {/* 桌面双栏单屏布局：左栏基础配置与简介，右栏封面与画风 */}
            <div className="min-h-0 flex-1 overflow-y-auto px-5 py-3.5">
              <div className="grid grid-cols-1 gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.08fr)]">
                {/* 左栏：基础属性 */}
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

                {/* 右栏：项目封面与画风 */}
                <div className="space-y-3">
                  <ImageInput
                    compact
                    label={<Label className="text-xs">{t('projects.field.cover')}</Label>}
                    accessToken={token}
                    value={form.coverUrl}
                    previewUrl={form.coverUrl === editingProject?.coverUrl ? editingProject?.coverPreviewUrl : undefined}
                    maxLength={PROJECT_LIMITS.coverUrl}
                    uploadSubDir="project-covers"
                    onChange={(value: string) => updateForm('coverUrl', value)}
                    placeholder={t('projects.uploadUrlPlaceholder')}
                  />

                  <section
                    aria-label={t('projects.field.artStyle')}
                    className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#141418] p-3"
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <Label className="inline-flex items-center gap-1.5 text-xs">
                        <Palette size={12} className="text-zinc-400" />
                        {t('projects.field.artStyle')}
                      </Label>
                      <div
                        role="group"
                        aria-label={t('projects.field.artStyle')}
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

                    {artStyleMode === 'preset' ? (
                      presetsQuery.isLoading ? (
                        <div className="py-6 text-center text-xs text-zinc-500">{t('common.loading')}</div>
                      ) : (
                        <div className="grid max-h-[244px] grid-cols-3 gap-2 overflow-y-auto pr-0.5 sm:grid-cols-4">
                          {artStylePresets.map((preset) => {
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
                                    src={preset.referenceImagePath}
                                    fallback={
                                      <div className="flex h-full w-full items-center justify-center text-zinc-600">
                                        <ImageOff size={15} />
                                      </div>
                                    }
                                    className="absolute inset-0 h-full w-full object-cover"
                                  />
                                </span>
                                <strong className="truncate px-2 py-1 text-[11px] font-medium text-zinc-200">
                                  {preset.name}
                                </strong>
                              </button>
                            )
                          })}
                        </div>
                      )
                    ) : (
                      <div className="space-y-2.5">
                        <ImageInput
                          compact
                          label={<Label className="text-[11px]">{t('projects.field.artStyleImageUrl')}</Label>}
                          accessToken={token}
                          value={form.artStyleImageUrl}
                          previewUrl={
                            form.artStyleImageUrl === editingProject?.artStyleImageUrl
                              ? editingProject?.artStyleImagePreviewUrl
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
              <Button variant="secondary" size="sm" onClick={closeEditor}>{t('common.cancel')}</Button>
              <Button type="submit" size="sm" disabled={saveMutation.isPending}>
                {saveMutation.isPending && <LoaderCircle className="h-3.5 w-3.5 animate-spin" />}
                <span>{t(saveMutation.isPending ? 'common.saving' : 'common.save')}</span>
              </Button>
            </DialogFooter>
          </form>
        </DialogContent>
      </Dialog>
    </section>
  )
}
