import { useEffect, useRef, useState } from 'react'
import { ArrowDown } from 'lucide-react'

const END_DISTANCE_PX = 30

function isNearEnd(element) {
  return element.scrollHeight - element.scrollTop - element.clientHeight <= END_DISTANCE_PX
}

/** Follow incoming content until the user scrolls back, then offer return to the latest row. */
export default function ConversationViewport({ enabled, conversationKey, children }) {
  const viewport = useRef(null)
  const thread = useRef(null)
  const following = useRef(true)
  const [showLatest, setShowLatest] = useState(false)

  useEffect(() => {
    following.current = true
    setShowLatest(false)
    if (!enabled) return undefined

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
    if (!enabled) return
    following.current = isNearEnd(viewport.current)
    setShowLatest(!following.current)
  }

  function holdForUserMessage(event) {
    if (enabled && event.target.closest('.conversation-user-fold[aria-expanded="false"]')) {
      // Opening an older message should keep its first lines in view.
      following.current = false
    }
  }

  function returnToLatest() {
    following.current = true
    setShowLatest(false)
    const element = viewport.current
    element.scrollTop = element.scrollHeight
  }

  return <div className="conversation-viewport" data-conversation={enabled || undefined}>
    <div className="task-center-scroll assistant-output" ref={viewport} onScroll={updateFollow} onClickCapture={holdForUserMessage}
      aria-live={enabled ? undefined : 'polite'}>
      <div className={enabled ? 'conversation-thread' : undefined} ref={thread}>{children}</div>
    </div>
    {enabled && showLatest && <button type="button" className="conversation-latest" onClick={returnToLatest}>
      <ArrowDown size={14} aria-hidden="true" />返回最新
    </button>}
  </div>
}
