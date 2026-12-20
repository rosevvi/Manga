import { useCallback, useEffect, useRef, useState } from 'react'
import {
  PROMPT_LANGUAGE,
  translatePromptDraft,
  type PromptDraftField,
  type PromptLanguage,
} from '@/api/promptDraftApi'
import { toast } from '@/stores/toastStore'

const CJK_CHAR_PATTERN = /[\u4e00-\u9fff]/g
const LATIN_CHAR_PATTERN = /[A-Za-z]/g
const TRANSLATE_FAILED_MESSAGE = '提示词翻译失败，请重试。'

/** 判断文本主体是否为中文（用于平滑兼容历史中文提示词）。 */
export function isLikelyChinesePrompt(text: string): boolean {
  const trimmed = text.trim()
  if (!trimmed) return false
  const cjkCount = (trimmed.match(CJK_CHAR_PATTERN) ?? []).length
  const latinCount = (trimmed.match(LATIN_CHAR_PATTERN) ?? []).length
  return cjkCount > 0 && cjkCount * 2 >= latinCount
}

export interface BilingualPartialSyncContext {
  sourceZh: string
  baselineEn: string
  baselineZh: string
  translateSnippet: (zhText: string) => Promise<string | null>
}

export interface BilingualPartialSyncResult {
  nextEn: string
  nextZh: string
}

export interface UseBilingualPromptOptions {
  enabled: boolean
  accessToken: string
  projectId: number | string
  field?: PromptDraftField
  value: string
  /** 数据库表或父表单已持久化的配套中文译文；非空时切中文零请求秒开。 */
  zhValue?: string | null
  visualKind?: string | null
  visualId?: number | null
  shotId?: number | null
  disabled?: boolean
  readOnly?: boolean
  onApplyEnglish: (englishValue: string) => void
  onApplyChinese?: (chineseValue: string) => void
  onApplyBilingual?: (englishValue: string, chineseValue: string) => void
  /**
   * 可选自定义“中文同步回英文”策略（用于分模块提示词局部回译）。
   * - 返回 `{ nextEn, nextZh }` 表示由自定义策略生成最终中英对；
   * - 返回 `undefined` 表示回退至默认的全文整段中译英；
   * - 返回 `null` 表示本次翻译失败或取消，终止提交。
   */
  resolveSyncChineseToEnglish?: (
    context: BilingualPartialSyncContext,
  ) => Promise<BilingualPartialSyncResult | null | undefined>
}

export interface BilingualPromptState {
  displayLang: PromptLanguage
  displayValue: string
  baselineZh: string
  chineseDirty: boolean
  translating: boolean
  translationError: string
  switchLanguage: (target: PromptLanguage) => Promise<void>
  handleChange: (nextValue: string) => void
  syncChineseToEnglish: () => Promise<void>
  discardChineseEdits: () => void
  resetToEnglish: () => void
  seedTranslationPair: (englishValue: string, chineseValue: string | null | undefined) => void
  applyGeneratedPair: (englishValue: string, chineseValue: string | null | undefined) => void
}

/**
 * 双语提示词状态机（结合数据库表内中文持久化，所见即所得发送）：
 * - 默认展示 EN（若当前记录仅有中文译文则自动停留在中文），切换哪一种语言，点击生成就以该语言提交给模型；
 * - 优先使用表内持久化的 {@code zhValue} 与同会话缓存，点击“中文” 0 等待、0 重复调模型；
 * - 首次英译中会传回 {@code visualId}/{@code shotId} 由后端自动回填落库，并同步更新表单中文值；
 * - 在中文视图下修改文本直接写入表单中文值，支持直接保存并发中文，也可按需点击“同步回英文”局部回译更新英文版。
 */
