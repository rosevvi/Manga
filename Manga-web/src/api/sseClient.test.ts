import { describe, expect, it } from 'vitest'
import { parseSseJsonFrames } from './sseClient'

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
