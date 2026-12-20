import { useMemo, useState } from 'react'
import {
  Box,
  Check,
  ChevronDown,
  ChevronUp,
  Code2,
  Compass,
  Copy,
  Film,
  Mountain,
  Sparkles,
  UserRound,
} from 'lucide-react'
import { CREATIVE_OPERATION } from '@/constants/creative'
import { toast } from '@/stores/toastStore'
import ConversationMarkdown from './ConversationMarkdown'
import {
  parseAssetConceptResult,
  parseModularTextBlocks,
  parseWorldVisualBibleResult,
  type ParsedAssetConceptKind,
  type ParsedAssetConceptResult,
  type ParsedWorldVisualBibleResult,
} from './structuredTaskResult'
import { cn } from '@/lib/utils'

interface StructuredTaskResultCardProps {
  operationType?: string | null
  value?: string | null
  valueZh?: string | null
  compact?: boolean
}

const ASSET_KIND_ICON: Record<ParsedAssetConceptKind, typeof Sparkles> = {
  CHARACTER: UserRound,
  SCENE: Mountain,
  PROP: Box,
  ASSET: Sparkles,
}

/** Codex / Antigravity 风格的类型化任务结果卡片：把资产概念 JSON 与分模块演出/提示词渲染为精致可读卡片。 */
export default function StructuredTaskResultCard({
  operationType,
  value,
  valueZh,
  compact = false,
}: StructuredTaskResultCardProps) {
  const worldBible = useMemo(() => parseWorldVisualBibleResult(value), [value])
  const assetConcept = useMemo(() => (worldBible ? null : parseAssetConceptResult(value)), [worldBible, value])
  if (worldBible) {
    return <WorldBibleResultCard bible={worldBible} compact={compact} />
  }
  if (assetConcept) {
    return <AssetConceptResultCard concept={assetConcept} compact={compact} />
  }
  const hasZh = Boolean(valueZh?.trim())
  const activeBlocks = useMemo(() => parseModularTextBlocks(value), [value])
  const zhBlocks = useMemo(() => (hasZh ? parseModularTextBlocks(valueZh) : null), [hasZh, valueZh])
  if (activeBlocks || zhBlocks) {
    return (
      <ModularResultCard
        operationType={operationType}
        value={value || ''}
        valueZh={valueZh || undefined}
        compact={compact}
      />
    )
  }
  return <ConversationMarkdown text={value?.trim() || '此字段留空'} compact={compact} />
}

