import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { LockKeyhole, LockKeyholeOpen } from 'lucide-react'
import { studioApi } from '@/api/studioApi'
import { Button } from './ui/button'
import { splitImageStyle, withImageStyle } from './imageStyle'

export const boardKey = (project: string | number) => ['style-board', String(project)]

export function useStyleBoard(token: string, project: string | number) {
  return useQuery({
    queryKey: boardKey(project),
    queryFn: studioApi(token, project).editions,
    staleTime: 30_000,
  })
}

export function useStudioStyle(token: string, project: string | number, enabled = true) {
  return useQuery({
    queryKey: ['studio-style', String(project)],
    queryFn: studioApi(token, project).style,
    enabled,
    staleTime: 0,
  }).data
}

/** 锁定时单独展示首行，正文仍由原编辑器维护。外部手稿只在明确选择时套用项目画风。 */
export function useImagePrompt(scope: string, style: string | null | undefined, value: string,
                               onChange: (text: string) => void, disabled = false) {
  const [unlocked, setUnlocked] = useState<string>()
  const { header, body } = splitImageStyle(value)
  const manual = unlocked === scope || (!!header && !!style && header !== style)
  const locked = !!style && !manual && (!value || header === style)
  const toggle = () => {
    if (locked) {
      setUnlocked(scope)
    } else if (style) {
      setUnlocked(undefined)
      onChange(withImageStyle(style, body))
    }
  }

  const control = style && (
    <div className="rounded-lg border border-white/[0.08] bg-white/[0.025] px-3 py-2 text-[11px]">
      <div className="flex flex-wrap items-center justify-between gap-1">
        <span className="flex items-center gap-1.5 font-medium text-zinc-300">
          {locked ? <LockKeyhole className="size-3 text-emerald-300" /> : <LockKeyholeOpen className="size-3 text-amber-300" />}
          {locked ? '项目画风已锁定' : '本图自定'}
        </span>
        <Button type="button" variant="ghost" size="sm" className="h-6 px-2 text-[11px]" disabled={disabled} onClick={toggle}>
          {locked ? '解除锁定' : '应用项目画风'}
        </Button>
      </div>
      {locked ? <p className="mt-1 max-h-28 overflow-y-auto break-words leading-relaxed text-zinc-400">{style}</p> :
        <details className="text-zinc-400">
          <summary className="cursor-pointer">查看项目画风</summary>
          <p className="mt-1 break-words leading-relaxed">{style}</p>
        </details>}
    </div>
  )
  return {
    control,
    value: locked ? body : value,
    onChange: (text: string) => onChange(locked ? withImageStyle(style, text) : text),
    prefixLength: locked ? style.length + 1 : 0,
    adaptDraft: manual ? (draft: string) => withImageStyle(header, splitImageStyle(draft).body) : undefined,
  }
}