export function useBilingualPrompt({
  enabled,
  accessToken,
  projectId,
  field,
  value,
  zhValue,
  visualKind,
  visualId,
  shotId,
  disabled = false,
  readOnly = false,
  onApplyEnglish,
  onApplyChinese,
  onApplyBilingual,
  resolveSyncChineseToEnglish,
}: UseBilingualPromptOptions): BilingualPromptState {
  const initialChineseOnly = Boolean(enabled && !value.trim() && (zhValue ?? '').trim())
  const initialZh = initialChineseOnly ? (zhValue ?? '').trim() : ''
  const [displayLang, setDisplayLang] = useState<PromptLanguage>(
    initialChineseOnly ? PROMPT_LANGUAGE.ZH : PROMPT_LANGUAGE.EN,
  )
  const [chineseDraft, setChineseDraft] = useState(initialZh)
  const [baselineZh, setBaselineZh] = useState(initialZh)
  const [chineseDirty, setChineseDirty] = useState(false)
  const [translating, setTranslating] = useState(false)
  const [translationError, setTranslationError] = useState('')

  const activeAbortRef = useRef<AbortController | null>(null)
  const translatedSourceEnRef = useRef<string | null>(initialChineseOnly ? '' : null)
  const translationCacheRef = useRef<Map<string, string>>(new Map())
  const latestRef = useRef({ value, zhValue: zhValue ?? '', baselineZh, displayLang, chineseDirty })
  latestRef.current = { value, zhValue: zhValue ?? '', baselineZh, displayLang, chineseDirty }

  const abortActive = useCallback(() => {
    activeAbortRef.current?.abort()
    activeAbortRef.current = null
  }, [])

  useEffect(() => abortActive, [abortActive])

  // 当已有持久化中文译文随记录加载进来时，预热本地映射
  useEffect(() => {
    if (!enabled) return
    const trimmedEn = value.trim()
    const trimmedZh = (zhValue ?? '').trim()
    if (trimmedEn && trimmedZh) {
      translationCacheRef.current.set(value, trimmedZh)
    }
  }, [enabled, value, zhValue])

  // 外部英文主值发生变化（例如切换资源项或 AI 填入全新英文提示词）时切回 EN 视图
  useEffect(() => {
    if (!enabled) return
    if (translatedSourceEnRef.current !== null && value !== translatedSourceEnRef.current) {
      abortActive()
      setDisplayLang(PROMPT_LANGUAGE.EN)
      setChineseDraft('')
      setBaselineZh('')
      setChineseDirty(false)
      setTranslating(false)
      setTranslationError('')
      translatedSourceEnRef.current = null
    }
  }, [enabled, value, abortActive])

  const commitBilingual = useCallback(
    (nextEn: string, nextZh: string) => {
      if (onApplyBilingual) {
        onApplyBilingual(nextEn, nextZh)
      } else {
        onApplyEnglish(nextEn)
        onApplyChinese?.(nextZh)
      }
    },
    [onApplyBilingual, onApplyEnglish, onApplyChinese],
  )

  const seedTranslationPair = useCallback((englishValue: string, chineseValue: string | null | undefined) => {
    const trimmedZh = (chineseValue ?? '').trim()
    if (englishValue.trim() && trimmedZh) {
      translationCacheRef.current.set(englishValue, trimmedZh)
    }
  }, [])

  const resetToEnglish = useCallback(() => {
    abortActive()
    setDisplayLang(PROMPT_LANGUAGE.EN)
    setChineseDraft('')
    setBaselineZh('')
    setChineseDirty(false)
    setTranslating(false)
    setTranslationError('')
    translatedSourceEnRef.current = null
  }, [abortActive])

  const applyGeneratedPair = useCallback(
    (englishValue: string, chineseValue: string | null | undefined) => {
      abortActive()
      const trimmedZh = (chineseValue ?? '').trim()
      if (englishValue.trim() && trimmedZh) {
        translationCacheRef.current.set(englishValue, trimmedZh)
      }
      setTranslating(false)
      setTranslationError('')
      setChineseDirty(false)
      if (latestRef.current.displayLang === PROMPT_LANGUAGE.ZH && trimmedZh) {
        translatedSourceEnRef.current = englishValue
        setChineseDraft(trimmedZh)
        setBaselineZh(trimmedZh)
        setDisplayLang(PROMPT_LANGUAGE.ZH)
        return
      }
      translatedSourceEnRef.current = null
      setChineseDraft('')
      setBaselineZh('')
      setDisplayLang(PROMPT_LANGUAGE.EN)
    },
    [abortActive],
  )

  const runTranslate = useCallback(
    async (
      sourceText: string,
      sourceLanguage: PromptLanguage,
      targetLanguage: PromptLanguage,
    ): Promise<string | null> => {
      if (!field || !accessToken || !projectId) return null
      abortActive()
      const controller = new AbortController()
      activeAbortRef.current = controller
      setTranslating(true)
      setTranslationError('')
      try {
        const result = await translatePromptDraft(
          accessToken,
          projectId,
          {
            field,
            sourceText,
            sourceLanguage,
            targetLanguage,
            visualKind: visualKind ?? undefined,
            visualId: visualId ?? undefined,
            shotId: shotId ?? undefined,
          },
          controller.signal,
        )
        if (controller.signal.aborted) return null
        if (result.status !== 'COMPLETED' || typeof result.value !== 'string' || !result.value.trim()) {
          const message = result.errorMessage || TRANSLATE_FAILED_MESSAGE
          setTranslationError(message)
          toast.error(message, '提示词翻译失败')
          return null
        }
        return result.value.trim()
      } catch (failure) {
        if (!controller.signal.aborted) {
          const message = failure instanceof Error ? failure.message : TRANSLATE_FAILED_MESSAGE
          setTranslationError(message)
          toast.error(message, '提示词翻译失败')
        }
        return null
      } finally {
        if (activeAbortRef.current === controller) {
          activeAbortRef.current = null
          if (!controller.signal.aborted) setTranslating(false)
        }
      }
    },
    [accessToken, projectId, field, visualKind, visualId, shotId, abortActive],
  )

  const syncChineseToEnglish = useCallback(async () => {
    if (!enabled || readOnly || disabled || translating) return
    const sourceZh = chineseDraft.trim()
    if (!sourceZh) {
      translatedSourceEnRef.current = ''
      setBaselineZh('')
      commitBilingual('', '')
      setChineseDirty(false)
      setDisplayLang(PROMPT_LANGUAGE.EN)
      return
    }

    let resolved: BilingualPartialSyncResult | null | undefined = undefined
    if (resolveSyncChineseToEnglish) {
      abortActive()
      const controller = new AbortController()
      activeAbortRef.current = controller
      setTranslating(true)
      setTranslationError('')
      let errorReported = false
      const reportError = (message: string) => {
        if (errorReported) return
        errorReported = true
        setTranslationError(message)
        toast.error(message, '提示词翻译失败')
      }
      const translateSnippet = async (zhText: string): Promise<string | null> => {
        if (!field || !accessToken || !projectId) return null
        const trimmed = zhText.trim()
        if (!trimmed) return ''
        if (controller.signal.aborted) return null
        try {
          const result = await translatePromptDraft(
            accessToken,
            projectId,
            {
              field,
              sourceText: trimmed,
              sourceLanguage: PROMPT_LANGUAGE.ZH,
              targetLanguage: PROMPT_LANGUAGE.EN,
              visualKind: visualKind ?? undefined,
              // 局部片段翻译严禁携带 visualId / shotId，避免与整段提示词的表内缓存错配
            },
            controller.signal,
          )
          if (controller.signal.aborted) return null
          if (result.status !== 'COMPLETED' || typeof result.value !== 'string' || !result.value.trim()) {
            reportError(result.errorMessage || TRANSLATE_FAILED_MESSAGE)
            return null
          }
          return result.value.trim()
        } catch (failure) {
          if (!controller.signal.aborted) {
            reportError(failure instanceof Error ? failure.message : TRANSLATE_FAILED_MESSAGE)
          }
          return null
        }
      }

      try {
        resolved = await resolveSyncChineseToEnglish({
          sourceZh,
          baselineEn: latestRef.current.value,
          baselineZh: latestRef.current.baselineZh,
          translateSnippet,
        })
      } catch (failure) {
        if (!controller.signal.aborted) {
          reportError(failure instanceof Error ? failure.message : TRANSLATE_FAILED_MESSAGE)
        }
        resolved = null
      } finally {
        if (activeAbortRef.current === controller) {
          activeAbortRef.current = null
          if (!controller.signal.aborted) setTranslating(false)
        }
      }
      if (controller.signal.aborted || resolved === null) return
    }

    if (resolved !== undefined) {
      const finalEn = resolved.nextEn.trim()
      const finalZh = resolved.nextZh.trim()
      if (finalEn && finalZh) {
        translationCacheRef.current.set(finalEn, finalZh)
      }
      translatedSourceEnRef.current = finalEn
      setBaselineZh(finalZh)
      commitBilingual(finalEn, finalZh)
      setChineseDirty(false)
      setDisplayLang(PROMPT_LANGUAGE.EN)
      return
    }

    const translatedEn = await runTranslate(sourceZh, PROMPT_LANGUAGE.ZH, PROMPT_LANGUAGE.EN)
    if (translatedEn === null) return
    translationCacheRef.current.set(translatedEn, sourceZh)
    translatedSourceEnRef.current = translatedEn
    setBaselineZh(sourceZh)
    commitBilingual(translatedEn, sourceZh)
    setChineseDirty(false)
    setDisplayLang(PROMPT_LANGUAGE.EN)
  }, [
    enabled,
    readOnly,
    disabled,
    translating,
    chineseDraft,
    resolveSyncChineseToEnglish,
    abortActive,
    field,
    accessToken,
    projectId,
    visualKind,
    runTranslate,
    commitBilingual,
  ])

  const switchLanguage = useCallback(
    async (target: PromptLanguage) => {
      if (!enabled || translating) return
      if (target === displayLang) {
        // 如果历史字段当前存着中文且用户点击 EN，允许直接转为标准英文并保留原中文作为译文
        if (target === PROMPT_LANGUAGE.EN && !readOnly && !disabled && isLikelyChinesePrompt(latestRef.current.value)) {
          const sourceZh = latestRef.current.value.trim()
          const translatedEn = await runTranslate(sourceZh, PROMPT_LANGUAGE.ZH, PROMPT_LANGUAGE.EN)
          if (translatedEn !== null) {
            translationCacheRef.current.set(translatedEn, sourceZh)
            translatedSourceEnRef.current = translatedEn
            commitBilingual(translatedEn, sourceZh)
          }
        }
        return
      }

      setTranslationError('')

      if (target === PROMPT_LANGUAGE.ZH) {
        const currentEn = latestRef.current.value
        const persistedZh = latestRef.current.zhValue.trim()
        // 刚编辑过中文又临时切到英文查看后切回，直接保留当前中文草稿与脏状态
        if (translatedSourceEnRef.current === currentEn && latestRef.current.chineseDirty) {
          setDisplayLang(PROMPT_LANGUAGE.ZH)
          return
        }
        if (!currentEn.trim()) {
          translatedSourceEnRef.current = ''
          setChineseDraft(persistedZh)
          setBaselineZh(persistedZh)
          setChineseDirty(false)
          setDisplayLang(PROMPT_LANGUAGE.ZH)
          return
        }
        if (isLikelyChinesePrompt(currentEn)) {
          translatedSourceEnRef.current = currentEn
          setChineseDraft(currentEn)
          setBaselineZh(currentEn)
          setChineseDirty(!readOnly)
          setDisplayLang(PROMPT_LANGUAGE.ZH)
          return
        }
        // 1. 优先命中已持久化的数据库/表单中文译文（0 请求秒开）
        if (persistedZh) {
          translationCacheRef.current.set(currentEn, persistedZh)
          translatedSourceEnRef.current = currentEn
          setChineseDraft(persistedZh)
          setBaselineZh(persistedZh)
          setChineseDirty(false)
          setDisplayLang(PROMPT_LANGUAGE.ZH)
          return
        }
        // 2. 次优命中同会话内存缓存（0 请求秒开）
        const cached = translationCacheRef.current.get(currentEn)
        if (cached !== undefined) {
          translatedSourceEnRef.current = currentEn
          setChineseDraft(cached)
          setBaselineZh(cached)
          setChineseDirty(false)
          setDisplayLang(PROMPT_LANGUAGE.ZH)
          return
        }
        // 3. 首次英译中：调用接口（后端若表内已有会直接秒返，否则翻译并自动回填表字段）
        const translatedZh = await runTranslate(currentEn, PROMPT_LANGUAGE.EN, PROMPT_LANGUAGE.ZH)
        if (translatedZh === null) return
        translationCacheRef.current.set(currentEn, translatedZh)
        translatedSourceEnRef.current = currentEn
        if (!readOnly && !disabled) {
          onApplyChinese?.(translatedZh)
        }
        setChineseDraft(translatedZh)
        setBaselineZh(translatedZh)
        setChineseDirty(false)
        setDisplayLang(PROMPT_LANGUAGE.ZH)
        return
      }

      // 切换回 EN：保留中文表单改动不强制覆盖英文，如需更新英文版可按需点击“同步回英文”
      setDisplayLang(PROMPT_LANGUAGE.EN)
    },
    [enabled, translating, displayLang, readOnly, disabled, runTranslate, commitBilingual, onApplyChinese],
  )

  const handleChange = useCallback(
    (nextValue: string) => {
      if (!enabled || displayLang === PROMPT_LANGUAGE.EN) {
        translatedSourceEnRef.current = null
        setChineseDirty(false)
        // 英文原稿被人工改动时，清空旧的中文译文防止保存错配
        commitBilingual(nextValue, '')
        return
      }
      setChineseDraft(nextValue)
      onApplyChinese?.(nextValue)
      const unchanged = nextValue.trim() === latestRef.current.baselineZh.trim()
        && !isLikelyChinesePrompt(latestRef.current.value)
      setChineseDirty(!unchanged)
    },
    [enabled, displayLang, commitBilingual, onApplyChinese],
  )

  const discardChineseEdits = useCallback(() => {
    const currentEn = latestRef.current.value
    const fallbackZh = latestRef.current.baselineZh.trim() || translationCacheRef.current.get(currentEn)
    setTranslationError('')
    setChineseDirty(false)
    if (fallbackZh !== undefined) {
      setChineseDraft(fallbackZh)
      setBaselineZh(fallbackZh)
      onApplyChinese?.(fallbackZh)
    } else {
      setChineseDraft('')
      setBaselineZh('')
      onApplyChinese?.('')
      setDisplayLang(PROMPT_LANGUAGE.EN)
    }
  }, [onApplyChinese])

  const displayValue = enabled && displayLang === PROMPT_LANGUAGE.ZH ? chineseDraft : value

  return {
    displayLang,
    displayValue,
    baselineZh,
    chineseDirty,
    translating,
    translationError,
    switchLanguage,
    handleChange,
    syncChineseToEnglish,
    discardChineseEdits,
    resetToEnglish,
    seedTranslationPair,
    applyGeneratedPair,
  }
}
