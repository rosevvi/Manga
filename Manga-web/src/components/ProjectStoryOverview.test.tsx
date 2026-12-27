import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import { authorizedRequest } from '@/api/authorizedApi'
import { storyOverviewApi, type StoryOverviewSnapshot } from '@/api/storyOverviewApi'
import { queryKeys } from '@/lib/queryClient'
import ProjectStoryOverview from './ProjectStoryOverview'

vi.mock('@/api/authorizedApi', () => ({ authorizedRequest: vi.fn() }))

const overview = { story: '鉴子沉入湖底。', world: '仙侠', plot: '初醒', characters: '陆江仙', clues: '破损的镜面' }

function render(snapshot: Partial<StoryOverviewSnapshot>) {
  const client = new QueryClient()
  const data: StoryOverviewSnapshot = {
    overview, revision: 4, editable: true, processing: false, editedFields: ['story'],
    coverage: '原文直析 · 第 1–2 章', completedChapters: 2, totalChapters: 2, ...snapshot,
  }
  client.setQueryData([...queryKeys.projects.overview(12), 'story', data.totalChapters], data)
  return renderToStaticMarkup(
    <QueryClientProvider client={client}>
      <ProjectStoryOverview projectId={12} token="test" chapterCount={data.totalChapters} onOpenScript={vi.fn()} />
    </QueryClientProvider>,
  )
}

describe('project story overview', () => {
  it('shows coverage and retained changes and limits editing to the owner', () => {
    const html = render({})
    expect(html).toContain(overview.story)
    expect(html).toContain('原文直析 · 第 1–2 章')
    expect(html).toContain('手动修改')
    expect(html).toContain('编辑概述')
    expect(render({ editable: false })).not.toContain('编辑概述')
  })

  it('distinguishes ongoing analysis from chapters needing attention', () => {
    const running = render({ totalChapters: 3, processing: true })
    expect(running).toContain('正在更新')
    expect(running).toContain(overview.story)
    expect(render({ totalChapters: 3 })).toContain('查看第 3 章')
    expect(render({ totalChapters: 0, completedChapters: 0, overview: null, coverage: '' })).toContain('导入章节后')
  })

  it('sends the displayed revision and preserves an explicit reset to the automatic value', async () => {
    const api = storyOverviewApi('test', 12)
    const draft = { ...overview, clues: '', plot: '初醒后探查湖底' }
    await api.save(draft, 4)
    expect(authorizedRequest).toHaveBeenCalledWith('test', '/projects/12/studio/story-overview', {
      method: 'PUT', body: JSON.stringify({ overview: draft, expectedRevision: 4 }),
    })
  })
})
