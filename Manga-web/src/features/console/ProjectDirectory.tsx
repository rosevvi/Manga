import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { TFunction } from 'i18next'
import {
  ArrowRight,
  CircleCheck,
  Clock3,
  Film,
  FolderOpen,
  ImageOff,
  Monitor,
  Palette,
  Pencil,
  Plus,
  Search,
  Shield,
  Trash2,
} from 'lucide-react'
import {
  CUSTOM_ART_STYLE,
  PROJECT_ASPECT_RATIOS,
  PROJECT_STATUS,
  PROJECT_VISIBILITY_SCOPE,
} from '@/constants/project'
import MediaImage from '@/components/MediaImage'
import WorkspaceSelect from '@/components/WorkspaceSelect'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'

const ALL_PROJECTS = 'ALL'
const PROJECT_FILTERS = [ALL_PROJECTS, ...Object.values(PROJECT_STATUS)]
const PROJECT_SORT = { RECENT: 'recent', NAME: 'name', SHOTS: 'shots' } as const
const PROJECT_SORT_OPTIONS = [
  { value: PROJECT_SORT.RECENT, labelKey: 'projects.sortRecent' },
  { value: PROJECT_SORT.NAME, labelKey: 'projects.sortName' },
  { value: PROJECT_SORT.SHOTS, labelKey: 'projects.sortShots' },
]
const RECENT_PROJECT_LIMIT = 3

const lastEdited = (project: any) => project.updatedAt || project.createdAt
const shotCount = (project: any) => project.shotCount ?? 0

export interface ProjectDirectoryProps {
  projects: any[]
  loading: boolean
  error?: string
  actionError?: string
  onOpen: (project: any) => void
  onCreate: () => void
  onEdit: (project: any) => void
  onDelete: (project: any) => void
}

