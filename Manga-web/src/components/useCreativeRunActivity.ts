import { useEffect, useRef, useState } from 'react'
import {
  getCreativeRun,
  getCreativeRunGraph,
  getCreativeRunTimeline,
  getRepairDecisions,
  streamCreativeRunEvents,
} from '../api/creativeRunApi'
import { CREATIVE_TERMINAL_STATUSES } from '../constants/changeSet'
import { createSequenceBuffer, loadTimelineSince } from './creativeTimeline'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'

export interface UseCreativeRunActivityCallbacks {
  historyOnly?: boolean
  onChanged?: (run: any) => void
}

/** 快照补充结构，SSE 直接推进事件；二者独立，慢快照不会阻止正文更新。 */
export default function useCreativeRunActivity(
  accessToken: string,
  runId: string,
  callbacks?: UseCreativeRunActivityCallbacks,
) {
  const historyOnly = callbacks?.historyOnly === true
  const [run, setRun] = useState<any>(null)
  const [graph, setGraph] = useState<any>(null)
  const [events, setEvents] = useState<any[]>([])
  const [repairs, setRepairs] = useState<any[]>([])
  const [error, setError] = useState('')
  const [appliedSequence, setAppliedSequence] = useState(0)
  const refreshRef = useRef<(() => Promise<void>) | null>(null)
  const callbackRef = useRef(callbacks)
  callbackRef.current = callbacks

  useEffect(() => {
    let stopped = false
    let terminal = false
    let snapshotPending = false
    let snapshotAgain = false
    let replayPending = false
    let replayAgain = false
    let latestRun: any
    let latestGraph: any
    let timer: number | undefined
    let reconnect: number | undefined
    let wakeTimer: number | null | undefined
    let controller: AbortController | undefined
    const sequence = createSequenceBuffer()
    const all = new Map<number, any>()
    setRun(null)
    setGraph(null)
    setEvents([])
    setRepairs([])
    setError('')
    setAppliedSequence(0)

    const accept = (items: any[]) => {
      if (stopped) return
      const ready = sequence.push(items)
      if (!ready.length) return
      for (const item of ready) all.set(item.sequence, { ...item, runId })
      const current = [...all.values()]
      setEvents(current)
      setAppliedSequence(sequence.cursor)
      if (ready.some((item) => ['RUN_COMPLETED', 'RUN_FAILED', 'RUN_CANCELLED'].includes(item.type))) {
        terminal = true
      }
    }

    const replay = async () => {
      if (replayPending) {
        replayAgain = true
        return
      }
      replayPending = true
      try {
        do {
          replayAgain = false
          const loaded = await loadTimelineSince(
            (after) => getCreativeRunTimeline(accessToken, runId, after),
            sequence.cursor,
            () => stopped,
            historyOnly ? undefined : accept,
          )
          if (historyOnly && loaded) accept(loaded.items)
        } while (replayAgain && !stopped)
      } catch (failure: any) {
        if (!stopped) setError(failure?.message || String(failure))
      } finally {
        replayPending = false
      }
    }

    const snapshot = async () => {
      if (snapshotPending) {
        snapshotAgain = true
        return
      }
      snapshotPending = true
      try {
        do {
          snapshotAgain = false
          await Promise.all([
            getCreativeRun(accessToken, runId).then((value) => {
              if (stopped) return
              if (
                latestRun &&
                !CREATIVE_TERMINAL_STATUSES.has(latestRun.status) &&
                CREATIVE_TERMINAL_STATUSES.has(value.status) &&
                value.projectId
              ) {
                notifyCreativeProjectChanged(value.projectId)
              }
              latestRun = value
              setRun(value)
              callbackRef.current?.onChanged?.(value)
            }),
            getCreativeRunGraph(accessToken, runId).then((value) => {
              if (stopped) return
              latestGraph = value
              setGraph(value)
              if (sequence.cursor < value.throughSequence) void replay()
            }),
            historyOnly
              ? Promise.resolve()
              : getRepairDecisions(accessToken, runId).then((value) => {
                  if (!stopped) setRepairs(value)
                }),
          ])
          if (!stopped) setError('')
        } while (snapshotAgain && !stopped)
      } catch (failure: any) {
        if (!stopped) setError(failure?.message || String(failure))
      } finally {
        snapshotPending = false
        if (
          !historyOnly &&
          !stopped &&
          (!terminal || sequence.cursor < (latestGraph?.throughSequence || 0))
        ) {
          window.clearTimeout(timer)
          timer = window.setTimeout(snapshot, 3000)
        }
      }
    }

    const connect = async () => {
      if (stopped || terminal) return
      controller = new AbortController()
      try {
        await streamCreativeRunEvents(
          accessToken,
          runId,
          sequence.cursor,
          (event) => {
            if (stopped) return
            if (event.activity) accept([{ ...event.activity, runId: event.runId }])
            if (!event.activity || sequence.hasGap) void replay()
            if (!['CONTENT_DELTA', 'REASONING_DELTA'].includes(event.eventType) && !wakeTimer) {
              wakeTimer = window.setTimeout(() => {
                wakeTimer = null
                void snapshot()
              }, 300)
            }
          },
          controller.signal,
        )
      } catch (failure: any) {
        if (!stopped && !controller.signal.aborted) setError(failure?.message || String(failure))
      }
      if (!stopped && !terminal) {
        void replay()
        reconnect = window.setTimeout(connect, 1500)
      }
    }

    refreshRef.current = async () => {
      await Promise.all([snapshot(), replay()])
    }
    void snapshot()
    void replay()
    if (!historyOnly) void connect()
    return () => {
      stopped = true
      controller?.abort()
      window.clearTimeout(timer)
      window.clearTimeout(reconnect)
      if (wakeTimer != null) window.clearTimeout(wakeTimer)
      refreshRef.current = null
    }
  }, [accessToken, historyOnly, runId])

  return { run, graph, events, repairs, error, setError, appliedSequence, refreshRef }
}
