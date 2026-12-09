import { authorizedFormRequest, authorizedRequest } from './authorizedApi'
import { streamSseNamedEvents, type SseNamedEvent } from './sseClient'
import {
  PROJECT_ENDPOINTS,
  projectEndpoint,
  projectOverviewEndpoint,
  projectScriptAnalysisEndpoint,
  projectScriptEndpoint,
  projectScriptChapterEndpoint,
  projectScriptChapterImportEndpoint,
  projectScriptGenerateEndpoint,
  projectScriptImportEndpoint,
  projectWorkflowStageEndpoint,
  projectWorkspaceEndpoint,
  storyboardShotEndpoint,
  storyboardShotOrderEndpoint,
  storyboardShotsEndpoint,
} from '../constants/project'

export function getProjects(accessToken: string) {
  return authorizedRequest(accessToken, PROJECT_ENDPOINTS.projects)
}

export function getArtStylePresets(accessToken: string) {
  return authorizedRequest(accessToken, PROJECT_ENDPOINTS.artStylePresets)
}

export function uploadProjectImage(accessToken: string, file: File | Blob, subDir = 'images') {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('subDir', subDir)
  return authorizedFormRequest(accessToken, PROJECT_ENDPOINTS.imageUploads, formData)
}

export function uploadProjectAudio(accessToken: string, file: File | Blob, subDir = 'audios') {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('subDir', subDir)
  return authorizedFormRequest(accessToken, PROJECT_ENDPOINTS.audioUploads, formData)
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

export function getProjectScriptAnalysis(accessToken: string, projectId: string | number) {
  return authorizedRequest(accessToken, projectScriptAnalysisEndpoint(projectId))
}

export function getProjectScript(accessToken: string, projectId: string | number) {
  return authorizedRequest(accessToken, projectScriptEndpoint(projectId))
}

export function saveProjectScript(
  accessToken: string,
  projectId: string | number,
  script: Record<string, unknown>,
) {
  return authorizedRequest(accessToken, projectScriptEndpoint(projectId), {
    method: 'PUT',
    body: JSON.stringify(script),
  })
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

export function updateProjectWorkflowStage(
  accessToken: string,
  projectId: string | number,
  stage: string,
) {
  return authorizedRequest(accessToken, projectWorkflowStageEndpoint(projectId), {
    method: 'PUT',
    body: JSON.stringify({ stage }),
  })
}

export function generateProjectScript(
  accessToken: string,
  projectId: string | number,
  prompt: string,
  onEvent?: (event: SseNamedEvent) => void,
  signal?: AbortSignal,
) {
  return streamSseNamedEvents({
    path: projectScriptGenerateEndpoint(projectId),
    accessToken,
    method: 'POST',
    body: { prompt },
    onEvent,
    signal,
    errorMessage: 'Unable to generate project script',
  })
}

export function deleteProject(accessToken: string, projectId: string | number) {
  return authorizedRequest(accessToken, projectEndpoint(projectId), { method: 'DELETE' })
}

/** 视频工作台批量加载每个镜头的短期播放地址。 */
export function getStoryboardShots(
  accessToken: string,
  projectId: string | number,
  { videoPreview = false }: { videoPreview?: boolean } = {},
) {
  const endpoint = storyboardShotsEndpoint(projectId)
  return authorizedRequest(accessToken, videoPreview ? `${endpoint}?videoPreview=true` : endpoint)
}

export function createStoryboardShot(
  accessToken: string,
  projectId: string | number,
  shot: Record<string, unknown>,
) {
  return authorizedRequest(accessToken, storyboardShotsEndpoint(projectId), {
    method: 'POST',
    body: JSON.stringify(shot),
  })
}

export function updateStoryboardShot(
  accessToken: string,
  projectId: string | number,
  shotId: string | number,
  shot: Record<string, unknown>,
) {
  return authorizedRequest(accessToken, storyboardShotEndpoint(projectId, shotId), {
    method: 'PUT',
    body: JSON.stringify(shot),
  })
}

export function deleteStoryboardShot(
  accessToken: string,
  projectId: string | number,
  shotId: string | number,
) {
  return authorizedRequest(accessToken, storyboardShotEndpoint(projectId, shotId), {
    method: 'DELETE',
  })
}

export function reorderStoryboardShots(
  accessToken: string,
  projectId: string | number,
  shotIds: Array<string | number>,
) {
  return authorizedRequest(accessToken, storyboardShotOrderEndpoint(projectId), {
    method: 'PUT',
    body: JSON.stringify({ shotIds }),
  })
}
