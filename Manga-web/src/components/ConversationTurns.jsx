import { Bot, ChevronDown, ChevronUp } from 'lucide-react'
import { useEffect, useId, useRef, useState } from 'react'
import { DEFAULT_ACCOUNT_AVATAR } from '../constants/auth'

const USER_MESSAGE_PREVIEW_LINES = 5

/** 用助手原有的图标标记每一轮的回复、工具与审批。 */
export function ConversationAssistantTurn({ children, ref }) {
  return <article className="conversation-turn conversation-assistant" ref={ref} aria-label="项目管理助手">
    <span className="task-center-brand conversation-avatar" aria-hidden="true"><Bot size={17} /></span>
    <div className="conversation-assistant-body">{children}</div>
  </article>
}

/** 按实际换行折叠长消息，并保留原有段落和空行。 */
export function ConversationUserTurn({ text }) {
  const [expanded, setExpanded] = useState(false)
  const [hasOverflow, setHasOverflow] = useState(false)
  const content = useRef(null)
  const button = useRef(null)
  const contentId = useId()

  useEffect(() => {
    const paragraph = content.current
    const measure = () => {
      const lineHeight = Number.parseFloat(getComputedStyle(paragraph).lineHeight)
      const overflows = paragraph.scrollHeight > Math.ceil(lineHeight * USER_MESSAGE_PREVIEW_LINES)
      setHasOverflow(overflows)
      if (!overflows) setExpanded(false)
    }
    const observer = new ResizeObserver(measure)
    observer.observe(paragraph)
    measure()
    return () => observer.disconnect()
  }, [text])

  function toggleMessage() {
    setExpanded(!expanded)
    if (expanded) requestAnimationFrame(() => button.current?.scrollIntoView({ block: 'nearest' }))
  }

  return <article className="conversation-turn conversation-user" aria-label="你">
    <div className="conversation-user-bubble" style={{ '--user-preview-lines': USER_MESSAGE_PREVIEW_LINES }}>
      <div className="conversation-user-content" id={contentId} data-preview={!expanded || undefined}
        data-overflow={hasOverflow || undefined}>
        <p ref={content}>{text}</p>
      </div>
      {hasOverflow && <button className="conversation-user-fold" type="button" ref={button} onClick={toggleMessage}
        aria-expanded={expanded} aria-controls={contentId}>
        {expanded ? <ChevronUp size={14} aria-hidden="true" /> : <ChevronDown size={14} aria-hidden="true" />}
        {expanded ? '收起消息' : '展开消息'}
      </button>}
    </div>
    <img className="conversation-avatar conversation-user-avatar" src={DEFAULT_ACCOUNT_AVATAR} alt="" />
  </article>
}
