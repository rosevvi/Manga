import { authorizedFormRequest, authorizedRequest } from './authorizedApi'

export type StyleSlot = 'CHARACTER' | 'SCENE' | 'PROP' | 'FUSION'

export interface StyleSample {
  visualId: number
  artifactId: number
  name: string
}

export interface StyleEdition {
  version: number
  createdAt: string
  confirmed: boolean
  header?: string
  style?: { name?: string; theme?: string; corePromptZh?: string; sheetPromptZh?: string; negativePromptZh?: string }
  samples: Partial<Record<StyleSlot, StyleSample>>
}

export interface StyleBoard {
  editions: StyleEdition[]
  previews: Record<number, string>
  changed: boolean
}

export interface StyleReview {
  model: string
  verdict: 'PASS' | 'REJECT' | 'NEEDS_HUMAN_REVIEW'
  linework?: string
  coloring?: string
  realism?: string
  texture?: string
  palette?: string
  suggestion?: string
}

export interface ScriptPart {
  id: number
  title: string
  source: string
  action: string
  addition: string
  rendered: boolean
  synopsis: string
  dialogues: Array<{ id?: number; speaker: string; text: string; origin: string; dialogueType: string }>
}

export interface ImageReference {
  visualId?: number | null
  artifactId?: number | null
  role: string
  url?: string | null
}

export interface AssetVersion {
  artifactId: number
  url: string
  current: boolean
  createdAt?: string
  generation?: {
    provider: string
    model: string
    width: number
    height: number
    prompt: string
    references: ImageReference[]
  } | null
}

export function studioApi(token: string, project: number | string) {
  const base = `/projects/${project}/studio`
  return {
    upload: (id: number, file: File) => {
      const form = new FormData()
      form.append('file', file)
      return authorizedFormRequest<boolean>(token, base + '/visuals/' + id + '/upload', form)
    },
    candidates: (id: number) => authorizedRequest<AssetVersion[]>(
      token, base + '/visuals/' + id + '/candidates'),
    adopt: (id: number, artifact: number) => authorizedRequest<boolean>(
      token, base + '/visuals/' + id + '/adopt/' + artifact, { method: 'POST' }),
    editions: () => authorizedRequest<StyleBoard>(token, base + '/style/editions'),
    confirmStyle: (version: number, artifacts: Partial<Record<StyleSlot, number>>) =>
      authorizedRequest<StyleBoard>(token, base + '/style/editions', {
        method: 'POST', body: JSON.stringify({ version, artifacts }),
      }),
    reviewStyle: (referenceId: number, target: { artifactId?: number }) =>
      authorizedRequest<StyleReview>(token, base + '/style/review', {
        method: 'POST', body: JSON.stringify({ referenceId, ...target }),
      }),
    style: () => authorizedRequest<{
      name: string; style: string; medium: string; color: string; url: string; preview: string
    }>(token, base + '/style'),
    screenplay: (chapter: number) => authorizedRequest<ScriptPart[]>(token, base + '/screenplays/' + chapter),
    render: (chapter: number) => authorizedRequest<ScriptPart[]>(token, base + '/screenplays/' + chapter + '/render', { method: 'POST' }),
    read: <T,>(key: string) => authorizedRequest<T>(token, `${base}/drafts/${key}`),
    save: <T,>(key: string, value: T) => authorizedRequest<T>(token, `${base}/drafts/${key}`, {
      method: 'PUT', body: JSON.stringify(value),
    }),
  }
}
