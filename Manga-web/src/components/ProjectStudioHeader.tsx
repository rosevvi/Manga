import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { BookOpen, ChevronRight, Clapperboard, Film, LoaderCircle, Sparkles, Video } from 'lucide-react'
import MediaImage from './MediaImage'
import { openCreativeTask } from './creativeTaskEvents'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'

const STUDIO_STAGES = [
  { value: 'OVERVIEW', label: '项目概览', icon: Clapperboard },
  { value: 'SCRIPT', label: '剧本', icon: BookOpen },
  { value: 'STORYBOARD', label: '分镜', icon: Film },
  { value: 'GENERATION', label: '视频', icon: Video },
] as const

interface StudioProjectMeta {
  name?: string
  genre?: string
  coverPreviewUrl?: string
  coverUrl?: string
  updatedAt?: string
  status?: string
}

interface ProjectStudioHeaderProps {
  project?: StudioProjectMeta | null
  projectId: number | string
  stage: string
  summary?: string
  loading?: boolean
  onBack?: () => void
  onNavigateStage?: (stage: string) => void
  children?: ReactNode
}

/** 项目工作区共用页头与四阶段导航（Obsidian 纯黑工作室质感）。 */
export default function ProjectStudioHeader({
  project,
  projectId,
  stage,
  summary,
  loading = false,
  onBack,
  onNavigateStage,
  children,
}: ProjectStudioHeaderProps) {
  const { t, i18n } = useTranslation()
  const locale = i18n.language
  const stageLabel = STUDIO_STAGES.find((item) => item.value === stage)?.label ?? '项目概览'
  const updated = project?.updatedAt
  const metadata = [project?.genre, summary].filter(Boolean).join(' · ')

  return (
    <div className="shrink-0 space-y-2">
      <nav aria-label="当前位置" className="flex flex-wrap items-center gap-1.5 text-xs text-zinc-500">
        <button
          type="button"
          onClick={onBack}
          className="cursor-pointer rounded px-1 py-0.5 transition-colors hover:text-zinc-200"
        >
          项目
        </button>
        <ChevronRight size={13} aria-hidden="true" className="text-zinc-600" />
        {project && (
          <>
            <button
              type="button"
              onClick={() => onNavigateStage?.('OVERVIEW')}
              className="max-w-[200px] cursor-pointer truncate rounded px-1 py-0.5 transition-colors hover:text-zinc-200"
            >
              {project.name}
            </button>
            <ChevronRight size={13} aria-hidden="true" className="text-zinc-600" />
          </>
        )}
        <span aria-current="page" className="font-medium text-zinc-200">{stageLabel}</span>
      </nav>

      <header className="flex flex-wrap items-center gap-3 rounded-xl border border-white/[0.08] bg-[#111113] px-3.5 py-2">
        <div className="flex h-9 w-9 shrink-0 items-center justify-center overflow-hidden rounded-lg border border-white/[0.1] bg-[#19191d]">
          <MediaImage
            src={project?.coverPreviewUrl || project?.coverUrl}
            fallback={<Clapperboard size={18} aria-hidden="true" className="text-zinc-500" />}
          />
        </div>

        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <h1 title={project?.name} className="truncate text-[15px] font-semibold tracking-tight text-zinc-50">
              {project?.name || stageLabel}
            </h1>
            {project?.status && (
              <Badge variant={statusBadgeVariant(project.status)} className="text-[10px]">
                {t(`projectStatus.${project.status}`)}
              </Badge>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-2 text-[11px] text-zinc-400">
            {metadata && <small title={metadata} className="truncate text-[11px] text-zinc-400">{metadata}</small>}
            {updated && Number.isFinite(Date.parse(updated)) && (
              <time
                dateTime={updated}
                title={t('projects.recent')}
                className="text-[11px] text-zinc-500"
              >
                {new Date(updated).toLocaleString(locale, {
                  month: 'short',
                  day: 'numeric',
                  hour: '2-digit',
                  minute: '2-digit',
                })}
              </time>
            )}
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <Button
            variant="secondary"
            size="sm"
            onClick={() => openCreativeTask(undefined, projectId)}
          >
            <Sparkles className="h-3.5 w-3.5" />
            <span>项目管理助手</span>
          </Button>
          {children}
        </div>
      </header>

      <nav
        aria-label="项目创作阶段"
        className="flex flex-wrap items-center gap-1 border-b border-white/[0.08] pb-1.5"
      >
        {STUDIO_STAGES.map(({ value, label, icon: Icon }) => {
          const active = value === stage
          return (
            <button
              key={value}
              type="button"
              aria-current={active ? 'page' : undefined}
              onClick={() => onNavigateStage?.(value)}
              className={cn(
                'relative inline-flex h-7 cursor-pointer items-center gap-1.5 rounded-lg px-2.5 text-xs font-medium transition-all duration-150',
                active
                  ? 'bg-white text-zinc-950 shadow-xs'
                  : 'text-zinc-400 hover:bg-white/[0.06] hover:text-zinc-100',
              )}
            >
              <Icon size={13} aria-hidden="true" />
              <span>{label}</span>
            </button>
          )
        })}
        {loading && (
          <small role="status" className="ml-auto inline-flex items-center gap-1.5 text-xs text-zinc-500">
            <LoaderCircle className="h-3 w-3 animate-spin" />
            <span>正在刷新…</span>
          </small>
        )}
      </nav>
    </div>
  )
}

function statusBadgeVariant(status: string): 'default' | 'secondary' | 'success' | 'warning' {
  if (status === 'COMPLETED') return 'success'
  if (status === 'IN_PROGRESS') return 'default'
  return 'secondary'
}
