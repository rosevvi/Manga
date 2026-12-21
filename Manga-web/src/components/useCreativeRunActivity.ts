import { useEffect, useRef, useState } from 'react'
import {
  getCreativeRun,
  getCreativeRunGraph,
  getCreativeRunTimeline,
  getRepairDecisions,
  streamCreativeRunEvents,
} from '../api/creativeRunApi'
import { CREATIVE_TERMINAL_STATUSES } from '../constants/changeSet'
import { getErrorMessage } from '@/lib/errors'
import { createSequenceBuffer, loadTimelineSince } from './creativeTimeline'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'

export interface UseCreativeRunActivityCallbacks {
  historyOnly?: boolean
  onChanged?: (run: any) => void
}

const STREAM_BATCH_MS = 48
const STREAM_DELTA_EVENTS = new Set(['CONTENT_DELTA', 'REASONING_DELTA'])
const TERMINAL_EVENT_TYPES = new Set(['RUN_COMPLETED', 'RUN_FAILED', 'RUN_CANCELLED'])

/** 快照与分页先快速恢复历史上下文，仅对进行中的任务按最新游标接入 SSE 并合并增量渲染。 */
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
    let flushTimer: number | null = null
    let pendingStreamItems: any[] = []
    let controller: AbortController | undefined
    const sequence = createSequenceBuffer()
    const all = new Map<number, any>()
    setRun(null)
    setGraph(null)
    setEvents([])
    setRepairs([])
    setError('')
    setAppliedSequence(0)

    const cancelSnapshotPollIfSettled = () => {
      if (terminal && latestGraph && sequence.cursor >= (latestGraph.throughSequence || 0)) {
        window.clearTimeout(timer)
        timer = undefined
      }
    }

    const accept = (items: any[]) => {
      if (stopped || !items.length) return
      const ready = sequence.push(items)
      if (!ready.length) return
      for (const item of ready) all.set(item.sequence, { ...item, runId })
      const current = [...all.values()]
      setEvents(current)
      setAppliedSequence(sequence.cursor)
      if (ready.some((item) => TERMINAL_EVENT_TYPES.has(item.type))) {
        terminal = true
        controller?.abort()
        window.clearTimeout(reconnect)
      }
      cancelSnapshotPollIfSettled()
    }

    const flushStream = () => {
      if (flushTimer != null) {
        window.clearTimeout(flushTimer)
        flushTimer = null
      }
      if (stopped || !pendingStreamItems.length) {
        pendingStreamItems = []
        return
      }
      const batch = pendingStreamItems
      pendingStreamItems = []
      accept(batch)
    }

    const enqueueStreamItem = (item: any, eventType: string) => {
      pendingStreamItems.push(item)
      if (!STREAM_DELTA_EVENTS.has(eventType)) {
        flushStream()
        return
      }
      if (flushTimer == null) {
        flushTimer = window.setTimeout(flushStream, STREAM_BATCH_MS)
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
          const beforeCursor = sequence.cursor
          const loaded = await loadTimelineSince(
            (after) => getCreativeRunTimeline(accessToken, runId, after),
            sequence.cursor,
            () => stopped,
            historyOnly ? undefined : accept,
          )
          if (historyOnly && loaded) accept(loaded.items)
          if (
            !stopped &&
            sequence.cursor > beforeCursor &&
            sequence.cursor < (latestGraph?.throughSequence || 0)
          ) {
            replayAgain = true
          }
        } while (replayAgain && !stopped)
      } catch (failure: unknown) {
        if (!stopped) setError(getErrorMessage(failure))
      } finally {
        replayPending = false
        cancelSnapshotPollIfSettled()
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
              if (CREATIVE_TERMINAL_STATUSES.has(value.status)) {
                terminal = true
                controller?.abort()
                window.clearTimeout(reconnect)
              }
              setRun(value)
              callbackRef.current?.onChanged?.(value)
            }),
            getCreativeRunGraph(accessToken, runId).then((value) => {
              if (stopped) return
              latestGraph = value
              setGraph(value)
              if (sequence.cursor < value.throughSequence && !replayPending) void replay()
            }),
            historyOnly
              ? Promise.resolve()
              : getRepairDecisions(accessToken, runId).then((value) => {
                  if (!stopped) setRepairs(value)
                }),
          ])
          if (!stopped) setError('')
        } while (snapshotAgain && !stopped)
      } catch (failure: unknown) {
        if (!stopped) setError(getErrorMessage(failure))
      } finally {
        snapshotPending = false
        const caughtUp = latestGraph ? sequence.cursor >= (latestGraph.throughSequence || 0) : false
        if (!historyOnly && !stopped && (!terminal || !caughtUp)) {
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
            if (event.activity) {
              enqueueStreamItem({ ...event.activity, runId: event.runId }, event.eventType)
            }
            if (!event.activity || sequence.hasGap) {
              flushStream()
              void replay()
            }
            if (!STREAM_DELTA_EVENTS.has(event.eventType) && !wakeTimer) {
              wakeTimer = window.setTimeout(() => {
                wakeTimer = null
                void snapshot()
              }, 300)
            }
          },
          controller.signal,
        )
      } catch (failure: unknown) {
        if (!stopped && !controller.signal.aborted) setError(getErrorMessage(failure))
      } finally {
        flushStream()
      }
      if (!stopped && !terminal) {
        void replay()
        reconnect = window.setTimeout(connect, 1500)
      }
    }

    refreshRef.current = async () => {
      await Promise.all([snapshot(), replay()])
    }
    void Promise.all([snapshot(), replay()]).then(() => {
      if (!historyOnly && !stopped && !terminal) void connect()
    })
    return () => {
      stopped = true
      controller?.abort()
      window.clearTimeout(timer)
      window.clearTimeout(reconnect)
      if (wakeTimer != null) window.clearTimeout(wakeTimer)
      if (flushTimer != null) window.clearTimeout(flushTimer)
      pendingStreamItems = []
      refreshRef.current = null
    }
  }, [accessToken, historyOnly, runId])

  return { run, graph, events, repairs, error, setError, appliedSequence, refreshRef }
}
