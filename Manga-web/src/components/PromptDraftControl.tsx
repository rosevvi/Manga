import { useEffect, useId, useLayoutEffect, useRef, useState, type MouseEvent, type ReactNode } from 'react'
import { Languages, LoaderCircle, RefreshCw, Sparkles, Tag, X } from 'lucide-react'
import {
  generatePromptDraft,
  pollPromptDraft,
  PROMPT_DRAFT_FIELD,
  PROMPT_LANGUAGE,
  PROMPT_USER_INSTRUCTION_MAX_LENGTH,
  type PromptDraftField,
  type PromptLanguage,
} from '@/api/promptDraftApi'
import { Button } from '@/components/ui/button'
import { getErrorMessage, getErrorStatus } from '@/lib/errors'
import { cn } from '@/lib/utils'
import { MentionInput } from './MentionTextarea'
import type { VideoMentionOption } from './videoPromptHelpers'
import {
  buildPromptDraftResumeKey,
  clearPendingPromptDraft,
  getPendingPromptDraft,
  savePendingPromptDraft,
  updatePendingPromptDraftStatus,
  type PendingPromptDraftMeta,
} from './pendingPromptDraftStore'
import {
  buildPromptDraftPayload,
  resolvePromptInstructionMode,
  resolvePromptInstructionPlaceholder,
  type PromptInstructionMode,
} from './promptDraftInstruction'
import { useBilingualPrompt, type UseBilingualPromptOptions } from './useBilingualPrompt'

const DRAFT_FAILED_MESSAGE = '生成失败，请重试。'

export interface BilingualDisplayState {
  lang: PromptLanguage
  value: string
  translating: boolean
}

export interface BilingualRenderBinding {
  value: string
  onChange: (nextValue: string) => void
  displayLang: PromptLanguage
  translating: boolean
  chineseDirty: boolean
  baselineZh: string
}

interface PromptDraftControlProps {
  accessToken: string
  projectId: number | string
  request: any
  label: string
  value: string
  /** 表内或表单已保存的配套中文译文，传入后切中文零请求秒开。 */
  zhValue?: string | null
  disabled?: boolean
  readOnly?: boolean
  /** 在只读查看态下仍允许发起 AI 提示词生成与建议替换（例如分镜非编辑态直接生成并保存）。 */
  allowDraftInReadOnly?: boolean
  unavailableReason?: string
  /** 开启方案 A 双语提示词切换：默认展示纯英文原稿，可一键切中文查阅/编辑并同步回英文。 */
  bilingual?: boolean
  /** 显式提示词字段名（用于翻译接口；未传时尝试从 request.field 自动读取）。 */
  field?: PromptDraftField
  /** 资产图片视觉类型（用于翻译时保留白底/正交/空镜等专业锚点）。 */
  visualKind?: string | null
  /** 已保存资产图片项主键（用于首次翻译后后端自动回填表字段）。 */
  visualId?: number | null
  /** 已保存分镜镜头主键（用于首次翻译后后端自动回填表字段）。 */
  shotId?: number | null
  /** 可选自定义“中文同步回英文”策略（如分模块提示词的局部回译）。 */
  resolveSyncChineseToEnglish?: UseBilingualPromptOptions['resolveSyncChineseToEnglish']
  /** 可选自定义中文脏状态说明文案。 */
  dirtySummary?: (context: { baselineZh: string; currentZh: string }) => string | null
  /** 可选显式续接键（未传时自动根据项目、字段与资产/镜头标识推导）。 */
  resumeKey?: string | null
  /** 可选待续接提示词草稿的展示元信息（用于在页面卡片展示生成中占位）。 */
  pendingMeta?: PendingPromptDraftMeta
  /** AI 引导关键词输入框展示策略：inline 默认常驻窄单行，collapsible 折叠按需展开，off 隐藏。 */
  instructionMode?: PromptInstructionMode
  /** 自定义 AI 引导关键词输入框占位文案。 */
  instructionPlaceholder?: string
  /** 可选视频参考素材 @ 联想候选项（用于 AI 引导关键词输入框）。 */
  mentionOptions?: VideoMentionOption[]
  /** 选中 @ 联想候选项后的回调（可自动关联章节资产到参考图并返回对应 @ 标记）。 */
  onSelectMention?: (option: VideoMentionOption, lang: PromptLanguage) => string | null
  onApply: (candidate: string) => void
  onApplyChinese?: (chineseValue: string) => void
  onApplyBilingual?: (englishValue: string, chineseValue: string) => void
  /** 当前展示语言与提示词文本变化回调（用于提交生成时按界面所选语言直接发送）。 */
  onDisplayStateChange?: (state: BilingualDisplayState) => void
  /** 只读态下点击“替换并保存”时触发，返回 false 或抛错时不清除建议卡片。 */
  onApplyAndSave?: (englishValue: string, chineseValue: string | null) => Promise<boolean | void> | boolean | void
  children: (
    trigger: ReactNode,
    feedback: ReactNode,
    binding: BilingualRenderBinding,
    instructionBar: ReactNode,
  ) => ReactNode
}

