import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { studioApi, type ScriptPart } from '@/api/studioApi'
import { getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import { Button } from './ui/button'
import { Textarea } from './ui/textarea'

interface Props {
  token: string
  project: number | string
}

const style = 'rounded-lg border border-white/10 bg-[#09090b] px-2 py-1.5 text-xs text-zinc-200'

export default function ScreenplayPanel({ parts }: { parts: ScriptPart[] }) {
  return <div className="space-y-5 rounded-xl border border-white/[0.06] bg-[#0d0d10] p-4 text-sm leading-7 text-zinc-200">
    {parts.map((part, index) => (
      <section key={part.id} className="space-y-2">
        <h3 className="flex items-baseline gap-2 font-semibold text-zinc-100">
          <span className="text-xs font-medium tabular-nums text-zinc-500">{String(index + 1).padStart(2, '0')}</span>
          {part.title}
        </h3>
        <p className="whitespace-pre-wrap break-words">{part.action}</p>
        {part.dialogues.map((line, i) => (
          <p key={line.id ?? i} className="whitespace-pre-wrap break-words border-l-2 border-white/10 pl-3">
            <span className="mr-2 font-medium text-amber-200/90">
              {line.speaker || '旁白'}{line.dialogueType === 'INNER_MONOLOGUE' && '（内心）'}
            </span>
            {line.text}
          </p>
        ))}
      </section>
    ))}
  </div>
}

interface AdaptationSettings { mode?: string; instruction?: string }

export function AdaptationPreferences({ token, project }: Props) {
  const api = studioApi(token, project)
  const client = useQueryClient()
  const queryKey = ['studio', project, 'adaptation']
  const query = useQuery({ queryKey, queryFn: () => api.read<AdaptationSettings>('adaptation') })
  const [edit, setEdit] = useState<AdaptationSettings>()
  const settings = edit ?? query.data ?? {}
  const save = useMutation({
    mutationFn: () => api.save('adaptation', settings),
    onSuccess: value => { client.setQueryData(queryKey, value); setEdit(undefined); toast.success('已保存后续章节改编设置') },
    onError: e => toast.error(getErrorMessage(e)),
  })
  return <div className="space-y-2 border-t border-white/10 pt-3 text-xs text-zinc-400">
    <div className="flex flex-wrap items-center gap-2">
      <strong className="text-zinc-200">后续章节改编</strong>
      <select className={style} aria-label="改编程度" value={settings.mode ?? 'CINEMATIC'} onChange={e => setEdit({ ...settings, mode: e.target.value })}>
        <option value="FAITHFUL">忠实原著</option><option value="CINEMATIC">影视化改编</option><option value="FREE">自由改编</option>
      </select>
      {edit && <Button size="sm" disabled={save.isPending} onClick={() => save.mutate()}>保存</Button>}
    </div>
    <Textarea rows={2} aria-label="导演要求" placeholder="导演要求，例如保留身份悬念" value={settings.instruction ?? ''}
      onChange={e => setEdit({ ...settings, instruction: e.target.value })} />
    <p>导入后自动识别章节资产，点击「AI 渲染剧本」按上述设置改编。</p>
  </div>
}