function WorldBibleResultCard({
  bible,
  compact,
}: {
  bible: ParsedWorldVisualBibleResult
  compact: boolean
}) {
  const [showRawJson, setShowRawJson] = useState(false)
  const [copied, setCopied] = useState(false)

  const copyMarkdown = async () => {
    try {
      await navigator.clipboard.writeText(bible.copyMarkdown)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1800)
    } catch {
      toast.error('复制失败，请手动选中复制')
    }
  }

  return (
    <article
      className={cn(
        'overflow-hidden rounded-2xl border border-white/[0.08] bg-[#121216] shadow-xs',
        compact && 'rounded-xl',
      )}
    >
      <header className={cn(
        'flex flex-wrap items-center justify-between gap-2 border-b border-white/[0.07] bg-white/[0.02]',
        compact ? 'px-3.5 py-2.5' : 'px-4 py-3',
      )}>
        <div className="flex min-w-0 flex-wrap items-center gap-2">
          <span
            aria-hidden="true"
            className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-amber-400/25 bg-amber-500/12 text-amber-300"
          >
            <Compass size={14} />
          </span>
          <h3 className="truncate text-[13.5px] font-semibold tracking-tight text-zinc-100">
            世界美术圣经
          </h3>
          <span className="inline-flex items-center rounded-md border border-white/[0.08] bg-white/[0.04] px-1.5 py-0.5 text-[10px] font-medium text-zinc-400">
            {bible.sections.length} 项规范
          </span>
          {bible.sceneTopology.length > 0 && (
            <span className="inline-flex items-center rounded-md border border-emerald-400/25 bg-emerald-500/12 px-2 py-0.5 text-[10px] font-medium text-emerald-200">
              {bible.sceneTopology.length} 处场景拓扑
            </span>
          )}
        </div>

        <button
          type="button"
          onClick={() => { void copyMarkdown() }}
          className="inline-flex h-7 cursor-pointer items-center gap-1 rounded-lg border border-white/[0.08] bg-white/[0.03] px-2 text-[11px] text-zinc-400 transition-colors hover:border-white/[0.16] hover:bg-white/[0.08] hover:text-zinc-100"
        >
          {copied ? <Check size={12} className="text-emerald-400" /> : <Copy size={12} />}
          <span>{copied ? '已复制' : '复制圣经'}</span>
        </button>
      </header>

      <div className="divide-y divide-white/[0.06]">
        {bible.sections.map((section) => (
          <section key={section.key} className={cn('space-y-1.5', compact ? 'px-3.5 py-2.5' : 'px-4 py-3')}>
            <div className="flex items-center gap-1.5">
              <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-amber-400/80" />
              <h4 className="text-[11px] font-semibold tracking-wide text-zinc-400">
                {section.label}
              </h4>
            </div>
            <p className="whitespace-pre-wrap break-words text-[12.5px] leading-[1.7] text-zinc-200">
              {section.raw}
            </p>
          </section>
        ))}

        {bible.sceneTopology.length > 0 && (
          <section className={cn('space-y-2', compact ? 'px-3.5 py-2.5' : 'px-4 py-3')}>
            <div className="flex items-center gap-1.5">
              <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-emerald-400/80" />
              <h4 className="text-[11px] font-semibold tracking-wide text-zinc-400">
                场景空间拓扑
              </h4>
            </div>
            <ul className="space-y-1.5">
              {bible.sceneTopology.map((item) => (
                <li
                  key={item.sceneName}
                  className="rounded-xl border border-white/[0.06] bg-white/[0.02] px-3 py-2 text-[12px]"
                >
                  <div className="flex flex-wrap items-center gap-1.5">
                    <strong className="font-medium text-zinc-100">{item.sceneName}</strong>
                    <span className={cn(
                      'inline-flex items-center rounded-md border px-1.5 py-0.5 text-[10px] font-medium',
                      item.parentSceneName
                        ? 'border-emerald-400/25 bg-emerald-500/10 text-emerald-200'
                        : 'border-white/[0.1] bg-white/[0.05] text-zinc-300',
                    )}>
                      {item.parentSceneName ? `归属 · ${item.parentSceneName}` : '顶层 / 母场景'}
                    </span>
                  </div>
                  {item.spatialRelation && (
                    <p className="mt-1 text-[11.5px] leading-relaxed text-zinc-400">{item.spatialRelation}</p>
                  )}
                </li>
              ))}
            </ul>
          </section>
        )}
      </div>

      <footer className="border-t border-white/[0.06] bg-white/[0.01] px-4 py-2">
        <button
          type="button"
          aria-expanded={showRawJson}
          onClick={() => setShowRawJson((prev) => !prev)}
          className="inline-flex cursor-pointer items-center gap-1.5 text-[11px] text-zinc-500 transition-colors hover:text-zinc-300"
        >
          <Code2 size={12} aria-hidden="true" />
          <span>{showRawJson ? '收起原始 JSON' : '查看原始 JSON'}</span>
          {showRawJson ? <ChevronUp size={12} /> : <ChevronDown size={12} />}
        </button>
        {showRawJson && (
          <pre className="mt-2 max-h-60 overflow-auto rounded-xl border border-white/[0.06] bg-[#0a0a0d] p-3 font-mono text-[11px] leading-relaxed text-zinc-400">
            {bible.prettyJson}
          </pre>
        )}
      </footer>
    </article>
  )
}

