import { authorizedRequest } from './authorizedApi'
import type { ChapterProduction, Screenplay, ScreenplayStage, ScriptScene } from './screenplayApi'

export interface BoardAsset {
  assetId: number
  variantId?: number | null
  kind: 'CHARACTER' | 'SCENE' | 'PROP'
  name: string
  stateName?: string
}

export interface BoardBeat {
  id: string
  title: string
  durationSeconds: number
  purpose: string
  summary: string
  carryOver?: string
  joinPrevious: boolean
  blockIds: string[]
  assets: BoardAsset[]
}

export interface BoardScene {
  title: string
  realityMode: ScriptScene['realityMode']
  timeAndWeather: string
  coreConflict: string
  emotionalArc: string
  exclusions: string[]
  beats: BoardBeat[]
}

export interface StoryboardPlan {
  chapterSummary: string
  scenes: BoardScene[]
}

export interface BoardImage {
  artifactId: number
  assetId: number
  variantId?: number | null
  name: string
  url: string
}

export interface DirectionGroup {
  beatIds: string[]
  artifactIds: number[]
}

export interface DirectorScript extends DirectionGroup {
  durationSeconds: number
  script: string
  endState: string
}

export interface BoardView {
  version: number
  ready: boolean
  editable: boolean
  stale: boolean
  productionMode?: ChapterProduction['mode']
  editionNumber: number
  source?: Screenplay
  plan?: StoryboardPlan
  images: BoardImage[]
  scripts: DirectorScript[]
  planning?: ScreenplayStage
  directing?: ScreenplayStage
  currentBeatId?: string
  completed: number
  total: number
}

export type BoardChange = { expectedVersion: number } & (
  | { action: 'plan'; feedback?: string }
  | { action: 'edit'; plan: StoryboardPlan }
  | { action: 'direct'; groups: DirectionGroup[]; feedback?: string; maxSeconds?: number; referenceLimit?: number }
  | { action: 'script'; script: DirectorScript }
)

export function storyboardApi(token: string, project: number | string, chapter: number) {
  const path = `/projects/${project}/studio/storyboards/${chapter}`
  return {
    get: (signal?: AbortSignal) => authorizedRequest<BoardView>(token, path, { signal }),
    update: ({ action, ...body }: BoardChange) =>
      authorizedRequest<BoardView>(token, path + '/' + (action === 'edit' ? 'plan' : action), {
        method: action === 'edit' || action === 'script' ? 'PUT' : 'POST',
        body: JSON.stringify(body),
      }),
  }
}
