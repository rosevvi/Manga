export type ProjectStage = 'OVERVIEW' | 'SCRIPT' | 'SCRIPT_CHAPTER' | 'STORYBOARD' | 'GENERATION'

export interface ProjectSummary {
  id: number
  name: string
  description?: string | null
  coverUrl?: string | null
  artStyle?: string | null
  aspectRatio?: string | null
  workflowStage?: string | null
  chapterCount?: number
  shotCount?: number
  updatedAt?: string
  createdAt?: string
}

export interface ChapterSummary {
  id: number
  chapterNumber?: number
  title: string
  synopsis?: string | null
  revision?: number
  sourceType?: string
}

export interface ChapterDetail extends ChapterSummary {
  rawContent?: string | null
  scenes?: unknown[]
}

export interface ActiveBackgroundTask {
  id: string | number
  title: string
  status: string
  completedUnits?: number
  totalUnits?: number
  currentUnit?: string | null
}

export interface ProjectWorkspaceSnapshot {
  project: ProjectSummary
  script?: {
    chapters: ChapterSummary[]
  } | null
  tasks?: ActiveBackgroundTask[]
}
