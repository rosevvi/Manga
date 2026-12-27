/** 项目接口、状态及表单限制。 */
export const PROJECT_ENDPOINTS = Object.freeze({
  projects: '/projects',
  artStylePresets: '/projects/presets/art-styles',
  imageUploads: '/uploads/images',
} as const)

export const PROJECT_STATUS = Object.freeze({
  DRAFT: 'DRAFT',
  IN_PROGRESS: 'IN_PROGRESS',
  COMPLETED: 'COMPLETED',
  ARCHIVED: 'ARCHIVED',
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

export const VISUAL_THEMES = ['仙侠', '古风', '历史', '武侠', '玄幻', '都市', '科幻', '奇幻'] as const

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
  visualTheme: 64,
  aspectRatio: 20,
  artStyle: 64,
  artStyleDescription: 2000,
  artStyleImagePrompt: 2000,
  artStyleImageUrl: 1024,
  chapterTitle: 120,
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

export function projectScriptEndpoint(projectId: string | number): string {
  return `${projectEndpoint(projectId)}/script`
}

export function projectScriptImportEndpoint(projectId: string | number): string {
  return `${projectScriptEndpoint(projectId)}/import`
}

export function projectScriptChapterEndpoint(projectId: string | number, chapterId: string | number): string {
  return `${projectScriptEndpoint(projectId)}/chapters/${encodeURIComponent(String(chapterId))}`
}

export function projectScriptChapterImportEndpoint(projectId: string | number): string {
  return `${projectScriptEndpoint(projectId)}/chapters/import`
}
