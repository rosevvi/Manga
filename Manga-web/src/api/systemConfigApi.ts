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

export interface ImageViewInput {
  name: string
  visualKind: string
  prompt: string
  sortOrder: number
  enabled: boolean
}

export interface ImageViewPreset extends ImageViewInput {
  id: number
}

const imageViews = '/admin/system-config/image-views'

export function getImageViewPresets(token: string) {
  return authorizedRequest<ImageViewPreset[]>(token, '/projects/presets/image-views')
}

export function getSystemImageViews(token: string) {
  return authorizedRequest<ImageViewPreset[]>(token, imageViews)
}

export function saveSystemImageView(token: string, id: number | undefined, input: ImageViewInput) {
  return authorizedRequest<ImageViewPreset>(token, id ? imageViews + '/' + id : imageViews, {
    method: id ? 'PUT' : 'POST',
    body: JSON.stringify(input),
  })
}

export function deleteSystemImageView(token: string, id: number) {
  return authorizedRequest<void>(token, imageViews + '/' + id, { method: 'DELETE' })
}
