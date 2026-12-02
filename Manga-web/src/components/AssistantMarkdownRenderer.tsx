import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import type { Components } from 'react-markdown'

const plugins = [remarkGfm]
const components: Components = {
  a: ({ node: _node, ...props }) => <a {...props} target="_blank" rel="noreferrer" className="text-zinc-100 underline underline-offset-4 hover:text-white" />,
  img: ({ node: _node, ...props }) => <img {...props} loading="lazy" referrerPolicy="no-referrer" className="max-w-full rounded-lg" />,
  table: ({ node: _node, ...props }) => (
    <div className="my-2 overflow-x-auto rounded-lg border border-white/[0.08] bg-[#141418]">
      <table {...props} className="w-full border-collapse text-xs" />
    </div>
  ),
}

/** 懒加载 GFM 解析，模型输出以普通 Markdown 节点渲染。 */
export default function AssistantMarkdownRenderer({ text }: { text: string }) {
  return <ReactMarkdown remarkPlugins={plugins} components={components} skipHtml>{text}</ReactMarkdown>
}
