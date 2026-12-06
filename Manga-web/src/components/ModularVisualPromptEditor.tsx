import { useCallback, useId, useMemo, useState, type ReactNode } from 'react'
import { ChevronDown, FileText, LayoutGrid, SlidersHorizontal } from 'lucide-react'
import {
  PROMPT_LANGUAGE,
  type PromptDraftField,
  type PromptLanguage,
} from '@/api/promptDraftApi'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'
import PromptDraftControl, { type BilingualRenderBinding } from './PromptDraftControl'
import { isLikelyChinesePrompt, type BilingualPartialSyncContext } from './useBilingualPrompt'
import {
  applyTranslatedSections,
  findDirtySectionKeys,
  getVisualPromptSchema,
  parseModularPrompt,
  planPartialChineseSync,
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
  zhValue?: string | null
  limit: number
  accessToken: string
  projectId: number | string
  request: any
  field: PromptDraftField
  visualKind?: string | null
  visualId?: number | null
  disabled?: boolean
  readOnly?: boolean
  onChange: (value: string) => void
  onChangeChinese?: (value: string) => void
  onChangeBilingual?: (englishValue: string, chineseValue: string) => void
}

async function translateWithConcurrencyLimit(
  items: Array<{ key: string; zhText: string }>,
  translateSnippet: (zhText: string) => Promise<string | null>,
  maxConcurrent = 2,
): Promise<Record<string, string> | null> {
  const results: Record<string, string> = {}
  let failed = false
  let nextIndex = 0

  const worker = async () => {
    while (!failed && nextIndex < items.length) {
      const current = items[nextIndex++]
      const translated = await translateSnippet(current.zhText)
      if (translated === null) {
        failed = true
        return
      }
      results[current.key] = translated
    }
  }

  const workerCount = Math.min(maxConcurrent, items.length)
  await Promise.all(Array.from({ length: workerCount }, () => worker()))
  return failed ? null : results
}

/**
 * 方案 B 模块化视觉提示词编辑器：
 * - 底层仍保持单一文本协议（[English Tag] / 【中文模块】逐行存储），零数据库迁移、完整兼容历史纯文本；
 * - 前端拆分为“主体创意卡片（默认展开）”+“画风与拍摄规格（默认折叠）”，并支持与“完整原文”无缝互切；
 * - 中文视图下仅将改动的模块送去局部回译并拼回英文原稿，未改动模块与技术规格 100% 原样锁定。
 */
export default function ModularVisualPromptEditor({
  label,
  required,
  value,
  zhValue,
  limit,
  accessToken,
  projectId,
  request,
  field,
  visualKind,
  visualId,
  disabled = false,
  readOnly = false,
  onChange,
  onChangeChinese,
  onChangeBilingual,
}: ModularVisualPromptEditorProps) {
  const resolveSyncChineseToEnglish = useCallback(
    async ({
      sourceZh,
      baselineEn,
      baselineZh,
      translateSnippet,
    }: BilingualPartialSyncContext) => {
      // 历史数据若直接把中文存在英文列中，回退到全文中译英
      if (isLikelyChinesePrompt(baselineEn)) {
        return undefined
      }
      const plan = planPartialChineseSync(baselineEn, baselineZh, sourceZh, visualKind)
      if (!plan.canPartialSync) {
        return undefined
      }
      if (plan.dirtyKeys.length === 0) {
        return { nextEn: baselineEn.trim(), nextZh: sourceZh }
      }
      if (plan.toTranslate.length === 0) {
        const nextEn = applyTranslatedSections(plan.enParsed.values, plan.dirtyKeys, {}, visualKind)
        return { nextEn, nextZh: sourceZh }
      }
      const translatedByKey = await translateWithConcurrencyLimit(plan.toTranslate, translateSnippet, 2)
      if (!translatedByKey) {
        return null
      }
      const nextEn = applyTranslatedSections(plan.enParsed.values, plan.dirtyKeys, translatedByKey, visualKind)
      return { nextEn, nextZh: sourceZh }
    },
    [visualKind],
  )

  const dirtySummary = useCallback(
    ({ baselineZh, currentZh }: { baselineZh: string; currentZh: string }) => {
      if (isLikelyChinesePrompt(value)) {
        return '当前底稿为历史中文，同步将整段转换为纯英文原稿'
      }
      const enParsed = parseModularPrompt(value, visualKind)
      if (!enParsed.structured) {
        return null
      }
      const dirtyKeys = findDirtySectionKeys(baselineZh, currentZh, visualKind)
      if (!dirtyKeys.length) {
        return null
      }
      const schema = getVisualPromptSchema(visualKind)
      const labels = dirtyKeys
        .map((key) => schema.find((spec) => spec.key === key)?.zhTag)
        .filter((item): item is string => Boolean(item))
      if (!labels.length) {
        return null
      }
      const preview = labels.length <= 2
        ? labels.join('、')
        : `${labels.slice(0, 2).join('、')}等 ${labels.length} 项`
      return `已修改「${preview}」，同步时仅局部回译改动模块`
    },
    [value, visualKind],
  )

  return (
    <PromptDraftControl
      accessToken={accessToken}
      projectId={projectId}
      request={request}
      label={label}
      value={value}
      zhValue={zhValue}
      disabled={disabled}
      readOnly={readOnly}
      bilingual
      field={field}
      visualKind={visualKind}
      visualId={visualId}
      resolveSyncChineseToEnglish={resolveSyncChineseToEnglish}
      dirtySummary={dirtySummary}
      onApply={onChange}
      onApplyChinese={onChangeChinese}
      onApplyBilingual={onChangeBilingual}
    >
      {(trigger, feedback, binding, instructionBar) => (
        <ModularPromptBody
          label={label}
          required={required}
          limit={limit}
          visualKind={visualKind}
          disabled={disabled}
          readOnly={readOnly}
          trigger={trigger}
          feedback={feedback}
          binding={binding}
          instructionBar={instructionBar}
        />
      )}
    </PromptDraftControl>
  )
}