function AssetConceptResultCard({
  concept,
  compact,
}: {
  concept: ParsedAssetConceptResult
  compact: boolean
}) {
  const [showRawJson, setShowRawJson] = useState(false)
  const [copied, setCopied] = useState(false)
  const Icon = ASSET_KIND_ICON[concept.kind]

  const copyMarkdown = async () => {
    try {
      await navigator.clipboard.writeText(concept.copyMarkdown)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1800)
    } catch {
      toast.error('复制失败，请手动选中复制')
    }
  }

  return (
    <article
      className={cn(
        'overflow-hidden rounded-2xl border border-white/[0.08] bg-[#121216] shadow-xs',
        compact && 'rounded-xl',
      )}
    >
      <header className={cn(
        'flex flex-wrap items-center justify-between gap-2 border-b border-white/[0.07] bg-white/[0.02]',
        compact ? 'px-3.5 py-2.5' : 'px-4 py-3',
      )}>
        <div className="flex min-w-0 flex-wrap items-center gap-2">
          <span
            aria-hidden="true"
            className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-indigo-400/25 bg-indigo-500/12 text-indigo-300"
          >
            <Icon size={14} />
          </span>
          <h3 className="truncate text-[13.5px] font-semibold tracking-tight text-zinc-100">
            {concept.displayName}
          </h3>
          <span className="inline-flex items-center rounded-md border border-white/[0.08] bg-white/[0.04] px-1.5 py-0.5 text-[10px] font-medium text-zinc-400">
            {concept.kindLabel}
          </span>
          {concept.roleLabel && (
            <span className="inline-flex items-center rounded-md border border-indigo-400/25 bg-indigo-500/12 px-2 py-0.5 text-[10px] font-medium text-indigo-200">
              {concept.roleLabel}
            </span>
          )}
          {concept.ageGroup && (
            <span className="inline-flex items-center rounded-md border border-white/[0.08] bg-white/[0.03] px-1.5 py-0.5 text-[10px] text-zinc-300">
              {concept.ageGroup}
            </span>
          )}
        </div>

        <button
          type="button"
          onClick={() => { void copyMarkdown() }}
          className="inline-flex h-7 cursor-pointer items-center gap-1 rounded-lg border border-white/[0.08] bg-white/[0.03] px-2 text-[11px] text-zinc-400 transition-colors hover:border-white/[0.16] hover:bg-white/[0.08] hover:text-zinc-100"
        >
          {copied ? <Check size={12} className="text-emerald-400" /> : <Copy size={12} />}
          <span>{copied ? '已复制' : '复制设定'}</span>
        </button>
      </header>

      <div className="divide-y divide-white/[0.06]">
        {concept.sections.map((section) => (
          <section key={section.key} className={cn('space-y-2', compact ? 'px-3.5 py-2.5' : 'px-4 py-3')}>
            <div className="flex items-center gap-1.5">
              <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-indigo-400/80" />
              <h4 className="text-[11px] font-semibold tracking-wide text-zinc-400">
                {section.label}
              </h4>
            </div>

            {section.subBlocks.length > 1 || (section.subBlocks.length === 1 && section.subBlocks[0].tag) ? (
              <div className="space-y-2">
                {section.subBlocks.map((block, index) => (
                  <div
                    key={`${section.key}-${block.tag || index}`}
                    className="space-y-1.5 rounded-xl border border-white/[0.06] bg-white/[0.02] px-3 py-2.5"
                  >
                    {block.tag && (
                      <span className="inline-flex items-center rounded-md border border-emerald-400/20 bg-emerald-500/10 px-2 py-0.5 text-[10.5px] font-medium text-emerald-200">
                        {block.tag}
                      </span>
                    )}
                    <p className="whitespace-pre-wrap break-words text-[12.5px] leading-[1.7] text-zinc-200">
                      {block.body}
                    </p>
                  </div>
                ))}
              </div>
            ) : (
              <p className="whitespace-pre-wrap break-words text-[12.5px] leading-[1.7] text-zinc-200">
                {section.raw}
              </p>
            )}
          </section>
        ))}
      </div>

      <footer className="border-t border-white/[0.06] bg-white/[0.01] px-4 py-2">
        <button
          type="button"
          aria-expanded={showRawJson}
          onClick={() => setShowRawJson((prev) => !prev)}
          className="inline-flex cursor-pointer items-center gap-1.5 text-[11px] text-zinc-500 transition-colors hover:text-zinc-300"
        >
          <Code2 size={12} aria-hidden="true" />
          <span>{showRawJson ? '收起原始 JSON' : '查看原始 JSON'}</span>
          {showRawJson ? <ChevronUp size={12} /> : <ChevronDown size={12} />}
        </button>
        {showRawJson && (
          <pre className="mt-2 max-h-60 overflow-auto rounded-xl border border-white/[0.06] bg-[#0a0a0d] p-3 font-mono text-[11px] leading-relaxed text-zinc-400">
            {concept.prettyJson}
          </pre>
        )}
      </footer>
    </article>
  )
}