/** 独立字段 AI 提示词草稿与双语持久化（方案 A）切换控件，保留生成期间用户的手动输入。 */
export default function PromptDraftControl({
  accessToken,
  projectId,
  request,
  label,
  value,
  zhValue,
  disabled = false,
  readOnly = false,
  allowDraftInReadOnly = false,
  unavailableReason,
  bilingual = false,
  field,
  visualKind,
  visualId,
  shotId,
  resolveSyncChineseToEnglish,
  dirtySummary,
  resumeKey,
  pendingMeta,
  instructionMode,
  instructionPlaceholder,
  mentionOptions,
  onSelectMention,
  onApply,
  onApplyChinese,
  onApplyBilingual,
  onDisplayStateChange,
  onApplyAndSave,
  children,
}: PromptDraftControlProps) {
  const activeRequest = useRef<AbortController | null>(null)
  const instructionInputRef = useRef<HTMLInputElement | null>(null)
  const [busy, setBusy] = useState(false)
  const [resuming, setResuming] = useState(false)
  const [applyingAndSaving, setApplyingAndSaving] = useState(false)
  const [candidate, setCandidate] = useState<{ value: string; valueZh: string | null; runId?: string } | null>(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [userInstruction, setUserInstruction] = useState('')
  const [instructionExpanded, setInstructionExpanded] = useState(false)
  const resultId = useId()

  const resolvedField: PromptDraftField | undefined = field ?? request?.field
  const resolvedVisualKind: string | null | undefined = visualKind ?? request?.image?.visualKind
  const resolvedVisualId: number | null | undefined = visualId ?? request?.visualId
  const resolvedShotId: number | null | undefined = shotId ?? request?.shotId
  const resolvedResumeKey = resumeKey !== undefined
    ? resumeKey
    : buildPromptDraftResumeKey({
        projectId,
        field: resolvedField,
        visualId: resolvedVisualId,
        shotId: resolvedShotId,
        request,
      })
  const isVideoPromptField = resolvedField === PROMPT_DRAFT_FIELD.VIDEO_PROMPT
  const bilingualEnabled = Boolean(bilingual && resolvedField)

  const bilingualState = useBilingualPrompt({
    enabled: bilingualEnabled,
    accessToken,
    projectId,
    field: resolvedField,
    value,
    zhValue,
    visualKind: resolvedVisualKind,
    visualId: resolvedVisualId,
    shotId: resolvedShotId,
    disabled,
    readOnly,
    onApplyEnglish: onApply,
    onApplyChinese,
    onApplyBilingual,
    resolveSyncChineseToEnglish,
  })

  const onDisplayStateChangeRef = useRef(onDisplayStateChange)
  onDisplayStateChangeRef.current = onDisplayStateChange

  useEffect(() => {
    if (!bilingualEnabled) return
    onDisplayStateChangeRef.current?.({
      lang: bilingualState.displayLang,
      value: bilingualState.displayValue,
      translating: bilingualState.translating,
    })
  }, [bilingualEnabled, bilingualState.displayLang, bilingualState.displayValue, bilingualState.translating])

  const applyDraftPair = (englishValue: string, chineseValue: string | null) => {
    const normalizedZh = (chineseValue ?? '').trim()
    bilingualState.applyGeneratedPair(englishValue, normalizedZh)
    if (onApplyBilingual) {
      onApplyBilingual(englishValue, normalizedZh)
    } else {
      onApply(englishValue)
      if (bilingualEnabled) onApplyChinese?.(normalizedZh)
    }
  }

  const actionLabel = `AI 生成${label}`
  const hasRequest = Boolean(request)
  const draftEnabled = (!readOnly || allowDraftInReadOnly) && hasRequest
  const unavailable = disabled || applyingAndSaving || Boolean(unavailableReason)
  const resolvedInstructionMode = resolvePromptInstructionMode(resolvedField, instructionMode)
  const resolvedPlaceholder = resolvePromptInstructionPlaceholder(
    resolvedField,
    resolvedVisualKind,
    instructionPlaceholder,
  )
  const trimmedInstruction = userInstruction.trim()
  const effectiveRequest = request ? buildPromptDraftPayload(request, userInstruction) : null
  const requestSnapshot = effectiveRequest ? JSON.stringify(effectiveRequest) : ''
  const latest = useRef({ value, requestSnapshot, unavailable, readOnly, applyDraftPair, label, resolvedResumeKey })
  latest.current = { value, requestSnapshot, unavailable, readOnly, applyDraftPair, label, resolvedResumeKey }

  const previousScopeRef = useRef(resolvedResumeKey)
  useEffect(() => {
    if (previousScopeRef.current !== resolvedResumeKey) {
      previousScopeRef.current = resolvedResumeKey
      setUserInstruction('')
      setInstructionExpanded(false)
    }
  }, [resolvedResumeKey])

  useLayoutEffect(() => () => { activeRequest.current?.abort() }, [])

  // 重新打开抽屉或刷新页面后，无感续接同一对象/字段尚未取走的提示词生成任务
  useEffect(() => {
    if (!draftEnabled || !resolvedResumeKey || !accessToken || !projectId) return
    const pending = getPendingPromptDraft(resolvedResumeKey)
    if (!pending || activeRequest.current) return

    const controller = new AbortController()
    activeRequest.current = controller
    setBusy(true)
    setResuming(true)
    setError('')
    setNotice('')

    void (async () => {
      try {
        const draft = await pollPromptDraft(accessToken, projectId, pending.runId, controller.signal)
        if (controller.signal.aborted) return
        if (draft.status !== 'COMPLETED' || typeof draft.value !== 'string') {
          clearPendingPromptDraft(resolvedResumeKey, pending.runId)
          setError(draft.errorMessage || (draft.status === 'CANCELLED' ? '上次生成已取消。' : DRAFT_FAILED_MESSAGE))
          return
        }
        const nextZh = typeof draft.valueZh === 'string' && draft.valueZh.trim() ? draft.valueZh.trim() : null
        const current = latest.current
        if (draft.value.trim() === current.value.trim()) {
          clearPendingPromptDraft(resolvedResumeKey, pending.runId)
          return
        }
        if (!current.readOnly && !current.value.trim() && !current.unavailable) {
          current.applyDraftPair(draft.value, nextZh)
          clearPendingPromptDraft(resolvedResumeKey, pending.runId)
          setNotice(
            nextZh
              ? `已自动恢复上次生成的${current.label}（含中文译文，请记得保存）`
              : `已自动恢复上次生成的${current.label}（请记得保存）`,
          )
        } else {
          updatePendingPromptDraftStatus(resolvedResumeKey, pending.runId, 'READY')
          setCandidate({ value: draft.value, valueZh: nextZh, runId: pending.runId })
          setNotice(`已恢复上次生成的${current.label}建议`)
        }
      } catch (failure: unknown) {
        if (controller.signal.aborted) return
        const status = getErrorStatus(failure) ?? 0
        if (status === 400 || status === 403 || status === 404) {
          clearPendingPromptDraft(resolvedResumeKey, pending.runId)
        } else {
          setError(getErrorMessage(failure, DRAFT_FAILED_MESSAGE))
        }
      } finally {
        if (activeRequest.current === controller) {
          activeRequest.current = null
          if (!controller.signal.aborted) {
            setBusy(false)
            setResuming(false)
          }
        }
      }
    })()

    return () => {
      controller.abort()
      if (activeRequest.current === controller) {
        activeRequest.current = null
        setBusy(false)
        setResuming(false)
      }
    }
  }, [draftEnabled, resolvedResumeKey, accessToken, projectId])

  const start = async (event?: MouseEvent<HTMLButtonElement>) => {
    event?.stopPropagation()
    if (activeRequest.current || unavailable || !effectiveRequest || bilingualState.translating) return
    const controller = new AbortController()
    activeRequest.current = controller
    const scopeResumeKey = resolvedResumeKey
    let submittedRunId: string | null = null
    setBusy(true); setResuming(false); setError(''); setCandidate(null); setNotice('')
    try {
      const draft = await generatePromptDraft(accessToken, projectId, effectiveRequest, controller.signal, {
        onSubmitted: (accepted) => {
          submittedRunId = accepted.runId
          savePendingPromptDraft(scopeResumeKey, accepted.runId, Date.now(), {
            projectId: String(projectId),
            field: resolvedField,
            assetId: request?.assetId ?? null,
            visualId: resolvedVisualId ?? null,
            visualKind: resolvedVisualKind ?? null,
            status: 'RUNNING',
            ...pendingMeta,
          })
        },
      })
      if (controller.signal.aborted) return
      if (draft.status !== 'COMPLETED' || typeof draft.value !== 'string') {
        clearPendingPromptDraft(scopeResumeKey, submittedRunId ?? draft.runId)
        setError(draft.errorMessage || (draft.status === 'CANCELLED' ? '生成已取消。' : DRAFT_FAILED_MESSAGE))
        return
      }
      const nextZh = typeof draft.valueZh === 'string' && draft.valueZh.trim() ? draft.valueZh.trim() : null
      const current = latest.current
      if (!current.readOnly && !value.trim() && current.value === value && current.requestSnapshot === requestSnapshot && !current.unavailable) {
        current.applyDraftPair(draft.value, nextZh)
        clearPendingPromptDraft(scopeResumeKey, submittedRunId ?? draft.runId)
        setNotice(nextZh ? `已填入${label}（含中文译文）` : `已填入${label}`)
      } else {
        updatePendingPromptDraftStatus(scopeResumeKey, submittedRunId ?? draft.runId, 'READY')
        setCandidate({ value: draft.value, valueZh: nextZh, runId: submittedRunId ?? draft.runId })
      }
    } catch (failure) {
      if (!controller.signal.aborted) {
        if (submittedRunId) {
          clearPendingPromptDraft(scopeResumeKey, submittedRunId)
        }
        setError(failure instanceof Error ? failure.message : DRAFT_FAILED_MESSAGE)
      }
    } finally {
      if (activeRequest.current === controller) {
        activeRequest.current = null
        if (!controller.signal.aborted) {
          setBusy(false)
          setResuming(false)
        }
      }
    }
  }

  const inputDisabled = disabled || busy || applyingAndSaving || bilingualState.translating || !accessToken || !projectId
  const aiDisabled = unavailable || inputDisabled

  const aiButton = draftEnabled ? (
    <button
      type="button"
      aria-label={actionLabel}
      title={busy ? '生成中…' : unavailableReason || (trimmedInstruction ? `按引导关键词生成${label}` : actionLabel)}
      aria-busy={busy}
      aria-describedby={resultId}
      disabled={aiDisabled}
      onClick={(event) => { void start(event) }}
      className={cn(
        'inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-md border transition-colors hover:border-white/[0.24] hover:bg-white/[0.12] hover:text-white disabled:cursor-not-allowed disabled:opacity-40',
        trimmedInstruction
          ? 'border-white/[0.24] bg-white/[0.1] text-white'
          : 'border-white/[0.1] bg-white/[0.05] text-zinc-200',
      )}
    >
      {busy ? <LoaderCircle className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <Sparkles size={13} aria-hidden="true" />}
    </button>
  ) : null

  const instructionToggle = draftEnabled && resolvedInstructionMode === 'collapsible' ? (
    <button
      type="button"
      aria-label={instructionExpanded ? `收起${label}引导关键词` : `补充${label}引导关键词`}
      aria-expanded={instructionExpanded}
      title={
        trimmedInstruction && !instructionExpanded
          ? `已填引导词：${trimmedInstruction}（点击展开编辑）`
          : instructionExpanded
            ? '收起 AI 引导关键词'
            : '补充 AI 引导关键词'
      }
      disabled={inputDisabled}
      onClick={(event) => {
        event.stopPropagation()
        setInstructionExpanded((prev) => {
          const next = !prev
          if (next) {
            window.requestAnimationFrame(() => instructionInputRef.current?.focus())
          }
          return next
        })
      }}
      className={cn(
        'relative inline-flex h-6 w-6 cursor-pointer items-center justify-center rounded-md border transition-colors hover:border-white/[0.24] hover:bg-white/[0.12] hover:text-white disabled:cursor-not-allowed disabled:opacity-40',
        instructionExpanded || trimmedInstruction
          ? 'border-white/[0.22] bg-white/[0.1] text-white'
          : 'border-white/[0.1] bg-white/[0.05] text-zinc-400',
      )}
    >
      <Tag size={12} aria-hidden="true" />
      {!instructionExpanded && trimmedInstruction && (
        <span
          aria-hidden="true"
          className="absolute right-1 top-1 h-1.5 w-1.5 rounded-full bg-amber-300"
        />
      )}
    </button>
  ) : null

  const canSwitchLang = Boolean(
    bilingualEnabled
      && !busy
      && !bilingualState.translating
      && accessToken
      && projectId
      && (readOnly ? Boolean(value.trim() || (zhValue ?? '').trim()) : !disabled),
  )

  const languageSwitch = bilingualEnabled ? (
    <div
      role="group"
      aria-label={`${label}语言切换`}
      className="inline-flex h-6 items-center rounded-md border border-white/[0.1] bg-[#141418] p-0.5 text-[10px] font-medium"
    >
      <button
        type="button"
        disabled={!canSwitchLang}
        aria-pressed={bilingualState.displayLang === PROMPT_LANGUAGE.EN}
        title={isVideoPromptField
          ? '切换到英文提示词（生成视频时将发送英文）'
          : '切换到英文提示词（生图时将发送英文）'}
        onClick={(event) => {
          event.stopPropagation()
          void bilingualState.switchLanguage(PROMPT_LANGUAGE.EN)
        }}
        className={cn(
          'inline-flex h-full cursor-pointer items-center rounded px-1.5 transition-colors disabled:cursor-not-allowed disabled:opacity-40',
          bilingualState.displayLang === PROMPT_LANGUAGE.EN
            ? 'bg-white/[0.14] text-white'
            : 'text-zinc-400 hover:text-zinc-200',
        )}
      >
        EN
      </button>
      <button
        type="button"
        disabled={!canSwitchLang}
        aria-pressed={bilingualState.displayLang === PROMPT_LANGUAGE.ZH}
        title={isVideoPromptField
          ? '切换到中文提示词（生成视频时将直接发送中文）'
          : '切换到中文提示词（生图时将直接发送中文）'}
        onClick={(event) => {
          event.stopPropagation()
          void bilingualState.switchLanguage(PROMPT_LANGUAGE.ZH)
        }}
        className={cn(
          'inline-flex h-full cursor-pointer items-center gap-1 rounded px-1.5 transition-colors disabled:cursor-not-allowed disabled:opacity-40',
          bilingualState.displayLang === PROMPT_LANGUAGE.ZH
            ? 'bg-white/[0.14] text-white'
            : 'text-zinc-400 hover:text-zinc-200',
        )}
      >
        {bilingualState.translating && (
          <LoaderCircle className="h-2.5 w-2.5 animate-spin" aria-hidden="true" />
        )}
        <span>中文</span>
      </button>
    </div>
  ) : null

  const trigger = aiButton || instructionToggle || languageSwitch ? (
    <span className="inline-flex items-center gap-1.5">
      {aiButton}
      {instructionToggle}
      {languageSwitch}
    </span>
  ) : null

  const showInstructionBar = Boolean(
    draftEnabled
      && resolvedInstructionMode !== 'off'
      && (resolvedInstructionMode === 'inline' || instructionExpanded),
  )

  const instructionBar = showInstructionBar ? (
    <div
      className={cn(
        'flex h-8 items-center gap-1.5 rounded-lg border bg-[#111115] px-2.5 transition-colors',
        trimmedInstruction
          ? 'border-white/[0.16] bg-[#141418]'
          : 'border-white/[0.08] focus-within:border-white/[0.2] focus-within:bg-[#141418]',
        inputDisabled && 'opacity-50',
      )}
    >
      <Tag className="h-3 w-3 shrink-0 text-zinc-500" aria-hidden="true" />
      {mentionOptions && mentionOptions.length > 0 ? (
        <MentionInput
          inputRef={instructionInputRef}
          type="text"
          aria-label={`${label} AI 引导关键词`}
          maxLength={PROMPT_USER_INSTRUCTION_MAX_LENGTH}
          disabled={inputDisabled}
          value={userInstruction}
          placeholder={resolvedPlaceholder}
          mentionOptions={mentionOptions}
          mentionLang={bilingualState.displayLang}
          onSelectMention={onSelectMention}
          onValueChange={setUserInstruction}
          onSubmitEnter={() => {
            if (!aiDisabled) {
              void start()
            }
          }}
          className="h-full w-full bg-transparent text-xs text-zinc-100 placeholder:text-zinc-500 focus:outline-none disabled:cursor-not-allowed"
        />
      ) : (
        <input
          ref={instructionInputRef}
          type="text"
          aria-label={`${label} AI 引导关键词`}
          maxLength={PROMPT_USER_INSTRUCTION_MAX_LENGTH}
          disabled={inputDisabled}
          value={userInstruction}
          placeholder={resolvedPlaceholder}
          onChange={(event) => setUserInstruction(event.target.value)}
          onKeyDown={(event) => {
            if (event.key !== 'Enter' || event.shiftKey) return
            if (event.nativeEvent.isComposing || event.keyCode === 229) return
            event.preventDefault()
            event.stopPropagation()
            if (!aiDisabled) {
              void start()
            }
          }}
          className="h-full min-w-0 flex-1 bg-transparent text-xs text-zinc-100 placeholder:text-zinc-500 focus:outline-none disabled:cursor-not-allowed"
        />
      )}
      {userInstruction.length > 800 && (
        <span className="shrink-0 text-[10px] tabular-nums text-zinc-500">
          {userInstruction.length}/{PROMPT_USER_INSTRUCTION_MAX_LENGTH}
        </span>
      )}
      {userInstruction && (
        <button
          type="button"
          aria-label="清空引导关键词"
          title="清空引导关键词"
          disabled={inputDisabled}
          onClick={(event) => {
            event.stopPropagation()
            setUserInstruction('')
            instructionInputRef.current?.focus()
          }}
          className="inline-flex h-5 w-5 shrink-0 cursor-pointer items-center justify-center rounded text-zinc-500 transition-colors hover:bg-white/[0.08] hover:text-zinc-200 disabled:cursor-not-allowed"
        >
          <X className="h-3 w-3" aria-hidden="true" />
        </button>
      )}
      {trimmedInstruction && (
        <button
          type="button"
          disabled={aiDisabled}
          title={`按引导关键词生成${label}（Enter）`}
          onClick={(event) => { void start(event) }}
          className="inline-flex h-5 shrink-0 cursor-pointer items-center gap-1 rounded border border-white/[0.14] bg-white/[0.08] px-1.5 text-[10px] font-medium text-zinc-100 transition-colors hover:bg-white/[0.16] disabled:cursor-not-allowed disabled:opacity-40"
        >
          {busy
            ? <LoaderCircle className="h-2.5 w-2.5 animate-spin" aria-hidden="true" />
            : <Sparkles className="h-2.5 w-2.5" aria-hidden="true" />}
          <span>生成</span>
        </button>
      )}
    </div>
  ) : null

  const hasFeedbackContent = Boolean(
    error
      || bilingualState.translationError
      || busy
      || bilingualState.translating
      || candidate !== null
      || unavailableReason
      || notice
      || (bilingualEnabled && bilingualState.displayLang === PROMPT_LANGUAGE.ZH),
  )

  const customDirtySummary = bilingualState.chineseDirty && dirtySummary
    ? dirtySummary({ baselineZh: bilingualState.baselineZh, currentZh: bilingualState.displayValue })
    : null

  const feedback = hasFeedbackContent ? (
    <div id={resultId} className="space-y-1.5">
      {bilingualEnabled && bilingualState.displayLang === PROMPT_LANGUAGE.ZH && (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-white/[0.08] bg-white/[0.03] px-2.5 py-1.5 text-[11px] text-zinc-300">
          <span className="inline-flex items-center gap-1.5">
            <Languages className="h-3.5 w-3.5 text-zinc-400" aria-hidden="true" />
            <span>
              {bilingualState.chineseDirty
                ? (customDirtySummary
                    ? `${customDirtySummary}（可直接保存并发送中文，或同步回英文）`
                    : '中文已修改 · 可直接保存并发送中文，也可按需同步回英文')
                : (isVideoPromptField
                    ? '当前使用中文提示词 · 点击生成视频将直接发送中文'
                    : '当前使用中文提示词 · 点击生成图片将直接发送中文')}
            </span>
          </span>
          {!readOnly && bilingualState.chineseDirty && (
            <span className="inline-flex items-center gap-1.5">
              <button
                type="button"
                disabled={disabled || bilingualState.translating}
                onClick={() => bilingualState.discardChineseEdits()}
                className="cursor-pointer rounded px-1.5 py-0.5 text-[11px] text-zinc-400 transition-colors hover:bg-white/[0.06] hover:text-zinc-200 disabled:opacity-40"
              >
                放弃修改
              </button>
              <button
                type="button"
                disabled={disabled || bilingualState.translating}
                onClick={() => { void bilingualState.syncChineseToEnglish() }}
                className="inline-flex cursor-pointer items-center gap-1 rounded border border-white/[0.16] bg-white/[0.08] px-2 py-0.5 text-[11px] font-medium text-white transition-colors hover:bg-white/[0.14] disabled:opacity-40"
              >
                {bilingualState.translating
                  ? <LoaderCircle className="h-3 w-3 animate-spin" aria-hidden="true" />
                  : <RefreshCw className="h-3 w-3" aria-hidden="true" />}
                <span>同步回英文</span>
              </button>
            </span>
          )}
        </div>
      )}

      {(error || bilingualState.translationError) && (
        <p role="alert" className="rounded-lg border border-red-500/30 bg-red-500/10 px-2.5 py-1.5 text-xs text-red-300">
          {error || bilingualState.translationError}
        </p>
      )}

      {(busy || bilingualState.translating || candidate !== null || unavailableReason || notice) && (
        <span role="status" className="block text-[11px] text-zinc-400">
          {busy
            ? (resuming
                ? `正在续接上次的${label}生成任务…`
                : bilingualEnabled
                  ? `正在生成${label}（英文 + 中文译文）…`
                  : `正在生成${label}…`)
            : bilingualState.translating
              ? '正在保真互译提示词…'
              : candidate !== null
                ? (notice || `${label}建议已生成`)
                : unavailableReason || notice}
        </span>
      )}

      {candidate !== null && (
        <div className="space-y-2 rounded-xl border border-white/[0.14] bg-[#16161a] p-3 text-xs animate-studio-fade">
          <strong className="block text-[11px] font-semibold text-zinc-200">
            {bilingualEnabled
              ? (isVideoPromptField ? 'AI 建议（英文 9 模块）' : 'AI 建议（纯英文）')
              : 'AI 建议'}
          </strong>
          <p className="whitespace-pre-wrap leading-relaxed text-zinc-200">{candidate.value || '留空'}</p>
          {candidate.valueZh && (
            <div className="rounded-lg border border-white/[0.06] bg-white/[0.02] px-2.5 py-2 text-[11px] leading-relaxed text-zinc-400">
              <span className="mb-0.5 block text-[10px] font-medium text-zinc-500">中文对照</span>
              <p className="whitespace-pre-wrap">{candidate.valueZh}</p>
            </div>
          )}
          <div className="flex flex-wrap items-center justify-end gap-2">
            <Button
              type="button"
              variant="secondary"
              size="sm"
              disabled={disabled || applyingAndSaving}
              onClick={() => {
                clearPendingPromptDraft(resolvedResumeKey, candidate.runId)
                setCandidate(null)
              }}
            >
              忽略
            </Button>
            {readOnly && onApplyAndSave ? (
              <>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  disabled={disabled || applyingAndSaving}
                  onClick={() => {
                    applyDraftPair(candidate.value, candidate.valueZh)
                    clearPendingPromptDraft(resolvedResumeKey, candidate.runId)
                    setCandidate(null)
                    setNotice(candidate.valueZh ? `已替换${label}（含中文译文，请点击保存）` : `已替换${label}（请点击保存）`)
                  }}
                >
                  替换内容
                </Button>
                <Button
                  type="button"
                  size="sm"
                  disabled={disabled || applyingAndSaving}
                  onClick={() => {
                    void (async () => {
                      setApplyingAndSaving(true)
                      setError('')
                      try {
                        const normalizedZh = (candidate.valueZh ?? '').trim()
                        const result = await onApplyAndSave(candidate.value, normalizedZh || null)
                        if (result === false) return
                        bilingualState.applyGeneratedPair(candidate.value, normalizedZh)
                        clearPendingPromptDraft(resolvedResumeKey, candidate.runId)
                        setCandidate(null)
                        setNotice(normalizedZh ? `已替换并保存${label}（含中文译文）` : `已替换并保存${label}`)
                      } catch (failure) {
                        setError(failure instanceof Error ? failure.message : '保存失败，请重试。')
                      } finally {
                        setApplyingAndSaving(false)
                      }
                    })()
                  }}
                >
                  {applyingAndSaving && <LoaderCircle className="h-3 w-3 animate-spin" aria-hidden="true" />}
                  <span>{applyingAndSaving ? '保存中…' : '替换并保存'}</span>
                </Button>
              </>
            ) : (
              <Button
                type="button"
                size="sm"
                disabled={disabled}
                onClick={() => {
                  applyDraftPair(candidate.value, candidate.valueZh)
                  clearPendingPromptDraft(resolvedResumeKey, candidate.runId)
                  setCandidate(null)
                  setNotice(candidate.valueZh ? `已填入${label}（含中文译文）` : `已填入${label}`)
                }}
              >
                应用
              </Button>
            )}
          </div>
        </div>
      )}
    </div>
  ) : null

  const binding: BilingualRenderBinding = {
    value: bilingualState.displayValue,
    onChange: bilingualState.handleChange,
    displayLang: bilingualState.displayLang,
    translating: bilingualState.translating,
    chineseDirty: bilingualState.chineseDirty,
    baselineZh: bilingualState.baselineZh,
  }

  return <>{children(trigger, feedback, binding, instructionBar)}</>
}
