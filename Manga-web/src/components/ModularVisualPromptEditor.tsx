import { useId, useState } from 'react'
import { FileText, LayoutGrid, Plus, Trash2 } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'
import { useImagePrompt } from './useImagePrompt'
import { parseModularPrompt, serializeModularPrompt, type PromptSection } from './visualPromptSections'

type EditorMode = 'modular' | 'raw'

export interface ModularVisualPromptEditorProps {
  label: string
  required?: boolean
  value: string
  referenceText?: string
  limit: number
  style?: string
  visualKind?: string | null
  disabled?: boolean
  readOnly?: boolean
  onChange: (value: string) => void
}

export default function ModularVisualPromptEditor({
  label,
  required,
  value,
  referenceText = '',
  limit,
  style,
  visualKind,
  disabled = false,
  readOnly = false,
  onChange,
}: ModularVisualPromptEditorProps) {
  const binding = useImagePrompt(visualKind ?? '', readOnly ? null : style, value, onChange, disabled)
  const rawInputId = useId()
  const [effectiveMode, setUserMode] = useState<EditorMode>('raw')
  const [draft, setDraft] = useState<{ text: string, sections: PromptSection[] }>()
  const sections = draft?.text === binding.value ? draft.sections : parseModularPrompt(binding.value)

  function update(next: PromptSection[]) {
    const text = serializeModularPrompt(next)
    setDraft({ text, sections: next })
    if (text !== binding.value) binding.onChange(text)
  }

  function change(index: number, patch: Partial<PromptSection>) {
    update(sections.map((section, i) => i === index ? { ...section, ...patch } : section))
  }

  function remove(index: number) {
    const next = sections.filter((_, i) => i !== index)
    if (!index && next.length) next[0] = { ...next[0], separator: '' }
    update(next)
  }

  const reserved = referenceText ? referenceText.length + 1 : 0
  const length = value.length + (value.trim() ? reserved : 0)
  const overLimit = length > limit
  const nearLimit = !overLimit && length >= Math.floor(limit * 0.9)
  return (
    <div className="space-y-2">
      <div className="flex flex-wrap items-center gap-2">
        {readOnly ? (
          <span className="inline-flex items-center gap-1.5 text-xs font-medium text-zinc-400">
            <span>{label}</span>
          </span>
        ) : (
          <label
            htmlFor={effectiveMode === 'raw' ? rawInputId : undefined}
            className="inline-flex items-center gap-1.5 text-xs font-medium text-zinc-300"
          >
            <span>
              {label}
              {required && <span aria-hidden="true" className="text-red-400"> *</span>}
            </span>
          </label>
        )}

        <div className="ml-auto flex items-center gap-2">
          <div
            role="group"
            aria-label={`${label}编辑视图切换`}
            className="inline-flex h-6 items-center rounded-md border border-white/[0.1] bg-[#141418] p-0.5 text-[10px] font-medium"
          >
            <button
              type="button"
              aria-pressed={effectiveMode === 'modular'}
              onClick={() => setUserMode('modular')}
              className={cn(
                'inline-flex h-full cursor-pointer items-center gap-1 rounded px-1.5 transition-colors',
                effectiveMode === 'modular'
                  ? 'bg-white/[0.14] text-white'
                  : 'text-zinc-400 hover:text-zinc-200',
              )}
            >
              <LayoutGrid className="h-2.5 w-2.5" aria-hidden="true" />
              <span>分模块</span>
            </button>
            <button
              type="button"
              aria-pressed={effectiveMode === 'raw'}
              onClick={() => { setDraft(undefined); setUserMode('raw') }}
              className={cn(
                'inline-flex h-full cursor-pointer items-center gap-1 rounded px-1.5 transition-colors',
                effectiveMode === 'raw'
                  ? 'bg-white/[0.14] text-white'
                  : 'text-zinc-400 hover:text-zinc-200',
              )}
            >
              <FileText className="h-2.5 w-2.5" aria-hidden="true" />
              <span>完整原文</span>
            </button>
          </div>

          {!readOnly && (
            <small
              className={cn(
                'text-[11px] tabular-nums',
                overLimit ? 'font-medium text-red-400' : nearLimit ? 'text-amber-400' : 'text-zinc-500',
              )}
            >
              {length} / {limit}
            </small>
          )}
        </div>
      </div>

      {binding.control}


      {effectiveMode === 'raw' ? (
        readOnly ? (
          <p className="whitespace-pre-wrap rounded-lg border border-white/[0.06] bg-white/[0.02] px-3 py-2 text-xs leading-relaxed text-zinc-300">
            {binding.value || '—'}
          </p>
        ) : (
          <Textarea
            id={rawInputId}
            rows={10}
            maxLength={Math.max(0, limit - binding.prefixLength - reserved)}
            disabled={disabled}
            value={binding.value}
            onChange={event => binding.onChange(event.target.value)}
            placeholder="直接输入提示词，用【模块名】分段。"
            className="leading-relaxed"
          />
        )
      ) : (
        <div className="space-y-2">
          {sections.map(({ title, value: body }, index) => (
            <div key={index} className="space-y-1 rounded-xl border border-white/[0.08] bg-white/[0.02] p-2">
              {readOnly ? (
                <>
                  <p className="text-xs font-medium text-zinc-200">{title || '正文'}</p>
                  <p className="whitespace-pre-wrap break-words text-xs leading-relaxed text-zinc-400">{body}</p>
                </>
              ) : (
                <>
                  <div className="flex items-center gap-2">
                    <Input
                      aria-label={'模块名称 ' + (index + 1)}
                      className="h-7 border-transparent bg-transparent px-1 text-xs font-medium hover:border-white/10"
                      placeholder={index === 0 && body ? '正文' : '模块名称'}
                      disabled={disabled}
                      value={title}
                      onChange={event => change(index, { title: event.target.value.replace(/[【】]/g, '') })}
                    />
                    <Button size="icon" variant="ghost" className="size-7 shrink-0 hover:text-red-300"
                      aria-label={'删除模块 ' + (title || '正文')} disabled={disabled} onClick={() => remove(index)}>
                      <Trash2 size={13} />
                    </Button>
                  </div>
                  <Textarea
                    aria-label={title || '正文'}
                    className="min-h-12 text-xs leading-relaxed"
                    rows={Math.min(8, Math.max(2, Math.ceil(body.length / 36)))}
                    value={body}
                    disabled={disabled}
                    onChange={event => change(index, { value: event.target.value })}
                  />
                </>
              )}
            </div>
          ))}
          {!readOnly && (
            <Button variant="outline" size="sm" className="w-full border-dashed" disabled={disabled}
              onClick={() => update([...sections, { separator: binding.value ? '\n' : '', title: '', value: '' }])}>
              <Plus size={13} /> 添加模块
            </Button>
          )}
        </div>
      )}
      {referenceText && (
        <div role="group" aria-label="参考图用途" className="space-y-1 rounded-lg border border-white/[0.08] bg-white/[0.02] px-3 py-2 text-xs leading-5 text-zinc-400">
          {referenceText.split(/(?=@图片\d+)/).map((line, index) => (
            <p key={index} className={cn(!index && 'font-medium text-zinc-200')}>{line}</p>
          ))}
        </div>
      )}
    </div>
  )
}
