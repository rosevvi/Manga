import type { PromptDraftField } from '@/api/promptDraftApi'

const STORAGE_KEY = 'manga:pending-prompt-drafts:v1'
const PENDING_TTL_MS = 30 * 60 * 1000
const MAX_PENDING_ENTRIES = 50

export const PENDING_PROMPT_DRAFTS_CHANGED = 'manga:pending-prompt-drafts-changed'

export type PendingPromptDraftStatus = 'RUNNING' | 'READY'

export interface PendingPromptDraftMeta {
  projectId?: string
  field?: string
  assetId?: number | null
  visualId?: number | null
  visualKind?: string | null
  slotId?: string | null
  label?: string | null
  status?: PendingPromptDraftStatus
}

export interface PendingPromptDraftRecord extends PendingPromptDraftMeta {
  runId: string
  createdAt: number
}

export interface PendingPromptDraftEntry extends PendingPromptDraftRecord {
  key: string
}

const memoryStore = new Map<string, PendingPromptDraftRecord>()

function notifyPendingPromptDraftsChanged(): void {
  if (typeof window === 'undefined') return
  try {
    window.dispatchEvent(new CustomEvent(PENDING_PROMPT_DRAFTS_CHANGED))
  } catch {
    // ignore in restricted environments
  }
}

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

function writeAll(entries: Record<string, PendingPromptDraftRecord>, emit = true): void {
  const sorted = Object.entries(entries)
    .sort(([, a], [, b]) => b.createdAt - a.createdAt)
    .slice(0, MAX_PENDING_ENTRIES)

  const trimmed = Object.fromEntries(sorted)
  memoryStore.clear()
  for (const [key, value] of sorted) {
    memoryStore.set(key, value)
  }

  const storage = getSessionStorage()
  if (storage) {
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

  if (emit) notifyPendingPromptDraftsChanged()
}

/** 为资产图片项或分镜字段构建稳定的提示词草稿续接键；新建图片传入 slotId 时支持多条并发生成。 */
export function buildPromptDraftResumeKey(params: {
  projectId?: number | string | null
  field?: PromptDraftField | string | null
  visualId?: number | null
  shotId?: number | null
  slotId?: string | null
  request?: any
}): string | null {
  const { projectId, field, visualId, shotId, slotId, request } = params
  if (!projectId || !field) return null

  const resolvedVisualId = visualId ?? request?.visualId ?? null
  if (resolvedVisualId !== null && resolvedVisualId !== undefined) {
    return `p:${projectId}:f:${field}:v:${resolvedVisualId}`
  }

  const assetId = request?.assetId ?? null
  const visualKind = request?.image?.visualKind ?? null
  if (assetId !== null && visualKind) {
    return slotId
      ? `p:${projectId}:f:${field}:v:new:a:${assetId}:k:${visualKind}:slot:${slotId}`
      : `p:${projectId}:f:${field}:v:new:a:${assetId}:k:${visualKind}`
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

/** 按项目列出当前所有未过期的提示词生成任务，按创建时间升序稳定排列。 */
export function listPendingPromptDrafts(
  projectId?: number | string | null,
  now = Date.now(),
): PendingPromptDraftEntry[] {
  const entries = readAll(now)
  const targetPrefix = projectId != null ? `p:${projectId}:` : null
  return Object.entries(entries)
    .filter(([key, item]) => {
      if (!targetPrefix) return true
      if (item.projectId != null) return String(item.projectId) === String(projectId)
      return key.startsWith(targetPrefix)
    })
    .map(([key, item]) => ({ ...item, key }))
    .sort((left, right) => left.createdAt - right.createdAt)
}

/** 记录已受理的提示词生成任务标识与归属元信息，退出抽屉后仍可在页面卡片感知并无缝续接。 */
export function savePendingPromptDraft(
  resumeKey: string | null | undefined,
  runId: string,
  now = Date.now(),
  meta?: PendingPromptDraftMeta,
): void {
  if (!resumeKey || !runId.trim()) return
  const entries = readAll(now)
  entries[resumeKey] = {
    ...(meta ?? {}),
    status: meta?.status ?? 'RUNNING',
    runId: runId.trim(),
    createdAt: now,
  }
  writeAll(entries)
}

/** 更新已记录提示词草稿的运行状态（如后台完成后切换为 READY）。 */
export function updatePendingPromptDraftStatus(
  resumeKey: string | null | undefined,
  expectedRunId: string | null | undefined,
  status: PendingPromptDraftStatus,
  now = Date.now(),
): void {
  if (!resumeKey) return
  const entries = readAll(now)
  const existing = entries[resumeKey]
  if (!existing) return
  if (expectedRunId && existing.runId !== expectedRunId) return
  if (existing.status === status) return
  entries[resumeKey] = { ...existing, status }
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
