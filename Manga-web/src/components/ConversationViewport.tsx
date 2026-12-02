import { useEffect, useRef, useState, type MouseEvent, type ReactNode } from 'react'
import { ArrowDown } from 'lucide-react'
import { cn } from '@/lib/utils'

const END_DISTANCE_PX = 30

function isNearEnd(element: HTMLElement) {
  return element.scrollHeight - element.scrollTop - element.clientHeight <= END_DISTANCE_PX
}

interface ConversationViewportProps {
  enabled?: boolean
  conversationKey?: string | null
  children: ReactNode
}

/** Follow incoming content until the user scrolls back, then offer return to the latest row. */
export default function ConversationViewport({ enabled = false, conversationKey, children }: ConversationViewportProps) {
  const viewport = useRef<HTMLDivElement>(null)
  const thread = useRef<HTMLDivElement>(null)
  const following = useRef(true)
  const [showLatest, setShowLatest] = useState(false)

  useEffect(() => {
    following.current = true
    setShowLatest(false)
    if (!enabled || !viewport.current || !thread.current) return undefined

    const element = viewport.current
    const jumpToEnd = () => {
      if (following.current) element.scrollTop = element.scrollHeight
      else setShowLatest(!isNearEnd(element))
    }
    const observer = new ResizeObserver(jumpToEnd)
    observer.observe(thread.current)
    observer.observe(element)
    jumpToEnd()
    return () => observer.disconnect()
  }, [enabled, conversationKey])

  function updateFollow() {
    if (!enabled || !viewport.current) return
    following.current = isNearEnd(viewport.current)
    setShowLatest(!following.current)
  }

  function holdForUserMessage(event: MouseEvent<HTMLDivElement>) {
    const target = event.target as HTMLElement | null
    if (enabled && target?.closest('.conversation-user-fold[aria-expanded="false"]')) {
      following.current = false
    }
  }

  function returnToLatest() {
    if (!viewport.current) return
    following.current = true
    setShowLatest(false)
    viewport.current.scrollTop = viewport.current.scrollHeight
  }

  return (
    <div
      className="conversation-viewport relative flex min-h-0 flex-1 flex-col overflow-hidden"
      data-conversation={enabled || undefined}
    >
      <div
        ref={viewport}
        onScroll={updateFollow}
        onClickCapture={holdForUserMessage}
        aria-live={enabled ? undefined : 'polite'}
        className="task-center-scroll assistant-output min-h-0 flex-1 overflow-y-auto px-3 py-4"
      >
        <div
          ref={thread}
          className={cn(enabled && 'conversation-thread grid min-w-0 gap-5 [&>*]:min-w-0')}
        >
          {children}
        </div>
      </div>

      {enabled && showLatest && (
        <button
          type="button"
          onClick={returnToLatest}
          className="absolute bottom-3 left-1/2 z-10 inline-flex -translate-x-1/2 cursor-pointer items-center gap-1.5 rounded-full border border-white/[0.16] bg-[#18181c]/95 px-3 py-1.5 text-xs font-medium text-zinc-100 shadow-lg backdrop-blur-md transition-colors hover:bg-white hover:text-zinc-950"
        >
          <ArrowDown size={13} aria-hidden="true" />
          <span>返回最新</span>
        </button>
      )}
    </div>
  )
}
