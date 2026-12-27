import type { StyleBoard, StyleSlot } from '@/api/studioApi'

const styleTag = '【统一画风】'

/** 只有独立的画风行由工作台管理，保留用户正文和模块顺序。 */
export function splitImageStyle(value: string) {
  if (!value.startsWith(styleTag)) return { header: '', body: value }
  const end = value.indexOf('\n')
  return end < 0
    ? { header: value, body: '' }
    : { header: value.slice(0, end).trimEnd(), body: value.slice(end + 1) }
}

export function withImageStyle(header: string, body: string) {
  if (!header) return body
  const content = splitImageStyle(body).body
  return content ? header + '\n' + content : ''
}

export const styleSlots: Record<StyleSlot, string> = {
  CHARACTER: '角色', SCENE: '场景', PROP: '道具', FUSION: '人物与场景',
}

export function slotFor(kind: string | undefined, visualKind: string): StyleSlot {
  if (visualKind === 'CONTEXT') return 'FUSION'
  return kind === 'SCENE' || kind === 'PROP' ? kind : 'CHARACTER'
}

export function confirmedSamples(board?: StyleBoard) {
  const current = board?.editions?.[0]
  return !board?.changed && current?.confirmed ? current.samples : {}
}

export function styleMatch(board: StyleBoard, prompt: string) {
  const { header } = splitImageStyle(prompt)
  if (!header) return '未使用统一画风'
  const matches = board.editions.filter(e => e.header === header)
  if (!matches.length) return '本图使用自定画风提示词'
  const current = !board.changed && matches[0] === board.editions[0]
  const label = current ? '提示词匹配当前画风' : '提示词匹配旧画风'
  return matches.length === 1 ? label + ' · V' + matches[0].version : label
}

/** 仅在用户点击写入时更新参考用途，重复操作不堆叠相同模块。 */
export function writeReferenceHints(value: string, hints: string[]) {
  const text = value.replace(/^【参考图用途】.*$/gm, '').trim()
  const roles = hints.map((hint, index) => '参考图' + (index + 1) + '用于' + hint + '。')
  return [text, roles.length ? '【参考图用途】' + roles.join('') : ''].filter(Boolean).join('\n')
}
