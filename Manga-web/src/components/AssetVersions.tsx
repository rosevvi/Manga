import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { resolveMediaUrl } from '@/api/mediaUrl'
import { studioApi } from '@/api/studioApi'
import { ASSET_REFERENCE_ROLE_META, imageSizeLabel, type AssetReferenceRole } from '@/types/worldVisualBible'
import { getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { Button } from './ui/button'
import StyleCheck from './StyleCheck'
import type { StyleSlot } from '@/api/studioApi'

interface Props {
  token: string
  project: string | number
  id: number
  slot: StyleSlot
  readOnly: boolean
  waiting: boolean
  onUsePrompt: (prompt: string) => void
  onAdopt: () => void
}

export default function AssetVersions({ token, project, id, slot, readOnly, waiting, onUsePrompt, onAdopt }: Props) {
  const [selectedId, setSelectedId] = useState<number>()
  const api = studioApi(token, project)
  const client = useQueryClient()
  const list = useQuery({
    queryKey: ['visual-versions', project, id, waiting],
    queryFn: () => api.candidates(id),
    staleTime: 0,
    refetchInterval: waiting ? 4000 : false,
  })
  const adopt = useMutation({
    mutationFn: (artifact: number) => api.adopt(id, artifact),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: ['visual-versions', project, id] })
      void client.invalidateQueries({ queryKey: ['frame-library', project] })
      notifyCreativeProjectChanged(project)
      toast.success('已切换当前图片')
      onAdopt()
    },
    onError: e => toast.error(getErrorMessage(e)),
  })
  if (list.error) return <p className="text-xs text-amber-300">{getErrorMessage(list.error)}</p>
  if (!list.data?.length) return null
  const selected = list.data.find(item => item.artifactId === selectedId)
    ?? list.data.find(item => item.current) ?? list.data[0]
  const generation = selected.generation
  return (
    <section className="space-y-2">
      <div className="flex items-center justify-between text-xs text-zinc-400">
        <h4>图片版本 · {list.data.length}</h4>
        <a className="hover:text-white" href={resolveMediaUrl(selected.url)} target="_blank" rel="noreferrer">查看大图 ↗</a>
      </div>
      <div className="flex gap-2 overflow-x-auto pb-1">
        {list.data.map((item, index) => (
          <div key={item.artifactId} className="w-24 shrink-0 space-y-1">
            <button type="button" aria-pressed={item === selected} onClick={() => setSelectedId(item.artifactId)}
              className="block w-full rounded-lg border-2 border-transparent bg-black/40 aria-pressed:border-zinc-300">
              <img className="h-16 w-full rounded-md object-contain" src={resolveMediaUrl(item.url)}
                alt={'查看版本 ' + (list.data.length - index) + ' 记录'} />
            </button>
            <Button type="button" size="sm" variant="secondary" className="h-7 w-full text-xs"
              disabled={waiting || readOnly || item.current || adopt.isPending}
              onClick={() => adopt.mutate(item.artifactId)}>{item.current ? '当前版本' : '使用此图'}</Button>
          </div>
        ))}
      </div>
      <div className="rounded-lg border border-white/10 bg-white/[.025] px-3 py-2 text-xs text-zinc-400">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
          <span className="break-all text-zinc-200">{generation ? generation.provider + ' · ' + generation.model : '上传图片'}</span>
          {generation && <span>{imageSizeLabel(generation.width + 'x' + generation.height)}</span>}
          {selected.createdAt && <time className="ml-auto text-[11px]">{selected.createdAt.replace('T', ' ').slice(0, 16)}</time>}
        </div>
        <StyleCheck key={selected.artifactId} token={token} project={project} artifactId={selected.artifactId}
          prompt={generation?.prompt} preferred={slot} readOnly={readOnly} />
        {generation && (
          <details className="mt-2">
            <summary className="cursor-pointer hover:text-white">生成时的提示词 · {generation.references.length} 张参考图</summary>
            <p className="my-2 max-h-52 select-text overflow-y-auto whitespace-pre-wrap break-words leading-relaxed text-zinc-300">
              {generation.prompt}
            </p>
            {generation.references.length > 0 && <div className="flex gap-2 overflow-x-auto pb-2">
              {generation.references.map((ref, index) => (
                <div key={index} className="shrink-0 space-y-1 text-[11px]">
                  {ref.url ? <a href={resolveMediaUrl(ref.url)} target="_blank" rel="noreferrer">
                    <img className="h-16 w-24 rounded bg-black object-contain" src={resolveMediaUrl(ref.url)} alt={'参考图 ' + (index + 1)} />
                  </a> : <span>原图不可用</span>}
                  <p>{index + 1} · {ASSET_REFERENCE_ROLE_META[ref.role as AssetReferenceRole]?.label ?? ref.role}</p>
                </div>
              ))}
            </div>}
            {!readOnly && <Button size="sm" type="button" variant="secondary" className="text-xs" disabled={waiting}
              onClick={() => onUsePrompt(generation.prompt)}>带入提示词</Button>}
          </details>
        )}
      </div>
    </section>
  )
}
