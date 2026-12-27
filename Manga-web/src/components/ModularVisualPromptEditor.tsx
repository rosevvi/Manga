import { useId, useMemo, useState, type ReactNode } from 'react'
import { ChevronDown, FileText, LayoutGrid, SlidersHorizontal } from 'lucide-react'
import {
  PROMPT_DRAFT_FIELD,
  type PromptDraftField,
} from '@/api/promptDraftApi'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'
import { useImagePrompt, useStudioStyle } from './useImagePrompt'
import type { PendingPromptDraftMeta } from './pendingPromptDraftStore'
import PromptDraftControl, { type PromptRenderBinding } from './PromptDraftControl'
import {
  getVisualPromptSchema,
  parseModularPrompt,
  serializeModularPrompt,
  type ExtraPromptSection,
  type VisualPromptSectionSpec,
} from './visualPromptSections'

type EditorMode = 'modular' | 'raw'
type UserModeChoice = 'auto' | EditorMode

export interface ModularVisualPromptEditorProps {
  label: string
  required?: boolean
  value: string
  limit: number
  accessToken: string
  projectId: number | string
  request: any
  field: PromptDraftField
  visualKind?: string | null
  visualId?: number | null
  resumeKey?: string | null
  pendingMeta?: PendingPromptDraftMeta
  disabled?: boolean
  readOnly?: boolean
  onChange: (value: string) => void
}

export default function ModularVisualPromptEditor({
  label,
  required,
  value,
  limit,
  accessToken,
  projectId,
  request,
  field,
  visualKind,
  visualId,
  resumeKey,
  pendingMeta,
  disabled = false,
  readOnly = false,
  onChange,
}: ModularVisualPromptEditorProps) {
  const image = field === PROMPT_DRAFT_FIELD.IMAGE_PROMPT && !readOnly
  const art = useStudioStyle(accessToken, projectId, image)
  const editor = useImagePrompt(visualKind ?? '', image ? art?.style : null, value, onChange, disabled)
  const schemaKey = visualKind ?? 'FRONT'
  return (
    <PromptDraftControl
      accessToken={accessToken}
      projectId={projectId}
      request={request}
      label={label}
      value={value}
      disabled={disabled}
      readOnly={readOnly}
      field={field}
      visualKind={visualKind}
      visualId={visualId}
      resumeKey={resumeKey}
      pendingMeta={pendingMeta}
      adaptDraft={editor.adaptDraft}
      onApply={onChange}
    >
      {(trigger, feedback, binding, instructionBar) => (
        <ModularPromptBody
          label={label}
          required={required}
          limit={limit - editor.prefixLength}
          schemaKey={schemaKey}
          disabled={disabled}
          readOnly={readOnly}
          trigger={trigger}
          feedback={feedback}
          binding={image ? editor : binding}
          instructionBar={<>{instructionBar}{editor.control}</>}
        />
      )}
    </PromptDraftControl>
  )
}

interface ModularPromptBodyProps {
  label: string
  required?: boolean
  limit: number
  schemaKey: string
  disabled: boolean
  readOnly: boolean
  trigger: ReactNode
  feedback: ReactNode
  binding: PromptRenderBinding
  instructionBar: ReactNode
}

