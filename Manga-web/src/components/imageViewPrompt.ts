import { withImageStyle } from './imageStyle'
import type { AssetVariant, ChapterAssetView } from './scriptChapterAssetImages'

type PromptAsset = Pick<ChapterAssetView, 'name' | 'fields' | 'variants'>

export function defaultVariant(asset: PromptAsset) {
  return asset.variants.find(item => item.stateName === '常态')
}

function physicalDescription({ fields }: PromptAsset) {
  return [
    fields.ageGroup, fields.appearanceDescription, fields.costumeDescription,
    fields.locationDescription, fields.environmentDescription, fields.lightingDescription,
    fields.materialDescription,
  ].filter(Boolean).join('，')
}

interface ImageViewPrompt {
  asset: PromptAsset
  prompt?: string
  request?: string
  variant?: AssetVariant
  style?: string
  instruction?: string
  framing?: string
}

/** undefined 表示跟随设定。用户清空、手改或载入历史稿后，异步返回的画风和模板都不能改写原文。 */
export function composeImageViewPrompt({ prompt, request, asset, variant, style, instruction, framing }: ImageViewPrompt) {
  if (prompt !== undefined) return prompt
  const changed = variant && variant.id !== defaultVariant(asset)?.id
  const description = variant?.description || (!changed && physicalDescription(asset))
  const name = changed ? asset.name + '（' + variant.stateName + '）' : asset.name
  const body = [
    '【资产设定】' + [name, description].filter(Boolean).join('，'),
    variant?.anchors.length && '【识别特征】' + variant.anchors.join('、'),
    instruction && '【分类表现】' + instruction,
    framing && '【视图与构图】' + framing,
  ].filter(Boolean).join('\n')
  return writeImageRequest(withImageStyle(style ?? '', body), request ?? '')
}

const requestLine = /^【补充要求】(.*)$/m

export function readImageRequest(text: string) {
  return requestLine.exec(text)?.[1] ?? ''
}

/** 补充框与原文中的同一行双向同步，原文的其他区域原样保留。 */
export function writeImageRequest(text: string, request: string) {
  const line = request ? '【补充要求】' + request : ''
  if (requestLine.test(text)) return text.replace(requestLine, () => line)
  return line ? [text, line].filter(Boolean).join('\n') : text
}