/** 项目目录视图（Obsidian 纯黑 Pro Studio 质感）。 */
export default function ProjectDirectory({
  projects,
  loading,
  error,
  actionError,
  onOpen,
  onCreate,
  onEdit,
  onDelete,
}: ProjectDirectoryProps) {
  const { t, i18n } = useTranslation()
  const locale = i18n.language
  const [query, setQuery] = useState('')
  const [status, setStatus] = useState<string>(ALL_PROJECTS)
  const [sort, setSort] = useState<string>(PROJECT_SORT.RECENT)

  const dateFormat = useMemo(
    () => new Intl.DateTimeFormat(locale, { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' }),
    [locale],
  )

  const recentProjects = useMemo(
    () => [...projects].sort((a, b) => (Date.parse(lastEdited(b)) || 0) - (Date.parse(lastEdited(a)) || 0)),
    [projects],
  )

  const keyword = query.trim().toLocaleLowerCase(locale)
  const visibleProjects = recentProjects.filter((project) => (
    (status === ALL_PROJECTS || project.status === status)
    && (!keyword || [
      project.name, project.description, project.genre, project.aspectRatio,
      project.artStyleName, project.artStyleDescription,
    ].some((value) => value?.toLocaleLowerCase(locale).includes(keyword)))
  ))

  if (sort === PROJECT_SORT.NAME) visibleProjects.sort((a, b) => a.name.localeCompare(b.name, locale))
  if (sort === PROJECT_SORT.SHOTS) visibleProjects.sort((a, b) => shotCount(b) - shotCount(a))

  const [featured, ...otherProjects] = visibleProjects
  const stats = [
    { icon: FolderOpen, label: 'projects.totalProjects', count: projects.length },
    { icon: Film, label: 'projects.totalShots', count: projects.reduce((sum, p) => sum + shotCount(p), 0) },
    { icon: Clock3, label: 'projectStatus.IN_PROGRESS', count: projects.filter((p) => p.status === PROJECT_STATUS.IN_PROGRESS).length },
    { icon: CircleCheck, label: 'projectStatus.COMPLETED', count: projects.filter((p) => p.status === PROJECT_STATUS.COMPLETED).length },
  ]

  return (
    <div className="mx-auto w-full max-w-[1320px] space-y-5 px-1 pb-10 text-[13px] animate-studio-fade">
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div className="space-y-1">
          <span className="block text-[11px] font-medium tracking-[0.16em] text-zinc-500 uppercase">
            {t('projects.eyebrow')}
          </span>
          <h1 id="projects-title" className="text-[20px] font-semibold tracking-tight text-zinc-50">
            {t('projects.title')}
          </h1>
          <p className="text-xs text-zinc-400">{t('projects.description')}</p>
        </div>
        <Button onClick={onCreate}>
          <Plus className="h-4 w-4" />
          <span>{t('projects.create')}</span>
        </Button>
      </header>

      <dl
        aria-label={t('projects.stats')}
        className="grid grid-cols-2 gap-3 lg:grid-cols-4"
      >
        {stats.map(({ icon: Icon, label, count }) => (
          <div
            key={label}
            className="flex items-center gap-3.5 rounded-2xl border border-white/[0.08] bg-[#111113] px-4 py-3.5 transition-colors hover:border-white/[0.14]"
          >
            <span className="inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-xl border border-white/[0.08] bg-[#19191d] text-zinc-300">
              <Icon size={18} aria-hidden="true" />
            </span>
            <div className="min-w-0">
              <dt className="truncate text-[11px] text-zinc-500">{t(label)}</dt>
              <dd className="mt-0.5 text-lg font-semibold tabular-nums text-zinc-50">
                {loading || error ? '—' : count.toLocaleString(locale)}
              </dd>
            </div>
          </div>
        ))}
      </dl>

      <div className="flex flex-wrap items-center gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-3">
        <div className="relative min-w-[220px] flex-1">
          <Search
            size={15}
            aria-hidden="true"
            className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-zinc-500"
          />
          <Input
            type="search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            aria-label={t('projects.search')}
            placeholder={t('projects.search')}
            className="pl-9"
          />
        </div>

        <div
          role="group"
          aria-label={t('projects.field.status')}
          className="inline-flex flex-wrap items-center gap-1 rounded-xl border border-white/[0.07] bg-[#0b0b0d] p-1"
        >
          {PROJECT_FILTERS.map((filter) => {
            const active = status === filter
            return (
              <button
                key={filter}
                type="button"
                aria-pressed={active}
                onClick={() => setStatus(filter)}
                className={cn(
                  'h-7 cursor-pointer rounded-lg px-2.5 text-xs font-medium transition-all duration-150',
                  active
                    ? 'bg-white text-zinc-950 shadow-xs'
                    : 'text-zinc-400 hover:bg-white/[0.05] hover:text-zinc-200',
                )}
              >
                {t(filter === ALL_PROJECTS ? 'projects.all' : `projectStatus.${filter}`)}
              </button>
            )
          })}
        </div>

        <div className="ml-auto flex items-center gap-2.5">
          <span aria-live="polite" className="text-xs text-zinc-500">
            {!loading && !error && t('projects.count', { count: visibleProjects.length })}
          </span>
          <div className="w-[148px]">
            <WorkspaceSelect
              label={t('projects.sort')}
              value={sort}
              onChange={(val) => setSort(String(val))}
              options={PROJECT_SORT_OPTIONS.map(({ value, labelKey }) => ({ value, label: t(labelKey) }))}
            />
          </div>
        </div>
      </div>

      {error && (
        <div role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-3 text-xs text-red-300">
          {error}
        </div>
      )}
      {actionError && (
        <div role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-3 text-xs text-red-300">
          {actionError}
        </div>
      )}

      {loading ? (
        <div role="status" className="rounded-2xl border border-white/[0.08] bg-[#111113] py-14 text-center text-sm text-zinc-400">
          {t('common.loading')}
        </div>
      ) : featured ? (
        <div className="space-y-6">
          <div className="grid grid-cols-1 gap-4 xl:grid-cols-[minmax(0,1fr)_320px]">
            <article className="grid grid-cols-1 gap-4 overflow-hidden rounded-2xl border border-white/[0.1] bg-[#111113] p-4 transition-colors hover:border-white/[0.18] md:grid-cols-[260px_minmax(0,1fr)]">
              <button
                type="button"
                aria-label={featured.name}
                onClick={() => onOpen(featured)}
                className="group relative grid aspect-[16/10] w-full cursor-pointer place-items-center overflow-hidden rounded-xl border border-white/[0.08] bg-[#18181c] md:aspect-auto md:h-full"
              >
                <ProjectCover project={featured} />
              </button>
              <div className="flex min-w-0 flex-col justify-between gap-3">
                <div className="space-y-2.5">
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="truncate text-lg font-semibold text-zinc-50">{featured.name}</h2>
                    <ProjectStatus project={featured} t={t} />
                  </div>
                  <p className="line-clamp-2 text-xs leading-relaxed text-zinc-400">
                    {featured.description || t('projects.descriptionUnset')}
                  </p>
                  <ProjectFacts project={featured} t={t} />
                  <ProjectActivity project={featured} dateFormat={dateFormat} t={t} />
                </div>
                <div className="flex flex-wrap items-center gap-2 pt-1">
                  <Button size="sm" onClick={() => onOpen(featured)}>
                    <span>{t('projects.open')}</span>
                    <ArrowRight size={14} aria-hidden="true" />
                  </Button>
                  <Button variant="secondary" size="sm" onClick={() => onEdit(featured)}>
                    <Pencil size={13} aria-hidden="true" />
                    <span>{t('common.edit')}</span>
                  </Button>
                  <Button
                    variant="ghost"
                    size="icon"
                    aria-label={t('common.delete')}
                    title={t('common.delete')}
                    className="hover:bg-red-500/12 hover:text-red-300"
                    onClick={() => onDelete(featured)}
                  >
                    <Trash2 size={14} />
                  </Button>
                </div>
              </div>
            </article>

            <section
              aria-labelledby="project-recent-title"
              className="flex flex-col gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4"
            >
              <h2 id="project-recent-title" className="text-xs font-semibold tracking-wide text-zinc-400 uppercase">
                {t('projects.recent')}
              </h2>
              <ul className="space-y-2">
                {recentProjects.slice(0, RECENT_PROJECT_LIMIT).map((project) => (
                  <li key={project.id}>
                    <button
                      type="button"
                      onClick={() => onOpen(project)}
                      className="group flex w-full cursor-pointer items-center gap-3 rounded-xl border border-transparent bg-[#16161a] p-2 text-left transition-all duration-150 hover:border-white/[0.14] hover:bg-[#1c1c21]"
                    >
                      <span className="relative grid h-10 w-14 shrink-0 place-items-center overflow-hidden rounded-lg border border-white/[0.08] bg-[#0d0d10]">
                        <ProjectCover project={project} />
                      </span>
                      <span className="min-w-0 flex-1">
                        <strong className="block truncate text-xs font-medium text-zinc-100">
                          {project.name}
                        </strong>
                        <span className="text-[11px] text-zinc-500">
                          <ProjectDate project={project} dateFormat={dateFormat} />
                        </span>
                      </span>
                      <ArrowRight
                        size={14}
                        aria-hidden="true"
                        className="shrink-0 text-zinc-500 transition-transform group-hover:translate-x-0.5 group-hover:text-zinc-200"
                      />
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          </div>

          {otherProjects.length > 0 && (
            <section aria-labelledby="project-list-title" className="space-y-3">
              <h2 id="project-list-title" className="text-sm font-semibold text-zinc-200">
                {t('projects.mine')}
              </h2>
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
                {otherProjects.map((project) => (
                  <article
                    key={project.id}
                    className="group flex flex-col overflow-hidden rounded-2xl border border-white/[0.08] bg-[#111113] transition-all duration-150 hover:border-white/[0.18] hover:bg-[#141417]"
                  >
                    <button
                      type="button"
                      aria-label={project.name}
                      onClick={() => onOpen(project)}
                      className="relative grid aspect-[16/9] w-full cursor-pointer place-items-center overflow-hidden border-b border-white/[0.06] bg-[#17171b]"
                    >
                      <ProjectCover project={project} />
                      <div className="absolute right-2.5 top-2.5">
                        <ProjectStatus project={project} t={t} />
                      </div>
                    </button>
                    <div className="flex flex-1 flex-col gap-2.5 p-4">
                      <button
                        type="button"
                        onClick={() => onOpen(project)}
                        className="cursor-pointer text-left text-sm font-semibold text-zinc-100 hover:text-white"
                      >
                        <strong className="line-clamp-1">{project.name}</strong>
                      </button>
                      <p className="line-clamp-2 text-xs leading-relaxed text-zinc-400">
                        {project.description || t('projects.descriptionUnset')}
                      </p>
                      <ProjectFacts project={project} t={t} />
                      <div className="mt-auto flex items-center justify-between gap-2 border-t border-white/[0.06] pt-3">
                        <ProjectActivity project={project} dateFormat={dateFormat} t={t} />
                        <div className="flex items-center gap-1">
                          <Button
                            variant="ghost"
                            size="icon"
                            aria-label={t('common.edit')}
                            title={t('common.edit')}
                            onClick={() => onEdit(project)}
                          >
                            <Pencil size={13} />
                          </Button>
                          <Button
                            variant="ghost"
                            size="icon"
                            aria-label={t('common.delete')}
                            title={t('common.delete')}
                            className="hover:bg-red-500/12 hover:text-red-300"
                            onClick={() => onDelete(project)}
                          >
                            <Trash2 size={13} />
                          </Button>
                        </div>
                      </div>
                    </div>
                  </article>
                ))}
              </div>
            </section>
          )}
        </div>
      ) : !error ? (
        <div className="flex flex-col items-center justify-center gap-3 rounded-2xl border border-dashed border-white/[0.12] bg-[#111113] px-6 py-14 text-center">
          <span className="inline-flex h-12 w-12 items-center justify-center rounded-2xl border border-white/[0.1] bg-[#1a1a1f] text-zinc-300">
            <FolderOpen size={24} />
          </span>
          <h2 className="text-base font-semibold text-zinc-100">
            {t(projects.length ? 'projects.noResults' : 'projects.empty')}
          </h2>
          <p className="max-w-md text-xs text-zinc-400">
            {t(projects.length ? 'projects.noResultsHint' : 'projects.emptyHint')}
          </p>
          {projects.length ? (
            <Button variant="secondary" onClick={() => { setQuery(''); setStatus(ALL_PROJECTS) }}>
              {t('projects.clearFilters')}
            </Button>
          ) : (
            <Button onClick={onCreate}>
              <Plus size={15} />
              <span>{t('projects.create')}</span>
            </Button>
          )}
        </div>
      ) : null}
    </div>
  )
}

function ProjectCover({ project }: { project: any }) {
  return (
    <MediaImage
      src={project.coverPreviewUrl || project.coverUrl}
      fallback={
        <div className="flex h-full w-full items-center justify-center text-zinc-600">
          <ImageOff size={22} aria-hidden="true" />
        </div>
      }
      className="absolute inset-0 h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]"
    />
  )
}

function ProjectStatus({ project, t }: { project: any; t: (key: string) => string }) {
  const status = project.status || PROJECT_STATUS.DRAFT
  const variant = status === PROJECT_STATUS.COMPLETED
    ? 'success'
    : status === PROJECT_STATUS.IN_PROGRESS
      ? 'default'
      : 'secondary'
  return <Badge variant={variant}>{t(`projectStatus.${status}`)}</Badge>
}

function ProjectFacts({ project, t }: { project: any; t: (key: string) => string }) {
  const style = project.artStyleName
    || (project.artStyle === CUSTOM_ART_STYLE ? t('projects.customArtStyle') : null)
  return (
    <ul className="flex flex-wrap gap-1.5 text-[11px] text-zinc-400">
      {project.genre && (
        <li className="rounded-md border border-white/[0.07] bg-white/[0.03] px-2 py-0.5">
          {project.genre}
        </li>
      )}
      <li className="inline-flex items-center gap-1 rounded-md border border-white/[0.07] bg-white/[0.03] px-2 py-0.5">
        <Monitor size={11} aria-hidden="true" />
        {project.aspectRatio || PROJECT_ASPECT_RATIOS[0].value}
      </li>
      {style && (
        <li className="inline-flex items-center gap-1 rounded-md border border-white/[0.07] bg-white/[0.03] px-2 py-0.5">
          <Palette size={11} aria-hidden="true" />
          {style}
        </li>
      )}
      <li className="inline-flex items-center gap-1 rounded-md border border-white/[0.07] bg-white/[0.03] px-2 py-0.5">
        <Shield size={11} aria-hidden="true" />
        {t(`projectVisibility.${project.visibilityScope || PROJECT_VISIBILITY_SCOPE.PRIVATE}`)}
      </li>
    </ul>
  )
}

function ProjectDate({ project, dateFormat }: { project: any; dateFormat: Intl.DateTimeFormat }) {
  const updated = lastEdited(project)
  return Number.isFinite(Date.parse(updated)) ? <time dateTime={updated}>{dateFormat.format(new Date(updated))}</time> : null
}

function ProjectActivity({
  project,
  dateFormat,
  t,
}: {
  project: any
  dateFormat: Intl.DateTimeFormat
  t: TFunction
}) {
  return (
    <div className="flex flex-wrap items-center gap-3 text-[11px] text-zinc-500">
      <span className="inline-flex items-center gap-1">
        <Film size={12} aria-hidden="true" />
        {t('projects.shotCount', { count: shotCount(project) })}
      </span>
      {Number.isFinite(Date.parse(lastEdited(project))) && (
        <span title={t('projects.recent')} className="inline-flex items-center gap-1">
          <Clock3 size={12} aria-hidden="true" />
          <ProjectDate project={project} dateFormat={dateFormat} />
        </span>
      )}
    </div>
  )
}
