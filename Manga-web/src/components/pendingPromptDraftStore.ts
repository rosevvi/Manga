import type { PromptDraftField } from '@/api/promptDraftApi'

const STORAGE_KEY = 'manga:pending-prompt-drafts:v1'
const PENDING_TTL_MS = 30 * 60 * 1000
const MAX_PENDING_ENTRIES = 50

export interface PendingPromptDraftRecord {
  runId: string
  createdAt: number
}

const memoryStore = new Map<string, PendingPromptDraftRecord>()

function getSessionStorage(): Storage | null {
  try {
    if (typeof window === 'undefined' || !window.sessionStorage) return null
    return window.sessionStorage
  } catch {
    return null
  }
}

function readAll(now = Date.now()): Record<string, PendingPromptDraftRecord> {
  const storage = getSessionStorage()
  const merged: Record<string, PendingPromptDraftRecord> = {}

  if (storage) {
    try {
      const raw = storage.getItem(STORAGE_KEY)
      if (raw) {
        const parsed = JSON.parse(raw)
        if (parsed && typeof parsed === 'object') {
          for (const [key, item] of Object.entries(parsed)) {
            if (
              item
              && typeof item === 'object'
              && typeof (item as PendingPromptDraftRecord).runId === 'string'
              && typeof (item as PendingPromptDraftRecord).createdAt === 'number'
              && now - (item as PendingPromptDraftRecord).createdAt <= PENDING_TTL_MS
            ) {
              merged[key] = item as PendingPromptDraftRecord
            }
          }
        }
      }
    } catch {
      // 存储损坏或不可用时安全降级到内存映射
    }
  }

  for (const [key, item] of memoryStore.entries()) {
    if (now - item.createdAt <= PENDING_TTL_MS) {
      merged[key] = item
    } else {
      memoryStore.delete(key)
    }
  }

  return merged
}

function writeAll(entries: Record<string, PendingPromptDraftRecord>): void {
  const sorted = Object.entries(entries)
    .sort(([, a], [, b]) => b.createdAt - a.createdAt)
    .slice(0, MAX_PENDING_ENTRIES)

  const trimmed = Object.fromEntries(sorted)
  memoryStore.clear()
  for (const [key, value] of sorted) {
    memoryStore.set(key, value)
  }

  const storage = getSessionStorage()
  if (!storage) return
  try {
    if (sorted.length === 0) {
      storage.removeItem(STORAGE_KEY)
    } else {
      storage.setItem(STORAGE_KEY, JSON.stringify(trimmed))
    }
  } catch {
    // 无痕模式或配额受限时保留内存副本即可
  }
}

/** 为资产图片项或分镜字段构建稳定的提示词草稿续接键，供退出重进后无感恢复。 */
export function buildPromptDraftResumeKey(params: {
  projectId?: number | string | null
  field?: PromptDraftField | string | null
  visualId?: number | null
  shotId?: number | null
  request?: any
}): string | null {
  const { projectId, field, visualId, shotId, request } = params
  if (!projectId || !field) return null

  const resolvedVisualId = visualId ?? request?.visualId ?? null
  if (resolvedVisualId !== null && resolvedVisualId !== undefined) {
    return `p:${projectId}:f:${field}:v:${resolvedVisualId}`
  }

  const assetId = request?.assetId ?? null
  const visualKind = request?.image?.visualKind ?? null
  if (assetId !== null && visualKind) {
    return `p:${projectId}:f:${field}:v:new:a:${assetId}:k:${visualKind}`
  }

  const resolvedShotId = shotId ?? request?.shotId ?? null
  if (resolvedShotId !== null && resolvedShotId !== undefined) {
    return `p:${projectId}:f:${field}:s:${resolvedShotId}`
  }

  const chapterId = request?.chapterId ?? null
  if (chapterId !== null) {
    return `p:${projectId}:f:${field}:s:new:c:${chapterId}`
  }

  return null
}

/** 读取指定作用域尚未消费的提示词生成任务标识（自动剔除过期记录）。 */
export function getPendingPromptDraft(
  resumeKey: string | null | undefined,
  now = Date.now(),
): PendingPromptDraftRecord | null {
  if (!resumeKey) return null
  const entries = readAll(now)
  return entries[resumeKey] ?? null
}

/** 记录已受理的提示词生成任务标识，退出弹窗或切换页面后重新进入可无缝续接。 */
export function savePendingPromptDraft(
  resumeKey: string | null | undefined,
  runId: string,
  now = Date.now(),
): void {
  if (!resumeKey || !runId.trim()) return
  const entries = readAll(now)
  entries[resumeKey] = { runId: runId.trim(), createdAt: now }
  writeAll(entries)
}

/** 清理已消费或终态失效的续接记录；若指定 expectedRunId，仅在匹配时清理以防误删新任务。 */
export function clearPendingPromptDraft(
  resumeKey: string | null | undefined,
  expectedRunId?: string | null,
  now = Date.now(),
): void {
  if (!resumeKey) return
  const entries = readAll(now)
  const existing = entries[resumeKey]
  if (!existing) return
  if (expectedRunId && existing.runId !== expectedRunId) return
  delete entries[resumeKey]
  writeAll(entries)
}

/** 仅供单元测试重置存储状态。 */
export function resetPendingPromptDraftStoreForTest(): void {
  memoryStore.clear()
  const storage = getSessionStorage()
  try {
    storage?.removeItem(STORAGE_KEY)
  } catch {
    // ignore
  }
}
