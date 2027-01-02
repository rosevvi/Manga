import { VISUAL_THEME_GUIDES } from '@/constants/project'
import { splitImageStyle, withImageStyle } from './imageStyle'
import type { AssetVariant, ChapterAssetView } from './scriptChapterAssetImages'

type PromptAsset = Pick<ChapterAssetView, 'name' | 'fields' | 'variants'>

const themeLine = /【题材风格】([^\r\n【]*)/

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
  variant?: AssetVariant
  style?: string
  theme?: string | null
  instruction?: string
  framing?: string
}

function splitTheme(text: string) {
  const theme = text.match(themeLine)?.[1].trim()
  return { theme, body: theme === undefined ? text : text.replace(/【题材风格】[^\r\n【]*/g, '').trim() }
}

/** 预设题材共用同一段说明，只有自定义题材采用模型对该题材的概括。 */
function withTheme(body: string, selected?: string | null, suggestion?: string) {
  const theme = selected?.trim()
  if (!theme) return body
  const prefix = theme + '｜'
  const guide = VISUAL_THEME_GUIDES.get(theme) ?? (suggestion?.startsWith(prefix) ? suggestion.slice(prefix.length).trim() : '')
  return '【题材风格】' + (guide ? prefix + guide : theme) + '\n' + body
}

/** 改画其他形态时沿用本图的媒介和题材名。 */
export function mergeGeneratedImagePrompt(current: string, generated: string, projectTheme?: string | null) {
  const { header, body } = splitImageStyle(current)
  const theme = body.match(themeLine)?.[1].split('｜', 1)[0] ?? projectTheme
  const result = splitTheme(generated)
  const content = result.body.replace(/【统一画风】[^\r\n【]*/g, '').trim()
  return content ? withImageStyle(header, withTheme(content, theme, result.theme)) : ''
}

/** undefined 表示跟随设定。用户清空、手改或载入历史稿后，异步返回的画风和模板都不能改写原文。 */
export function composeImageViewPrompt({ prompt, asset, variant, style, theme, instruction, framing }: ImageViewPrompt) {
  if (prompt !== undefined) return prompt
  const changed = variant && variant.id !== defaultVariant(asset)?.id
  const design = splitTheme(variant?.description ?? '')
  const description = design.body || (!changed && physicalDescription(asset))
  const name = changed ? asset.name + '（' + variant.stateName + '）' : asset.name
  const body = [
    '【资产设定】' + [name, description].filter(Boolean).join(description && description.startsWith('【') ? '\n' : '，'),
    variant?.anchors.length && '【识别特征】' + variant.anchors.join('、'),
    instruction && '【分类表现】' + instruction,
    framing && '【视图与构图】' + framing,
  ].filter(Boolean).join('\n')
  return withImageStyle(style ?? '', withTheme(body, theme, design.theme))
}
