import { authorizedRequest } from './authorizedApi'

export interface StoryOverview {
  story: string
  world: string
  plot: string
  characters: string
  clues: string
}

export interface StoryOverviewSnapshot {
  overview: StoryOverview | null
  coverage: string
  completedChapters: number
  totalChapters: number
  revision: number
  editedFields: (keyof StoryOverview)[]
  processing: boolean
  editable: boolean
}

export function storyOverviewApi(token: string, projectId: string | number) {
  const path = `/projects/${projectId}/studio/story-overview`
  return {
    read: () => authorizedRequest<StoryOverviewSnapshot>(token, path),
    save: (overview: StoryOverview, expectedRevision: number) =>
      authorizedRequest<StoryOverviewSnapshot>(token, path, {
        method: 'PUT', body: JSON.stringify({ overview, expectedRevision }),
      }),
  }
}
