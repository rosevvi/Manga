export interface PromptSection {
  separator: string
  title: string
  value: string
}

/** 按原文顺序拆出行内和独立标题。保留同名段、无标题前言和原有分隔符。 */
export function parseModularPrompt(text: string): PromptSection[] {
  const sections: PromptSection[] = []
  let start = 0
  for (const match of text.matchAll(/([，,]?[ \t]*(?:\r?\n[ \t]*)*)【([^【】\r\n]+)】/g)) {
    const [marker, separator, title] = match
    const body = text.slice(start, match.index)
    if (sections.length) sections[sections.length - 1].value = body
    else if (body) sections.push({ separator: '', title: '', value: body })
    sections.push({ separator, title, value: '' })
    start = match.index + marker.length
  }
  if (sections.length) sections[sections.length - 1].value = text.slice(start)
  else if (text) sections.push({ separator: '', title: '', value: text })
  return sections
}

export function serializeModularPrompt(sections: PromptSection[]) {
  return sections.map(({ separator, title, value }) =>
    title ? separator + '【' + title + '】' + value : (value ? separator + value : ''),
  ).join('')
}
