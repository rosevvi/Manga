import { authorizedRequest } from './authorizedApi'

export interface ScreenplayStage {
  status: 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'STALE' | 'SKIPPED' | 'BLOCKED'
  model: string | null
  startedAt: string | null
  finishedAt: string | null
  error: string | null
}

export interface ScriptBlock {
  id: string
  type: 'ACTION' | 'DIALOGUE' | 'INNER_MONOLOGUE' | 'VOICEOVER'
  text: string
  speaker: string | null
  emotion: string | null
  origin: 'SOURCE' | 'AI' | 'USER'
}

export interface ScriptScene {
  id: string
  title: string
  location: string
  time: string
  realityMode: 'PHYSICAL' | 'ILLUSION' | 'DREAM' | 'FLASHBACK' | 'INNER_SPACE'
  source: string
  addition: string
  content: ScriptBlock[]
}

export interface Screenplay {
  synopsis: string
  scenes: ScriptScene[]
}

export interface ChapterProduction {
  version: number
  editionNumber: number
  sourceRevision: number
  mode: 'OPTIMIZED' | 'ORIGINAL' | null
  analysis: ScreenplayStage
  writing: ScreenplayStage
  summary: string
  script: Screenplay | null
  edited: boolean
  ready: boolean
  canEdit: boolean
  scriptCurrent: boolean
}

export interface ScriptEdition {
  id: number
  editionNumber: number
  sourceRevision: number
  edited: boolean
  createdAt: string
  model: string | null
  current: boolean
}

export type ScreenplayChange =
  | { action: 'render'; expectedVersion: number; feedback?: string }
  | { action: 'original'; expectedVersion: number }
  | { action: 'restore'; expectedVersion: number; editionId: number }
  | { action: 'save'; expectedVersion: number; script: Screenplay }

export function screenplayApi(token: string, project: number | string, chapter: number) {
  const path = `/projects/${project}/studio/screenplays/${chapter}`
  return {
    get: (signal?: AbortSignal) => authorizedRequest<ChapterProduction>(token, path, { signal }),
    editions: () => authorizedRequest<ScriptEdition[]>(token, path + '/editions'),
    edition: (id: number) => authorizedRequest<Screenplay>(token, `${path}/editions/${id}`),
    update: (request: ScreenplayChange) => {
      if (request.action === 'restore') {
        return authorizedRequest<ChapterProduction>(token, `${path}/editions/${request.editionId}/restore`, {
          method: 'POST', body: JSON.stringify({ expectedVersion: request.expectedVersion }),
        })
      }
      const { action, ...body } = request
      return authorizedRequest<ChapterProduction>(token, action === 'save' ? path : `${path}/${action}`, {
        method: action === 'save' ? 'PUT' : 'POST', body: JSON.stringify(body),
      })
    },
  }
}
