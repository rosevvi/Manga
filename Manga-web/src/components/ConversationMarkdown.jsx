import { lazy, memo, Suspense, useState } from 'react'
import { Check, Copy } from 'lucide-react'

const Markdown = lazy(async () => {
  const { XMarkdown } = await import('@ant-design/x-markdown')
  return { default: XMarkdown }
})
const STREAM = { hasNextChunk: true, tail: true, enableAnimation: true }

/** Keep code copyable while the surrounding Markdown continues to stream. */
function MarkdownCode({ block, children, className, lang }) {
  const [copied, setCopied] = useState(false)
  if (!block || typeof children !== 'string') {
    return <code className={className}>{children}</code>
  }
  async function copy() {
    try {
      await navigator.clipboard.writeText(children)
      setCopied(true)
    } catch {
      setCopied(false)
    }
  }
  return <div className="conversation-code">
    <div className="conversation-code-header"><span>{lang || 'text'}</span>
      <button type="button" onClick={copy} aria-label={copied ? '代码已复制' : '复制代码'}>
        {copied ? <Check size={14} /> : <Copy size={14} />}
      </button>
    </div>
    <pre><code>{children}</code></pre>
  </div>
}

const COMPONENTS = {
  code: MarkdownCode,
  table: ({ children }) => <div className="conversation-markdown-table"><table>{children}</table></div>,
  'incomplete-table': () => <div className="conversation-table-pending" aria-label="表格生成中"><i /><i /><i /></div>,
  img: ({ src, alt, title }) => <img src={src} alt={alt || ''} title={title} loading="lazy" referrerPolicy="no-referrer" />,
}

/** Use Fusion's chunk fade, stream tail and incomplete-token handling for assistant messages. */
export default memo(function ConversationMarkdown({ text, streaming = false, compact = false }) {
  return <div className={`conversation-markdown${compact ? ' compact' : ''}`}>
    <Suspense fallback={<div className="process-prose">{text}</div>}>
      <Markdown content={text} components={COMPONENTS} paragraphTag="div" escapeRawHtml openLinksInNewTab
        streaming={streaming ? STREAM : undefined} />
    </Suspense>
  </div>
})
