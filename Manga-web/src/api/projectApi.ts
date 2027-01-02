import type { ArtStylePreset } from './systemConfigApi'
import { authorizedFormRequest, authorizedRequest } from './authorizedApi'
import {
  PROJECT_ENDPOINTS,
  projectEndpoint,
  projectOverviewEndpoint,
  projectScriptChapterEndpoint,
  projectScriptChapterImportEndpoint,
  projectScriptImportEndpoint,
  projectWorkspaceEndpoint,
} from '../constants/project'

export function getProjects(accessToken: string) {
  return authorizedRequest(accessToken, PROJECT_ENDPOINTS.projects)
}

export function getArtStylePresets(accessToken: string, projectId?: number | string) {
  const query = projectId ? '?projectId=' + encodeURIComponent(projectId) : ''
  return authorizedRequest<ArtStylePreset[]>(accessToken, PROJECT_ENDPOINTS.artStylePresets + query)
}

export function analyzeArtStyle(accessToken: string, imageUrl: string, modelConfigId: number) {
  return authorizedRequest<string>(accessToken, PROJECT_ENDPOINTS.analyzeArtStyle, {
    method: 'POST',
    body: JSON.stringify({ imageUrl, modelConfigId }),
  })
}

export function uploadProjectImage(accessToken: string, file: File | Blob, subDir = 'images') {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('subDir', subDir)
  return authorizedFormRequest(accessToken, PROJECT_ENDPOINTS.imageUploads, formData)
}

export function createProject(accessToken: string, project: object) {
  return authorizedRequest(accessToken, PROJECT_ENDPOINTS.projects, {
    method: 'POST',
    body: JSON.stringify(project),
  })
}

export function updateProject(
  accessToken: string,
  projectId: string | number,
  project: object,
) {
  return authorizedRequest(accessToken, projectEndpoint(projectId), {
    method: 'PUT',
    body: JSON.stringify(project),
  })
}

export function getProjectWorkspace(accessToken: string, projectId: string | number) {
  return authorizedRequest(accessToken, projectWorkspaceEndpoint(projectId))
}

export function getProjectOverview(accessToken: string, projectId: string | number) {
  return authorizedRequest(accessToken, projectOverviewEndpoint(projectId))
}

export function importProjectScript(
  accessToken: string,
  projectId: string | number,
  file: File | Blob,
  sourceType?: string | null,
  afterChapterId?: string | number | null,
) {
  const formData = new FormData()
  formData.append('file', file)
  if (sourceType) {
    formData.append('sourceType', sourceType)
  }
  if (afterChapterId !== undefined && afterChapterId !== null) {
    formData.append('afterChapterId', String(afterChapterId))
  }
  return authorizedFormRequest(accessToken, projectScriptImportEndpoint(projectId), formData)
}

export function importProjectChapter(
  accessToken: string,
  projectId: string | number,
  chapter: Record<string, unknown>,
) {
  return authorizedRequest(accessToken, projectScriptChapterImportEndpoint(projectId), {
    method: 'POST',
    body: JSON.stringify(chapter),
  })
}

export function getProjectChapter(
  accessToken: string,
  projectId: string | number,
  chapterId: string | number,
) {
  return authorizedRequest(accessToken, projectScriptChapterEndpoint(projectId, chapterId))
}

export function saveProjectChapter(
  accessToken: string,
  projectId: string | number,
  chapterId: string | number,
  chapter: Record<string, unknown>,
) {
  return authorizedRequest(accessToken, projectScriptChapterEndpoint(projectId, chapterId), {
    method: 'PUT',
    body: JSON.stringify(chapter),
  })
}

export function deleteProjectChapter(
  accessToken: string,
  projectId: string | number,
  chapterId: string | number,
) {
  return authorizedRequest(accessToken, projectScriptChapterEndpoint(projectId, chapterId), {
    method: 'DELETE',
  })
}

export function getActiveTasks(accessToken: string) {
  return authorizedRequest(accessToken, '/tasks/active')
}

export function deleteProject(accessToken: string, projectId: string | number) {
  return authorizedRequest(accessToken, projectEndpoint(projectId), { method: 'DELETE' })
}
