/** 项目与分镜接口、状态及表单限制。 */
export const PROJECT_ENDPOINTS = Object.freeze({
  projects: '/projects',
  artStylePresets: '/projects/presets/art-styles',
  imageUploads: '/uploads/images',
  audioUploads: '/uploads/audios',
} as const)

export const PROJECT_STATUS = Object.freeze({
  DRAFT: 'DRAFT',
  IN_PROGRESS: 'IN_PROGRESS',
  COMPLETED: 'COMPLETED',
  ARCHIVED: 'ARCHIVED',
} as const)

export const STORYBOARD_SHOT_STATUS = Object.freeze({
  DRAFT: 'DRAFT',
  READY: 'READY',
  COMPLETED: 'COMPLETED',
} as const)

/** 剧本章节关联资产的稳定分类。 */
export const CHAPTER_ASSET_CATEGORY = Object.freeze({
  CHARACTER: 'characters',
  SCENE: 'scenes',
  PROP: 'props',
} as const)

export const PROJECT_VISIBILITY_SCOPE = Object.freeze({
  PUBLIC: 'PUBLIC',
  PRIVATE: 'PRIVATE',
  TEAM: 'TEAM',
} as const)

export const PROJECT_TYPES = Object.freeze(['漫剧', '短剧', '动画', '宣传片', 'MV'] as const)

export const PROJECT_ASPECT_RATIOS = Object.freeze([
  { value: '16:9', labelKey: 'projects.aspectRatio.16_9', descriptionKey: 'projects.aspectRatio.landscape' },
  { value: '9:16', labelKey: 'projects.aspectRatio.9_16', descriptionKey: 'projects.aspectRatio.vertical' },
  { value: '1:1', labelKey: 'projects.aspectRatio.1_1', descriptionKey: 'projects.aspectRatio.square' },
  { value: '4:3', labelKey: 'projects.aspectRatio.4_3', descriptionKey: 'projects.aspectRatio.classic' },
] as const)

export const CUSTOM_ART_STYLE = 'custom'

export const PROJECT_LIMITS = Object.freeze({
  name: 120,
  description: 1000,
  coverUrl: 1024,
  genre: 64,
  aspectRatio: 20,
  artStyle: 64,
  artStyleDescription: 2000,
  artStyleImagePrompt: 2000,
  artStyleImageUrl: 1024,
  chapterTitle: 120,
  shotTitle: 120,
  shotSceneName: 120,
  shotType: 32,
  shotCameraMovement: 64,
  shotDurationSeconds: 3600,
  shotContent: 2000,
  shotDialogue: 2000,
  shotSoundEffect: 500,
  shotImageUrl: 1024,
  shotNotes: 6000,
  shotVideoPrompt: 15000,
} as const)

export function projectEndpoint(projectId: string | number): string {
  return `${PROJECT_ENDPOINTS.projects}/${encodeURIComponent(String(projectId))}`
}

export function projectWorkspaceEndpoint(projectId: string | number): string {
  return `${projectEndpoint(projectId)}/workspace`
}

export function projectOverviewEndpoint(projectId: string | number): string {
  return `${projectEndpoint(projectId)}/overview`
}

export function projectScriptAnalysisEndpoint(projectId: string | number): string {
  return `${projectScriptEndpoint(projectId)}/analysis`
}

export function projectWorkflowStageEndpoint(projectId: string | number): string {
  return `${projectEndpoint(projectId)}/workflow-stage`
}

export function projectScriptEndpoint(projectId: string | number): string {
  return `${projectEndpoint(projectId)}/script`
}

export function projectScriptImportEndpoint(projectId: string | number): string {
  return `${projectScriptEndpoint(projectId)}/import`
}

export function projectScriptGenerateEndpoint(projectId: string | number): string {
  return `${projectScriptEndpoint(projectId)}/generate`
}

export function projectScriptChapterEndpoint(projectId: string | number, chapterId: string | number): string {
  return `${projectScriptEndpoint(projectId)}/chapters/${encodeURIComponent(String(chapterId))}`
}

export function projectScriptChapterImportEndpoint(projectId: string | number): string {
  return `${projectScriptEndpoint(projectId)}/chapters/import`
}

export function projectMembersEndpoint(projectId: string | number): string {
  return `${projectEndpoint(projectId)}/members`
}

export function storyboardShotsEndpoint(projectId: string | number): string {
  return `${projectEndpoint(projectId)}/storyboard-shots`
}

export function storyboardShotEndpoint(projectId: string | number, shotId: string | number): string {
  return `${storyboardShotsEndpoint(projectId)}/${encodeURIComponent(String(shotId))}`
}

export function storyboardShotOrderEndpoint(projectId: string | number): string {
  return `${storyboardShotsEndpoint(projectId)}/order`
}
