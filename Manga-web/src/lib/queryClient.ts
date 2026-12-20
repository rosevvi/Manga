import { QueryClient } from '@tanstack/react-query'
import { isApiError } from '@/types/api'

/** 全局 TanStack Query 客户端：4xx 业务错误不重试，避免无效请求风暴。 */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 15_000,
      refetchOnWindowFocus: false,
      retry: (failureCount, error) => {
        if (isApiError(error) && error.status !== undefined && error.status >= 400 && error.status < 500) {
          return false
        }
        return failureCount < 1
      },
    },
    mutations: {
      retry: false,
    },
  },
})

/** 集中维护各领域 Query Key，确保缓存命中与失效刷新一致。 */
export const queryKeys = {
  auth: {
    me: (token: string | null | undefined) => ['auth', 'me', token] as const,
    wechatQrStatus: (loginToken: string | null) => ['auth', 'wechat-qr', loginToken] as const,
  },
  aiProviders: {
    all: ['ai-providers'] as const,
    options: (token: string) => ['ai-providers', 'options', token] as const,
    configs: (token: string) => ['ai-providers', 'configs', token] as const,
  },
  projects: {
    all: ['projects'] as const,
    list: (token: string) => ['projects', 'list', token] as const,
    workspace: (projectId: number | string) => ['projects', 'workspace', String(projectId)] as const,
    overview: (projectId: number | string) => ['projects', 'overview', String(projectId)] as const,
    storyboards: (projectId: number | string) => ['projects', 'storyboards', String(projectId)] as const,
    manualRuns: (projectId: number | string) => ['projects', 'manual-runs', String(projectId)] as const,
    chapter: (projectId: number | string, chapterId: number | string) =>
      ['projects', 'chapter', String(projectId), String(chapterId)] as const,
    chapterAssets: (projectId: number | string, chapterId: number | string) =>
      ['projects', 'chapter-assets', String(projectId), String(chapterId)] as const,
    chapterExtraction: (projectId: number | string, chapterId: number | string) =>
      ['projects', 'chapter-extraction', String(projectId), String(chapterId)] as const,
    worldVisualBible: (projectId: number | string) =>
      ['projects', 'world-visual-bible', String(projectId)] as const,
    referenceVisuals: (projectId: number | string) =>
      ['projects', 'reference-visuals', String(projectId)] as const,
  },
  tasks: {
    active: (token: string) => ['tasks', 'active', token] as const,
  },
  runs: {
    detail: (runId: string) => ['runs', 'detail', runId] as const,
    graph: (runId: string) => ['runs', 'graph', runId] as const,
  },
} as const