function ModularResultCard({
  operationType,
  value,
  valueZh,
  compact,
}: {
  operationType?: string | null
  value: string
  valueZh?: string
  compact: boolean
}) {
  const hasZh = Boolean(valueZh?.trim())
  const [lang, setLang] = useState<'zh' | 'en'>(hasZh ? 'zh' : 'en')
  const [copied, setCopied] = useState(false)
  const displayRaw = hasZh && lang === 'zh' ? valueZh! : value
  const blocks = useMemo(() => parseModularTextBlocks(displayRaw), [displayRaw])
  const isStaging = operationType === CREATIVE_OPERATION.GENERATE_SHOT_STAGING
  const title = isStaging ? '导演演出方案' : '结构化提示词'
  const Icon = isStaging ? Film : Sparkles

  const copyText = async () => {
    try {
      await navigator.clipboard.writeText(displayRaw)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1800)
    } catch {
      toast.error('复制失败，请手动选中复制')
    }
  }

  return (
    <article className={cn('overflow-hidden rounded-2xl border border-white/[0.08] bg-[#121216]', compact && 'rounded-xl')}>
      <header className="flex flex-wrap items-center justify-between gap-2 border-b border-white/[0.07] bg-white/[0.02] px-4 py-2.5">
        <div className="flex items-center gap-2">
          <span
            aria-hidden="true"
            className="inline-flex h-6 w-6 items-center justify-center rounded-lg border border-indigo-400/20 bg-indigo-500/10 text-indigo-300"
          >
            <Icon size={13} />
          </span>
          <h3 className="text-xs font-semibold text-zinc-100">{title}</h3>
        </div>
        <div className="flex items-center gap-1.5">
          {hasZh && (
            <div className="inline-flex rounded-lg border border-white/[0.08] bg-[#0b0b0d] p-0.5 text-[10.5px]">
              <button
                type="button"
                onClick={() => setLang('zh')}
                className={cn(
                  'cursor-pointer rounded-md px-2 py-0.5 font-medium transition-colors',
                  lang === 'zh' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
                )}
              >
                中文
              </button>
              <button
                type="button"
                onClick={() => setLang('en')}
                className={cn(
                  'cursor-pointer rounded-md px-2 py-0.5 font-medium transition-colors',
                  lang === 'en' ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
                )}
              >
                EN
              </button>
            </div>
          )}
          <button
            type="button"
            onClick={() => { void copyText() }}
            className="inline-flex h-6 cursor-pointer items-center gap-1 rounded-lg border border-white/[0.08] bg-white/[0.03] px-2 text-[11px] text-zinc-400 transition-colors hover:bg-white/[0.08] hover:text-zinc-100"
          >
            {copied ? <Check size={11} className="text-emerald-400" /> : <Copy size={11} />}
            <span>{copied ? '已复制' : '复制'}</span>
          </button>
        </div>
      </header>

      {blocks ? (
        <div className="divide-y divide-white/[0.06]">
          {blocks.map((block, index) => (
            <div key={`${block.tag}-${index}`} className="space-y-1.5 px-4 py-2.5">
              <span className="inline-flex items-center rounded-md border border-white/[0.08] bg-white/[0.04] px-2 py-0.5 text-[10.5px] font-medium text-zinc-300">
                {block.tag}
              </span>
              <p className="whitespace-pre-wrap break-words text-[12.5px] leading-[1.7] text-zinc-200">
                {block.body}
              </p>
            </div>
          ))}
        </div>
      ) : (
        <div className="p-4">
          <ConversationMarkdown text={displayRaw} compact={compact} />
        </div>
      )}
    </article>
  )
}