function ModularPromptBody({
  label,
  required,
  limit,
  schemaKey,
  disabled,
  readOnly,
  trigger,
  feedback,
  binding,
  instructionBar,
}: ModularPromptBodyProps) {
  const rawInputId = useId()
  const [userMode, setUserMode] = useState<UserModeChoice>('auto')
  const [specsOpen, setSpecsOpen] = useState(false)

  const schema = useMemo(() => getVisualPromptSchema(schemaKey), [schemaKey])
  const creativeSpecs = useMemo(() => schema.filter((spec) => spec.group === 'creative'), [schema])

  const parsed = useMemo(
    () => parseModularPrompt(binding.value, schemaKey),
    [binding.value, schemaKey],
  )

  const specSpecs = schema.filter((spec) => spec.group === 'spec')
  if (parsed.values.projectStyle) {
    specSpecs.unshift({ key: 'projectStyle', zhTag: '统一画风', placeholder: '本图画风', group: 'spec', rows: 3 })
  }

  const effectiveMode: EditorMode = userMode === 'auto'
    ? (parsed.empty || parsed.structured ? 'modular' : 'raw')
    : userMode

  // 维护本地草稿键值，避免打字末尾输入空格时被 serialize trim 吞掉；外部值/语言变化时零闪烁同步
  const [editorState, setEditorState] = useState<{
    sourceValue: string
    sourceKind: string
    values: Record<string, string>
    extras: ExtraPromptSection[]
  }>(() => ({
    sourceValue: binding.value,
    sourceKind: schemaKey,
    values: parsed.values,
    extras: parsed.extras,
  }))

  if (
    editorState.sourceValue !== binding.value
    || editorState.sourceKind !== schemaKey
  ) {
    setEditorState({
      sourceValue: binding.value,
      sourceKind: schemaKey,
      values: parsed.values,
      extras: parsed.extras,
    })
  }

  const updateSectionValue = (key: string, nextText: string) => {
    const nextValues = { ...editorState.values, [key]: nextText }
    const serialized = serializeModularPrompt(nextValues, schemaKey, editorState.extras)
    setEditorState({
      sourceValue: serialized,
      sourceKind: schemaKey,
      values: nextValues,
      extras: editorState.extras,
    })
    if (serialized !== binding.value) {
      binding.onChange(serialized)
    }
  }

  const updateExtraValue = (index: number, nextText: string) => {
    const nextExtras = editorState.extras.map((item, idx) => (idx === index ? { ...item, value: nextText } : item))
    const serialized = serializeModularPrompt(editorState.values, schemaKey, nextExtras)
    setEditorState({
      sourceValue: serialized,
      sourceKind: schemaKey,
      values: editorState.values,
      extras: nextExtras,
    })
    if (serialized !== binding.value) {
      binding.onChange(serialized)
    }
  }

  const filledSpecCount = specSpecs.filter((spec) => Boolean((editorState.values[spec.key] ?? '').trim())).length
  const overLimit = binding.value.length > limit
  const nearLimit = !overLimit && binding.value.length >= Math.floor(limit * 0.9)
  const isLegacyUnstructured = !parsed.empty && !parsed.structured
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
        {trigger}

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
              onClick={() => setUserMode('raw')}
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
              {binding.value.length} / {limit}
            </small>
          )}
        </div>
      </div>

      {instructionBar}

      {feedback}

      {effectiveMode === 'raw' ? (
        readOnly ? (
          <p className="whitespace-pre-wrap rounded-lg border border-white/[0.06] bg-white/[0.02] px-3 py-2 text-xs leading-relaxed text-zinc-300">
            {binding.value || '—'}
          </p>
        ) : (
          <div className="space-y-1">
              <Textarea
                id={rawInputId}
                rows={10}
                maxLength={limit}
                disabled={disabled}
                value={binding.value}
                onChange={(event) => binding.onChange(event.target.value)}
                placeholder="每行以【模块名】开头，或直接编写完整中文提示词。"
                className="leading-relaxed"
              />
            {parsed.structured && (
              <p className="text-[11px] text-zinc-500">
                每行以【模块名】开头，可随时切回分模块编辑。
              </p>
            )}
          </div>
        )
      ) : isLegacyUnstructured ? (
        <div className="space-y-2.5 rounded-xl border border-white/[0.1] bg-[#141418] p-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="space-y-0.5">
              <p className="text-xs font-medium text-zinc-200">当前提示词尚未按模块划分</p>
              <p className="text-[11px] text-zinc-400">
                可点击上方 AI 生成按钮重构为分模块结构，或切回「完整原文」直接编辑。
              </p>
            </div>
            <button
              type="button"
              onClick={() => setUserMode('raw')}
              className="cursor-pointer rounded-md border border-white/[0.14] bg-white/[0.06] px-2.5 py-1 text-[11px] font-medium text-zinc-100 transition-colors hover:bg-white/[0.12]"
            >
              切回完整原文
            </button>
          </div>
          <p className="max-h-32 overflow-y-auto whitespace-pre-wrap rounded-lg border border-white/[0.06] bg-[#0e0e11] px-2.5 py-2 text-xs leading-relaxed text-zinc-400">
            {binding.value}
          </p>
        </div>
      ) : (
        <div className="space-y-2">
          <div className="space-y-2">
            {creativeSpecs.map((spec) => {
              const sectionValue = editorState.values[spec.key] ?? ''
              if (readOnly && !sectionValue.trim()) return null
              return (
                <SectionCard
                  key={spec.key}
                  spec={spec}
                  value={sectionValue}
                  disabled={disabled}
                  readOnly={readOnly}
                  onChange={(nextText) => updateSectionValue(spec.key, nextText)}
                />
              )
            })}
            {readOnly && creativeSpecs.every((spec) => !(editorState.values[spec.key] ?? '').trim()) && (
              <p className="rounded-lg border border-white/[0.06] bg-white/[0.02] px-3 py-2 text-xs text-zinc-500">
                —
              </p>
            )}
          </div>

          {editorState.extras.length > 0 && (
            <div className="space-y-2">
              {editorState.extras.map((extra, index) => (
                <div
                  key={`${extra.label}-${index}`}
                  className="rounded-xl border border-white/[0.08] bg-[#141418]/90 px-2.5 py-2"
                >
                  <div className="mb-1.5 flex items-center justify-between gap-2 px-0.5">
                    <span className="text-[11px] font-medium text-zinc-200">{extra.label}</span>
                    <span className="rounded bg-white/[0.06] px-1.5 py-0.5 text-[10px] text-zinc-400">自定义</span>
                  </div>
                  {readOnly ? (
                    <p className="whitespace-pre-wrap px-0.5 text-xs leading-relaxed text-zinc-300">
                      {extra.value || '—'}
                    </p>
                  ) : (
                    <Textarea
                      rows={2}
                      disabled={disabled}
                      value={extra.value}
                      onChange={(event) => updateExtraValue(index, event.target.value)}
                      className="min-h-[48px] resize-y border-white/[0.06] bg-[#0e0e11] px-2.5 py-1.5 text-[12.5px] leading-relaxed"
                    />
                  )}
                </div>
              ))}
            </div>
          )}

          {specSpecs.length > 0 && (
            <div className="overflow-hidden rounded-xl border border-white/[0.08] bg-[#131317]">
              <button
                type="button"
                aria-expanded={specsOpen}
                onClick={() => setSpecsOpen((open) => !open)}
                className="flex w-full cursor-pointer items-center justify-between gap-2 px-3 py-2 text-left transition-colors hover:bg-white/[0.03]"
              >
                <span className="flex min-w-0 items-center gap-2">
                  <SlidersHorizontal className="h-3.5 w-3.5 shrink-0 text-zinc-400" aria-hidden="true" />
                  <span className="text-xs font-medium text-zinc-200">画风与拍摄规格</span>
                  <span className="truncate text-[11px] text-zinc-500">
                    {specSpecs.map((spec) => spec.zhTag).join(' · ')}
                  </span>
                </span>
                <span className="flex shrink-0 items-center gap-1.5">
                  <span className="rounded bg-white/[0.06] px-1.5 py-0.5 text-[10px] tabular-nums text-zinc-400">
                    {filledSpecCount}/{specSpecs.length}
                  </span>
                  <ChevronDown
                    className={cn(
                      'h-3.5 w-3.5 text-zinc-400 transition-transform duration-150',
                      specsOpen && 'rotate-180',
                    )}
                    aria-hidden="true"
                  />
                </span>
              </button>

              {specsOpen && (
                <div className="space-y-2 border-t border-white/[0.07] bg-[#111115] p-2.5">
                  {specSpecs.map((spec) => {
                    const sectionValue = editorState.values[spec.key] ?? ''
                    if (readOnly && !sectionValue.trim()) return null
                    return (
                      <SectionCard
                        key={spec.key}
                        spec={spec}
                        value={sectionValue}
                        disabled={disabled}
                        readOnly={readOnly}
                        onChange={(nextText) => updateSectionValue(spec.key, nextText)}
                      />
                    )
                  })}
                  {readOnly && filledSpecCount === 0 && (
                    <p className="px-1 py-1 text-xs text-zinc-500">暂无拍摄规格描述</p>
                  )}
                </div>
              )}
            </div>
          )}

          {!readOnly && overLimit && (
            <p role="alert" className="text-[11px] text-red-400">
              当前提示词总长度（{binding.value.length}）已超过上限 {limit} 字，请适当精简后再保存。
            </p>
          )}
        </div>
      )}

    </div>
  )
}

