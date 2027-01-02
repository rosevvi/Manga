/** 项目接口、状态及表单限制。 */
export const PROJECT_ENDPOINTS = Object.freeze({
  projects: '/projects',
  artStylePresets: '/projects/presets/art-styles',
  analyzeArtStyle: '/projects/art-styles/analyze',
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

/** 同一题材共用的文化背景和审美特征，具体造型留在各资产的正文里。 */
export const VISUAL_THEME_GUIDES = new Map([
  ['仙侠', '源自中国神话与道家修真文化，融合修仙问道与江湖侠义。造型清逸，纹饰取法自然，色泽清润，灵气含而不露。'],
  ['古风', '取材于中国传统礼俗与日常生活，讲究形制端雅、色彩调和，以天然材质和疏密有致的纹饰体现古典美。'],
  ['历史', '以特定时代的社会制度与风土人情为基础，服饰、建筑和器用遵循当时的形制与工艺，体现地域和阶层差异。'],
  ['武侠', '以中国古代江湖为背景，讲究侠义、师承与行走四方的自由。造型利落，材质质朴，细节体现门派与行旅生活。'],
  ['玄幻', '以架空世界的修炼体系与力量秩序为核心，用鲜明的轮廓、材质和纹样区分族群、传承与境界。'],
  ['都市', '以当代城市生活与人际关系为核心，重视真实的生活尺度，造型和空间细节体现职业、地域与生活方式。'],
  ['科幻', '从科学假设出发，描绘技术如何改变文明与日常生活。造型服从功能，结构、材质和能源表现遵循统一的技术原理。'],
  ['奇幻', '以神话传说和超自然法则构建异想世界，造型与纹饰源自各地的自然环境、族群信仰和魔法传统。'],
])

export const VISUAL_THEMES = [...VISUAL_THEME_GUIDES.keys()]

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
