import { afterEach, describe, expect, it, vi } from 'vitest'
import { configureHttpAuth } from './httpClient'
import { parseSseJsonFrames, streamSseJson } from './sseClient'

describe('parseSseJsonFrames', () => {
  it('parses chunked SSE JSON events across split frames and CRLF', () => {
    const first = parseSseJsonFrames<{ seq: number }>(
      'event: creative-event\r\ndata: {"seq":1}\r\n\r\nevent: creative-event\r\ndata: {"se',
      '',
    )
    expect(first.events).toEqual([{ seq: 1 }])
    expect(first.buffer).toBe('event: creative-event\ndata: {"se')

    const second = parseSseJsonFrames<{ seq: number }>('q":2}\r\n\r\n', first.buffer)
    expect(second.events).toEqual([{ seq: 2 }])
    expect(second.buffer).toBe('')
  })

  it('ignores comment-only or empty frames', () => {
    const result = parseSseJsonFrames<{ ok: boolean }>(': heartbeat\n\ndata: {"ok":true}\n\n', '')
    expect(result.events).toEqual([{ ok: true }])
  })
})

describe('streamSseJson auth refresh', () => {
  afterEach(() => {
    vi.restoreAllMocks()
    configureHttpAuth({ getAccessToken: () => null })
  })

  it('refreshes token once and reconnects SSE stream when initial open returns 401', async () => {
    const refreshAccessToken = vi.fn().mockResolvedValue('sse-fresh-token')
    configureHttpAuth({
      getAccessToken: () => 'sse-expired-token',
      refreshAccessToken,
    })

    const encoder = new TextEncoder()
    const stream = new ReadableStream({
      start(controller) {
        controller.enqueue(encoder.encode('data: {"seq":7}\n\n'))
        controller.close()
      },
    })
    const fetchSpy = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(stream, { status: 200 }))

    const received: Array<{ seq: number }> = []
    await streamSseJson<{ seq: number }>({
      path: '/creative/runs/r-1/events',
      accessToken: 'sse-expired-token',
      onEvent: (event) => received.push(event),
    })

    expect(refreshAccessToken).toHaveBeenCalledWith('sse-expired-token')
    expect(fetchSpy).toHaveBeenCalledTimes(2)
    expect(fetchSpy.mock.calls[1]?.[1]?.headers).toEqual(expect.objectContaining({
      Authorization: 'Bearer sse-fresh-token',
    }))
    expect(received).toEqual([{ seq: 7 }])
  })
})
