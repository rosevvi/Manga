import { authorizedRequest } from './authorizedApi'

export interface ArtStyleInput {
  name: string
  description?: string
  referenceImagePath?: string
  imagePromptZh: string
  sheetStylePromptZh?: string
  negativePromptZh?: string
  sortOrder: number
  enabled: boolean
}

export interface ArtStylePreset extends ArtStyleInput {
  key: string
  previewUrl?: string
}

const artStyles = '/admin/system-config/art-styles'

export function getSystemArtStyles(token: string) {
  return authorizedRequest<ArtStylePreset[]>(token, artStyles)
}

export function saveSystemArtStyle(token: string, key: string | undefined, input: ArtStyleInput) {
  return authorizedRequest<ArtStylePreset>(token, key ? artStyles + '/' + key : artStyles, {
    method: key ? 'PUT' : 'POST',
    body: JSON.stringify(input),
  })
}

export function deleteSystemArtStyle(token: string, key: string) {
  return authorizedRequest<void>(token, artStyles + '/' + key, { method: 'DELETE' })
}
