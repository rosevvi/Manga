import { lazy, memo, Suspense, useState, type ReactNode } from 'react'
import { Check, Copy } from 'lucide-react'
import { cn } from '@/lib/utils'

const Markdown = lazy(async () => {
  const { XMarkdown } = await import('@ant-design/x-markdown')
  return { default: XMarkdown }
})
const STREAM = { hasNextChunk: true, tail: true, enableAnimation: true }

function MarkdownCode({
  block,
  children,
  className,
  lang,
}: {
  block?: boolean
  children?: ReactNode
  className?: string
  lang?: string
}) {
  const [copied, setCopied] = useState(false)
  if (!block || typeof children !== 'string') {
    return <code className={cn('rounded bg-white/[0.08] px-1.5 py-0.5 font-mono text-[11px] text-zinc-100', className)}>{children}</code>
  }

  async function copy() {
    try {
      await navigator.clipboard.writeText(children as string)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1800)
    } catch {
      setCopied(false)
    }
  }

  return (
    <div className="conversation-code my-2 overflow-hidden rounded-xl border border-white/[0.09] bg-[#0c0c0f]">
      <div className="flex items-center justify-between border-b border-white/[0.07] bg-[#151519] px-3 py-1.5 text-[11px] text-zinc-400">
        <span className="font-mono">{lang || 'text'}</span>
        <button
          type="button"
          onClick={() => { void copy() }}
          aria-label={copied ? '代码已复制' : '复制代码'}
          className="inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-md text-zinc-400 transition-colors hover:bg-white/[0.08] hover:text-white"
        >
          {copied ? <Check size={13} className="text-emerald-400" /> : <Copy size={13} />}
        </button>
      </div>
      <pre className="m-0 overflow-x-auto p-3 font-mono text-xs leading-relaxed text-zinc-200">
        <code>{children}</code>
      </pre>
    </div>
  )
}

const COMPONENTS = {
  code: MarkdownCode,
  table: ({ children }: { children?: ReactNode }) => (
    <div className="conversation-markdown-table my-2 overflow-x-auto rounded-xl border border-white/[0.09] bg-[#121216]">
      <table className="m-0 w-full border-collapse text-xs">{children}</table>
    </div>
  ),
  'incomplete-table': () => (
    <div className="conversation-table-pending my-2 grid grid-cols-2 gap-px overflow-hidden rounded-xl border border-white/[0.08] bg-white/[0.06]" aria-label="表格生成中">
      <i className="col-span-2 h-6 animate-pulse bg-[#16161a]" />
      <i className="h-6 animate-pulse bg-[#131317]" />
      <i className="h-6 animate-pulse bg-[#131317]" />
    </div>
  ),
  img: ({ src, alt, title }: { src?: string; alt?: string; title?: string }) => (
    <img src={src} alt={alt || ''} title={title} loading="lazy" referrerPolicy="no-referrer" className="max-w-full rounded-lg" />
  ),
}

/** 流式 Markdown 渲染（基于 @ant-design/x-markdown + Obsidian 主题变量覆写）。 */
export default memo(function ConversationMarkdown({
  text,
  streaming = false,
  compact = false,
}: {
  text: string
  streaming?: boolean
  compact?: boolean
}) {
  return (
    <div className={cn('conversation-markdown', compact && 'compact')}>
      <Suspense fallback={<div className="whitespace-pre-wrap text-xs text-zinc-300">{text}</div>}>
        <Markdown
          content={text}
          components={COMPONENTS as any}
          paragraphTag="div"
          escapeRawHtml
          openLinksInNewTab
          streaming={streaming ? STREAM : undefined}
        />
      </Suspense>
    </div>
  )
})
