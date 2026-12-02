import { forwardRef, useEffect, useId, useRef, useState, type CSSProperties, type ReactNode } from 'react'
import { Bot, ChevronDown, ChevronUp } from 'lucide-react'
import { DEFAULT_ACCOUNT_AVATAR } from '@/constants/auth'

const USER_MESSAGE_PREVIEW_LINES = 5

/** 用助手图标标记每一轮的回复、工具与审批（头像紧贴左边缘）。 */
export const ConversationAssistantTurn = forwardRef<HTMLElement, { children: ReactNode }>(
  ({ children }, ref) => (
    <article
      ref={ref}
      aria-label="项目管理助手"
      className="grid w-full max-w-[900px] min-w-0 grid-cols-[34px_minmax(0,1fr)] items-start gap-2.5"
    >
      <span
        aria-hidden="true"
        className="conversation-avatar inline-flex h-[34px] w-[34px] shrink-0 items-center justify-center rounded-xl border border-white/[0.12] bg-[#1a1a1f] text-zinc-100"
      >
        <Bot size={16} />
      </span>
      <div className="min-w-0 pt-1">{children}</div>
    </article>
  ),
)
ConversationAssistantTurn.displayName = 'ConversationAssistantTurn'

/** 按实际换行折叠长消息，保留原有段落和空行（头像紧贴右边缘）。 */
export function ConversationUserTurn({ text }: { text: string }) {
  const [expanded, setExpanded] = useState(false)
  const [hasOverflow, setHasOverflow] = useState(false)
  const content = useRef<HTMLParagraphElement>(null)
  const button = useRef<HTMLButtonElement>(null)
  const contentId = useId()

  useEffect(() => {
    const paragraph = content.current
    if (!paragraph) return undefined
    const measure = () => {
      const lineHeight = Number.parseFloat(getComputedStyle(paragraph).lineHeight) || 21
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
    const next = !expanded
    setExpanded(next)
    if (!next) {
      requestAnimationFrame(() => button.current?.scrollIntoView({ block: 'nearest' }))
    }
  }

  return (
    <article
      aria-label="你"
      className="grid w-fit max-w-[min(78%,720px)] min-w-0 grid-cols-[minmax(0,1fr)_34px] items-start gap-2.5 justify-self-end"
    >
      <div
        style={{ '--user-preview-lines': USER_MESSAGE_PREVIEW_LINES } as CSSProperties}
        className="min-w-0 rounded-2xl rounded-br-sm border border-white/[0.12] bg-[#1c1c22] px-3.5 py-2.5 text-[13px] leading-[1.65] break-words whitespace-pre-wrap text-zinc-100"
      >
        <div
          id={contentId}
          data-preview={!expanded || undefined}
          data-overflow={hasOverflow || undefined}
          className="conversation-user-content"
        >
          <p ref={content} className="m-0">{text}</p>
        </div>
        {hasOverflow && (
          <button
            ref={button}
            type="button"
            aria-expanded={expanded}
            aria-controls={contentId}
            onClick={toggleMessage}
            className="conversation-user-fold mt-1.5 inline-flex cursor-pointer items-center gap-1 rounded py-0.5 text-xs font-medium text-zinc-300 transition-colors hover:text-white"
          >
            {expanded ? <ChevronUp size={13} aria-hidden="true" /> : <ChevronDown size={13} aria-hidden="true" />}
            <span>{expanded ? '收起消息' : '展开消息'}</span>
          </button>
        )}
      </div>
      <img
        src={DEFAULT_ACCOUNT_AVATAR}
        alt=""
        className="conversation-avatar h-[34px] w-[34px] shrink-0 rounded-full border border-white/[0.14] bg-[#18181c] object-cover"
      />
    </article>
  )
}
