import { AUTH_CONFIG } from '@/constants/auth'
import {
  notifyHttpUnauthorized,
  refreshHttpAccessToken,
  resolveHttpAccessToken,
} from '@/api/httpClient'
import { ApiError } from '@/types/api'

export interface SseJsonStreamOptions<TEvent> {
  path: string
  accessToken: string
  query?: URLSearchParams | Record<string, string>
  onEvent: (event: TEvent) => void
  signal?: AbortSignal
  errorMessage?: string
}

export interface SseNamedEvent {
  event: string
  data: string
}

export interface SseNamedStreamOptions {
  path: string
  accessToken: string
  method?: string
  body?: unknown
  onEvent?: (event: SseNamedEvent) => void
  signal?: AbortSignal
  errorMessage?: string
}

/** 携带最新访问令牌发起 SSE 连接，建连返回 401 时尝试单次无感续期并重连。 */
async function openAuthorizedSse(
  url: string,
  requestedToken: string,
  init: Omit<RequestInit, 'headers'> & { headers?: Record<string, string> },
): Promise<{ response: Response; usedToken: string }> {
  const initialToken = resolveHttpAccessToken(requestedToken) ?? requestedToken
  const send = (token: string) =>
    fetch(url, {
      ...init,
      headers: {
        ...(init.headers ?? {}),
        Authorization: `${AUTH_CONFIG.bearerType} ${token}`,
      },
    })

  let usedToken = initialToken
  let response = await send(usedToken)
  if (response.status === 401 && usedToken) {
    let refreshedToken: string | null = null
    try {
      refreshedToken = await refreshHttpAccessToken(usedToken)
    } catch {
      return { response, usedToken }
    }
    if (refreshedToken) {
      usedToken = refreshedToken
      response = await send(usedToken)
    }
  }
  return { response, usedToken }
}

/** 解析单个 SSE 文本块中的 JSON data 帧，返回完整事件与未闭合余量。 */
export function parseSseJsonFrames<TEvent>(chunkText: string, previousBuffer = ''): {
  events: TEvent[]
  buffer: string
} {
  const combined = (previousBuffer + chunkText).replaceAll('\r\n', '\n')
  const frames = combined.split('\n\n')
  const buffer = frames.pop() ?? ''
  const events: TEvent[] = []
  for (const frame of frames) {
    const data = frame
      .split('\n')
      .filter((line) => line.startsWith('data:'))
      .map((line) => line.slice(5).trimStart())
      .join('\n')
    if (data) {
      events.push(JSON.parse(data) as TEvent)
    }
  }
  return { events, buffer }
}

/**
 * 通过带 Authorization 请求头的原生 fetch + ReadableStream 消费 JSON SSE 流。
 * 专用于 Creative Run 事件流，支持 afterSequence 断点续传与 AbortSignal 中止。
 */
export async function streamSseJson<TEvent>({
  path,
  accessToken,
  query,
  onEvent,
  signal,
  errorMessage = 'Unable to open SSE event stream',
}: SseJsonStreamOptions<TEvent>): Promise<void> {
  const search = query instanceof URLSearchParams
    ? query.toString()
    : query
      ? new URLSearchParams(query).toString()
      : ''
  const url = `${AUTH_CONFIG.apiBaseUrl}${path}${search ? `?${search}` : ''}`
  const { response, usedToken } = await openAuthorizedSse(url, accessToken, { signal })
  if (!response.ok || !response.body) {
    const apiError = new ApiError(errorMessage, { status: response.status })
    if (response.status === 401 && usedToken) {
      notifyHttpUnauthorized(usedToken, apiError)
    }
    throw apiError
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''

  while (true) {
    const { value, done } = await reader.read()
    const chunk = decoder.decode(value ?? new Uint8Array(), { stream: !done })
    const parsed = parseSseJsonFrames<TEvent>(chunk, buffer)
    buffer = parsed.buffer
    for (const item of parsed.events) {
      onEvent(item)
    }
    if (done) {
      if (buffer.trim()) {
        const trailing = parseSseJsonFrames<TEvent>('\n\n', buffer)
        for (const item of trailing.events) onEvent(item)
      }
      break
    }
  }
}

/**
 * 通过原生 fetch + ReadableStream 消费命名 SSE 事件（event + data 行），用于流式剧本生成。
 */
export async function streamSseNamedEvents({
  path,
  accessToken,
  method = 'POST',
  body,
  onEvent,
  signal,
  errorMessage = 'Event stream is unavailable',
}: SseNamedStreamOptions): Promise<void> {
  const { response, usedToken } = await openAuthorizedSse(`${AUTH_CONFIG.apiBaseUrl}${path}`, accessToken, {
    method,
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
    signal,
  })
  if (!response.ok) {
    const payload = await response.json().catch(() => null) as { message?: string; code?: string } | null
    const apiError = new ApiError(payload?.message ?? errorMessage, {
      status: response.status,
      code: payload?.code,
    })
    if (response.status === 401 && usedToken) {
      notifyHttpUnauthorized(usedToken, apiError)
    }
    throw apiError
  }
  if (!response.body) {
    throw new ApiError(errorMessage, { status: response.status })
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let eventName = 'message'
  let eventData: string[] = []

  const dispatch = () => {
    if (eventData.length === 0) return
    onEvent?.({ event: eventName, data: eventData.join('\n') })
    eventName = 'message'
    eventData = []
  }

  while (true) {
    const { value, done } = await reader.read()
    buffer += decoder.decode(value ?? new Uint8Array(), { stream: !done })
    const lines = buffer.split(/\r?\n/)
    buffer = lines.pop() ?? ''
    for (const line of lines) {
      if (!line) {
        dispatch()
      } else if (line.startsWith('event:')) {
        eventName = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        eventData.push(line.slice(5).trimStart())
      }
    }
    if (done) {
      dispatch()
      break
    }
  }
}