interface ModularPromptBodyProps {
  label: string
  required?: boolean
  limit: number
  visualKind?: string | null
  disabled: boolean
  readOnly: boolean
  trigger: ReactNode
  feedback: ReactNode
  binding: BilingualRenderBinding
  instructionBar: ReactNode
}

function ModularPromptBody({
  label,
  required,
  limit,
  visualKind,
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

  const schema = useMemo(() => getVisualPromptSchema(visualKind), [visualKind])
  const creativeSpecs = useMemo(() => schema.filter((spec) => spec.group === 'creative'), [schema])
  const specSpecs = useMemo(() => schema.filter((spec) => spec.group === 'spec'), [schema])

  const parsed = useMemo(
    () => parseModularPrompt(binding.value, visualKind),
    [binding.value, visualKind],
  )

  const effectiveMode: EditorMode = userMode === 'auto'
    ? (parsed.empty || parsed.structured ? 'modular' : 'raw')
    : userMode

  // 维护本地草稿键值，避免打字末尾输入空格时被 serialize trim 吞掉；外部值/语言变化时零闪烁同步
  const [editorState, setEditorState] = useState<{
    sourceValue: string
    sourceLang: PromptLanguage
    sourceKind: string | null | undefined
    values: Record<string, string>
    extras: ExtraPromptSection[]
  }>(() => ({
    sourceValue: binding.value,
    sourceLang: binding.displayLang,
    sourceKind: visualKind,
    values: parsed.values,
    extras: parsed.extras,
  }))

  if (
    editorState.sourceValue !== binding.value
    || editorState.sourceLang !== binding.displayLang
    || editorState.sourceKind !== visualKind
  ) {
    setEditorState({
      sourceValue: binding.value,
      sourceLang: binding.displayLang,
      sourceKind: visualKind,
      values: parsed.values,
      extras: parsed.extras,
    })
  }

  const dirtyKeySet = useMemo(() => {
    if (binding.displayLang !== PROMPT_LANGUAGE.ZH || !binding.chineseDirty) {
      return new Set<string>()
    }
    return new Set(findDirtySectionKeys(binding.baselineZh, binding.value, visualKind))
  }, [binding.displayLang, binding.chineseDirty, binding.baselineZh, binding.value, visualKind])

  const updateSectionValue = (key: string, nextText: string) => {
    const nextValues = { ...editorState.values, [key]: nextText }
    const serialized = serializeModularPrompt(nextValues, visualKind, binding.displayLang, editorState.extras)
    setEditorState({
      sourceValue: serialized,
      sourceLang: binding.displayLang,
      sourceKind: visualKind,
      values: nextValues,
      extras: editorState.extras,
    })
    if (serialized !== binding.value) {
      binding.onChange(serialized)
    }
  }

  const updateExtraValue = (index: number, nextText: string) => {
    const nextExtras = editorState.extras.map((item, idx) => (idx === index ? { ...item, value: nextText } : item))
    const serialized = serializeModularPrompt(editorState.values, visualKind, binding.displayLang, nextExtras)
    setEditorState({
      sourceValue: serialized,
      sourceLang: binding.displayLang,
      sourceKind: visualKind,
      values: editorState.values,
      extras: nextExtras,
    })
    if (serialized !== binding.value) {
      binding.onChange(serialized)
    }
  }

  const filledSpecCount = specSpecs.filter((spec) => Boolean((editorState.values[spec.key] ?? '').trim())).length
  const dirtySpecCount = specSpecs.filter((spec) => dirtyKeySet.has(spec.key)).length
  const overLimit = binding.value.length > limit
  const nearLimit = !overLimit && binding.value.length >= Math.floor(limit * 0.9)
  const isLegacyUnstructured = !parsed.empty && !parsed.structured

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap items-center gap-2">
        {readOnly ? (
          <span className="text-[11px] font-medium text-zinc-400">{label}</span>
        ) : (
          <label
            htmlFor={effectiveMode === 'raw' ? rawInputId : undefined}
            className="text-xs font-medium text-zinc-300"
          >
            {label}
            {required && <span aria-hidden="true" className="text-red-400"> *</span>}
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
              disabled={disabled || binding.translating}
              value={binding.value}
              onChange={(event) => binding.onChange(event.target.value)}
              placeholder={
                binding.displayLang === PROMPT_LANGUAGE.ZH
                  ? '每行以【模块名】开头，或直接编写完整中文提示词；点击“同步回英文”生成生图原稿。'
                  : 'Use [Section] tags per line for modular editing, or click AI Generate above.'
              }
              className="leading-relaxed"
            />
            {parsed.structured && (
              <p className="text-[11px] text-zinc-500">
                每行以 [模块名] / 【模块名】 开头；提交生图时后端会自动剥离标签并保持模块顺序。
              </p>
            )}
          </div>
        )
      ) : isLegacyUnstructured ? (
        <div className="space-y-2.5 rounded-xl border border-white/[0.1] bg-[#141418] p-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="space-y-0.5">
              <p className="text-xs font-medium text-zinc-200">当前提示词为旧版整段文本，尚未按模块划分</p>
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
                  dirty={dirtyKeySet.has(spec.key)}
                  disabled={disabled || binding.translating}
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
                      disabled={disabled || binding.translating}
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
                  {dirtySpecCount > 0 && (
                    <span className="rounded bg-amber-500/15 px-1.5 py-0.5 text-[10px] font-medium text-amber-300">
                      已改 {dirtySpecCount}
                    </span>
                  )}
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
                        dirty={dirtyKeySet.has(spec.key)}
                        disabled={disabled || binding.translating}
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
  dirty: boolean
  disabled: boolean
  readOnly: boolean
  onChange: (nextText: string) => void
}

function SectionCard({ spec, value, dirty, disabled, readOnly, onChange }: SectionCardProps) {
  const fieldId = useId()

  return (
    <div
      className={cn(
        'rounded-xl border px-2.5 py-2 transition-colors',
        dirty
          ? 'border-amber-400/35 bg-amber-500/[0.04]'
          : 'border-white/[0.08] bg-[#141418]/90 focus-within:border-white/[0.2]',
      )}
    >
      <div className="mb-1.5 flex items-center justify-between gap-2 px-0.5">
        {readOnly ? (
          <div className="flex min-w-0 items-baseline gap-1.5">
            <span className="text-[11px] font-medium text-zinc-200">{spec.zhTag}</span>
            <span className="truncate text-[10px] text-zinc-500">{spec.enTag}</span>
          </div>
        ) : (
          <label htmlFor={fieldId} className="flex min-w-0 cursor-pointer items-baseline gap-1.5">
            <span className="text-[11px] font-medium text-zinc-200">{spec.zhTag}</span>
            <span className="truncate text-[10px] text-zinc-500">{spec.enTag}</span>
          </label>
        )}
        {dirty && (
          <span className="shrink-0 rounded bg-amber-500/15 px-1.5 py-0.5 text-[10px] font-medium text-amber-300">
            已改
          </span>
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
