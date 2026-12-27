import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { BookOpenText, ChevronDown, LoaderCircle, Pencil } from 'lucide-react'
import { storyOverviewApi, type StoryOverview } from '@/api/storyOverviewApi'
import { getErrorMessage, getErrorStatus } from '@/lib/errors'
import { queryKeys } from '@/lib/queryClient'
import { toast } from '@/stores/toastStore'
import { Badge } from './ui/badge'
import { Button } from './ui/button'
import { Textarea } from './ui/textarea'

const fields = [
  ['story', '故事梗概'],
  ['world', '题材与世界观背景'],
  ['plot', '当前剧情脉络'],
  ['characters', '主要人物与关系'],
  ['clues', '核心线索与悬念'],
] as const

interface Props {
  token: string
  projectId: number | string
  chapterCount: number
  onOpenScript: (chapterNumber: number) => void
}

export default function ProjectStoryOverview({ token, projectId, chapterCount, onOpenScript }: Props) {
  const client = useQueryClient()
  const api = storyOverviewApi(token, projectId)
  const queryKey = [...queryKeys.projects.overview(projectId), 'story', chapterCount]
  const [expanded, setExpanded] = useState(false)
  // 只保存用户实际编辑的部分，解析其他章节时其余内容可以继续更新。
  const [edits, setEdits] = useState<Partial<StoryOverview> | null>(null)
  const query = useQuery({
    queryKey,
    queryFn: api.read,
    enabled: chapterCount > 0,
    staleTime: 0,
    refetchInterval: ({ state }) => state.data?.processing ? 4000 : false,
  })
  const { data } = query
  const save = useMutation({
    mutationFn: ({ overview, revision }: { overview: StoryOverview; revision: number }) =>
      api.save(overview, revision),
    onSuccess: (result) => {
      client.setQueryData(queryKey, result)
      setEdits(null)
      toast.success('故事概述已保存')
    },
    onError: (error) => {
      if (getErrorStatus(error) === 409) void query.refetch()
      toast.error(getErrorMessage(error))
    },
  })
  const overview = data?.overview
  const pending = data && !data.processing && data.completedChapters < data.totalChapters

  return (
    <section aria-label="项目故事概述" className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4">
      <header className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          <BookOpenText size={15} className="text-zinc-400" />
          <h2 className="text-[13px] font-semibold text-zinc-100">项目故事概述</h2>
          {data?.processing && (
            <Badge role="status"><LoaderCircle size={11} className="animate-spin" />
              正在更新 · {data.completedChapters}/{data.totalChapters} 章
            </Badge>
          )}
          {data?.coverage && <span className="text-[11px] text-zinc-400">解析范围 · {data.coverage}</span>}
        </div>
        {overview && !edits && (
          <div className="flex items-center gap-1">
            <Button size="sm" variant="ghost" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
              {expanded ? '收起详情' : '展开详情'}
              <ChevronDown size={13} className={expanded ? 'rotate-180' : undefined} />
            </Button>
            {data.editable && (
              <Button size="sm" variant="secondary" onClick={() => setEdits({})}>
                <Pencil size={12} /> 编辑概述
              </Button>
            )}
          </div>
        )}
      </header>
      {query.isError ? (
        <div role="alert" className="flex items-center gap-2 text-xs text-red-300">
          {getErrorMessage(query.error)}
          <Button size="sm" variant="ghost" onClick={() => void query.refetch()}>重新加载</Button>
        </div>
      ) : pending ? (
        <div className="flex flex-wrap items-center gap-2 text-xs text-amber-200">
          还有 {data.totalChapters - data.completedChapters} 章待解析
          <Button size="sm" variant="secondary" onClick={() => onOpenScript(data.completedChapters + 1)}>
            查看第 {data.completedChapters + 1} 章
          </Button>
        </div>
      ) : !overview && (
        <p className="text-xs text-zinc-400">
          {!chapterCount ? '导入章节后，这里将展示故事梗概、人物关系和关键线索。'
            : query.isLoading ? '正在加载概述…' : '首章解析完成后，将在这里展示故事梗概。'}
        </p>
      )}
      {overview && (
        <div className="grid gap-x-6 gap-y-4 @min-[700px]:grid-cols-2">
          {fields.map(([field, label]) => (expanded || edits || field === 'story') && (
            <div key={field} className={field === 'story' ? 'col-span-full space-y-1.5' : 'min-w-0 space-y-1.5'}>
              <div className="flex items-center gap-2 text-xs font-medium text-zinc-400">
                {label}
                {data.editedFields.includes(field) && <Badge className="text-[10px]">手动修改</Badge>}
              </div>
              {edits ? (
                <Textarea
                  aria-label={label}
                  value={edits[field] ?? overview[field] ?? ''}
                  rows={4}
                  maxLength={2000}
                  disabled={save.isPending}
                  placeholder="留空保存后恢复自动解析的内容"
                  onChange={(event) => setEdits({ ...edits, [field]: event.target.value })}
                />
              ) : (
                <p className="text-[13px] leading-6 whitespace-pre-wrap text-zinc-200 [overflow-wrap:anywhere]">
                  {overview[field] || '暂无线索'}
                </p>
              )}
            </div>
          ))}
        </div>
      )}
      {edits && overview && (
        <footer className="flex flex-wrap items-center gap-2">
          <p className="mr-auto text-[11px] text-zinc-400">后续解析会保留手动修改的段落。清空对应段落并保存可恢复自动更新。</p>
          <Button size="sm" variant="ghost" disabled={save.isPending} onClick={() => setEdits(null)}>取消</Button>
          <Button
            size="sm"
            disabled={save.isPending || !fields.some(([field]) => (edits[field] ?? overview[field]) !== overview[field])}
            onClick={() => save.mutate({ overview: { ...overview, ...edits }, revision: data.revision })}
          >
            {save.isPending && <LoaderCircle size={12} className="animate-spin" />}
            保存概述
          </Button>
        </footer>
      )}
    </section>
  )
}
