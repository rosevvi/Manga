export interface ProjectSummary {
  id: number
  name: string
  description?: string | null
  coverUrl?: string | null
  coverPreviewUrl?: string | null
  genre?: string | null
  visualTheme?: string | null
  artStyle?: string | null
  artStyleName?: string | null
  artStyleDescription?: string | null
  artStyleImagePrompt?: string | null
  artStyleImageUrl?: string | null
  artStyleImagePreviewUrl?: string | null
  aspectRatio?: string | null
  visibilityScope?: string | null
  status?: string | null
  workflowStage?: string | null
  chapterCount?: number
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

export interface ActiveBackgroundTask {
  id: string | number
  projectId?: number
  taskType?: string
  title: string
  status: string
  completedUnits?: number
  totalUnits?: number
  failedUnits?: number
  currentUnit?: string | null
  lastError?: string | null
  createdAt?: string | null
}

export type ProjectAssetKind = 'CHARACTER' | 'SCENE' | 'PROP'

export interface ProjectStyleSummary {
  key?: string | null
  name?: string | null
  custom: boolean
  description?: string | null
  imagePrompt?: string | null
  referenceImageUrl?: string | null
}

export interface ProjectPipelineSummary {
  hasScript: boolean
  scriptId?: number | null
  scriptTitle?: string | null
  scriptSynopsis?: string | null
  chapterCount: number
  totalWordCount: number
  sceneCount: number
  totalAssetCount: number
  characterCount: number
  sceneAssetCount: number
  propCount: number
  assetReadyCount: number
}

export interface ProjectOverviewAssetItem {
  id: number
  assetKind: ProjectAssetKind
  displayName: string
  roleLabel?: string | null
  overview?: string | null
  identityDescription?: string | null
  ageGroup?: string | null
  appearanceDescription?: string | null
  costumeDescription?: string | null
  locationDescription?: string | null
  environmentDescription?: string | null
  lightingDescription?: string | null
  materialDescription?: string | null
  previewUrl?: string | null
  hasPrimaryVisual: boolean
  visualCount: number
  generatedVisualCount: number
  generating: boolean
  chapterCount: number
  firstChapterId?: number | null
  firstChapterTitle?: string | null
}

export interface ProjectAssetBible {
  totalCount: number
  readyCount: number
  characterCount: number
  sceneCount: number
  propCount: number
  items: ProjectOverviewAssetItem[]
}

export interface ProjectChapterProgress {
  id: number
  chapterNumber: number
  title: string
  synopsis?: string | null
  parseStatus?: string | null
  wordCount: number
  sceneCount: number
  assetCount: number
  assetReadyCount: number
  updatedAt?: string | null
}

export interface ProjectAttentionRun {
  runId: string
  conversationId?: string | null
  operationType: string
  targetId?: number | null
  status: string
  hasPendingApproval: boolean
  errorMessage?: string | null
  createdAt?: string | null
  updatedAt?: string | null
}

export interface ProjectAttentionSummary {
  activeRunCount: number
  waitingRunCount: number
  pendingApprovalCount: number
  activeScriptTaskCount: number
  runs: ProjectAttentionRun[]
  scriptTasks: ActiveBackgroundTask[]
}

export interface ProjectOverviewSnapshot {
  project: ProjectSummary
  workflowStage?: string | null
  artStyle?: ProjectStyleSummary | null
  pipeline: ProjectPipelineSummary
  boards: { chapters: number; beats: number; scripts: number; active: number }
  assets: ProjectAssetBible
  chapters: ProjectChapterProgress[]
  attention: ProjectAttentionSummary
}

/** 图片生成模型选项（由 /generation-jobs/options 返回）。 */
export interface ImageGenerationModelOption {
  provider: string
  configId?: number | null
  name: string
  model: string
  sizes?: string[]
  supportsReferences?: boolean
  referenceSizes?: string[]
  maxReferenceImages?: number
}

/** 项目资产列表条目（由 /projects/{id}/assets 返回）。 */
export interface ProjectAssetListItem {
  id: number
  assetKind: ProjectAssetKind
  displayName: string
}

/** 资产图片项保存请求载荷。 */
export interface AssetVisualSavePayload {
  visualKind: string
  variantId?: number | null
  viewTemplateId?: number | null
  displayName: string
  prompt: string
  negativePrompt: string
  provider: string | null
  modelConfigId: number | null | undefined
  modelName: string | null
  imageWidth: number | null
  imageHeight: number | null
  projectStyleReference?: string | null
  referenceVisualIds: number[]
  references: Array<{ referenceVisualId: number; role: 'SUBJECT' | 'STYLE_ANCHOR' | 'WORLD_ENV' }>
}

/** 资产图片项保存响应。 */
export interface AssetVisualSaveResult {
  id: number
}

/** 手动触发的创作运行回执。 */
export interface ManualCreativeRunReceipt {
  runId: string
  status?: string | null
}

/** 剧本工作区章节视图。 */
export interface ScriptWorkspaceChapter extends ChapterSummary {
  updatedAt?: string | null
}
