import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { ScanEye } from 'lucide-react'
import { studioApi, type StyleSample, type StyleSlot } from '@/api/studioApi'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { getErrorMessage } from '@/lib/errors'
import { Button } from './ui/button'
import WorkspaceSelect from './WorkspaceSelect'
import { confirmedSamples, styleMatch, styleSlots } from './imageStyle'
import { useStyleBoard } from './useImagePrompt'

interface Props {
  token: string
  project: number | string
  artifactId?: number
  prompt?: string
  preferred: StyleSlot
  options?: StyleSample[]
  previews?: Record<number, string>
  readOnly?: boolean
}

const verdicts = { PASS: '画法接近', REJECT: '存在偏差', NEEDS_HUMAN_REVIEW: '需人工判断' }
const dimensions = { linework: '线条', coloring: '上色', realism: '写实程度', texture: '材质', palette: '色彩' } as const

export default function StyleCheck({ token, project, artifactId, prompt, preferred, options, previews, readOnly }: Props) {
  const { data } = useStyleBoard(token, project)
  const [choice, setChoice] = useState<number>()
  const samples = confirmedSamples(data)
  const available = (options ?? Object.values(samples)).filter(s => s.artifactId !== artifactId)
  const source = available.find(s => s.artifactId === choice)
    ?? available.find(s => s.artifactId === samples[preferred]?.artifactId) ?? available[0]
  const preview = source && (previews ?? data?.previews)?.[source.artifactId]
  const compare = useMutation({
    mutationFn: (reference: number) => studioApi(token, project).reviewStyle(reference, { artifactId }),
  })
  const result = compare.variables === source?.artifactId ? compare.data : undefined
  if (!data?.editions) return null

  return <div className="space-y-2 text-[11px] leading-relaxed text-zinc-400">
    {prompt && <p>{styleMatch(data, prompt)}</p>}
    {!readOnly && source && <details className="rounded-lg border border-white/10 bg-white/[0.025] px-3 py-2">
      <summary className="cursor-pointer font-medium text-zinc-200">画风对比 · {styleSlots[preferred]}</summary>
      <div className="mt-2 flex items-center gap-2">
        {preview && <a href={resolveMediaUrl(preview)} target="_blank" rel="noreferrer">
          <img className="h-12 w-14 rounded bg-black object-contain" src={resolveMediaUrl(preview)} alt="对照样板" />
        </a>}
        <WorkspaceSelect<number> label="对照样板" className="min-w-0 flex-1" value={source.artifactId}
          options={available.map(s => ({ value: s.artifactId, label: s.name }))}
          disabled={compare.isPending} onChange={setChoice} />
      </div>
      <p className="my-2">将样板和本图发给默认文本模型，需支持识图，可能计费。仅提供建议。</p>
      <Button type="button" variant="secondary" size="sm" className="h-7 text-xs" disabled={compare.isPending}
        onClick={() => compare.mutate(source.artifactId)}>
        <ScanEye size={13} />{compare.isPending ? '对比中…' : 'AI 对比两张图'}
      </Button>
      {compare.error && <p className="mt-2 text-amber-200">{getErrorMessage(compare.error)}</p>}
      {result && <div className="mt-3 space-y-2 break-words">
        <p className={result.verdict === 'PASS' ? 'text-emerald-300' : 'text-amber-200'}>
          {verdicts[result.verdict]} · {result.model}
        </p>
        {Object.entries(dimensions).map(([key, label]) => {
          const value = result[key as keyof typeof dimensions]
          return value && <p key={key}><span className="text-zinc-200">{label}　</span>{value}</p>
        })}
        {result.suggestion && <p className="rounded-md bg-white/5 p-2 text-zinc-200">{result.suggestion}</p>}
      </div>}
    </details>}
  </div>
}