interface SectionCardProps {
  spec: VisualPromptSectionSpec
  value: string
  disabled: boolean
  readOnly: boolean
  onChange: (nextText: string) => void
}

function SectionCard({
  spec,
  value,
  disabled,
  readOnly,
  onChange,
}: SectionCardProps) {
  const fieldId = useId()

  return (
    <div className="rounded-xl border border-white/[0.08] bg-[#141418]/90 px-2.5 py-2 transition-colors focus-within:border-white/[0.2]">
      <div className="mb-1.5 flex items-center justify-between gap-2 px-0.5">
        {readOnly ? (
          <div className="flex min-w-0 items-baseline gap-1.5">
            <span className="text-[11px] font-medium text-zinc-200">{spec.zhTag}</span>
          </div>
        ) : (
          <label htmlFor={fieldId} className="flex min-w-0 cursor-pointer items-baseline gap-1.5">
            <span className="text-[11px] font-medium text-zinc-200">{spec.zhTag}</span>
          </label>
        )}
      </div>

      {readOnly ? (
        <p className="whitespace-pre-wrap px-0.5 text-xs leading-relaxed text-zinc-300">
          {value || '—'}
        </p>
      ) : (
        <Textarea
          id={fieldId}
          rows={spec.rows}
          disabled={disabled}
          value={value}
          placeholder={spec.placeholder}
          onChange={(event) => onChange(event.target.value)}
          className="min-h-[48px] resize-y border-white/[0.06] bg-[#0e0e11] px-2.5 py-1.5 text-[12.5px] leading-relaxed"
        />
      )}
    </div>
  )
}
