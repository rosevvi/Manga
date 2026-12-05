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
}

export interface BilingualPromptState {
  displayLang: PromptLanguage
  displayValue: string
  chineseDirty: boolean
  translating: boolean
  translationError: string
  switchLanguage: (target: PromptLanguage) => Promise<void>
  handleChange: (nextValue: string) => void
  syncChineseToEnglish: () => Promise<void>
  discardChineseEdits: () => void
  resetToEnglish: () => void
  seedTranslationPair: (englishValue: string, chineseValue: string | null | undefined) => void
}

/**
 * 方案 A 双语提示词状态机（结合数据库表内中文持久化）：
 * - 底层字段始终以纯英文作为生图/生视频主源，默认展示 EN；
 * - 优先使用表内持久化的 {@code zhValue} 与同会话缓存，点击“中文” 0 等待、0 重复调模型；
 * - 首次英译中会传回 {@code visualId}/{@code shotId} 由后端自动回填落库，并同步更新表单中文值；
 * - 在中文视图下修改文本时保持原英文不被破坏，支持一键“同步回英文”同时更新中英双字段。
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
}: UseBilingualPromptOptions): BilingualPromptState {
  const [displayLang, setDisplayLang] = useState<PromptLanguage>(PROMPT_LANGUAGE.EN)
  const [chineseDraft, setChineseDraft] = useState('')
  const [chineseDirty, setChineseDirty] = useState(false)
  const [translating, setTranslating] = useState(false)
  const [translationError, setTranslationError] = useState('')

  const activeAbortRef = useRef<AbortController | null>(null)
  const translatedSourceEnRef = useRef<string | null>(null)
  const translationCacheRef = useRef<Map<string, string>>(new Map())
  const latestRef = useRef({ value, zhValue: zhValue ?? '' })
  latestRef.current = { value, zhValue: zhValue ?? '' }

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
    setChineseDirty(false)
    setTranslating(false)
    setTranslationError('')
    translatedSourceEnRef.current = null
  }, [abortActive])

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
      commitBilingual('', '')
      setChineseDirty(false)
      setDisplayLang(PROMPT_LANGUAGE.EN)
      return
    }
    const translatedEn = await runTranslate(sourceZh, PROMPT_LANGUAGE.ZH, PROMPT_LANGUAGE.EN)
    if (translatedEn === null) return
    translationCacheRef.current.set(translatedEn, sourceZh)
    translatedSourceEnRef.current = translatedEn
    commitBilingual(translatedEn, sourceZh)
    setChineseDirty(false)
    setDisplayLang(PROMPT_LANGUAGE.EN)
  }, [enabled, readOnly, disabled, translating, chineseDraft, runTranslate, commitBilingual])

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
        if (!currentEn.trim()) {
          translatedSourceEnRef.current = ''
          setChineseDraft('')
          setChineseDirty(false)
          setDisplayLang(PROMPT_LANGUAGE.ZH)
          return
        }
        if (isLikelyChinesePrompt(currentEn)) {
          translatedSourceEnRef.current = currentEn
          setChineseDraft(currentEn)
          setChineseDirty(!readOnly)
          setDisplayLang(PROMPT_LANGUAGE.ZH)
          return
        }
        // 1. 优先命中已持久化的数据库/表单中文译文（0 请求秒开）
        const persistedZh = latestRef.current.zhValue.trim()
        if (persistedZh) {
          translationCacheRef.current.set(currentEn, persistedZh)
          translatedSourceEnRef.current = currentEn
          setChineseDraft(persistedZh)
          setChineseDirty(false)
          setDisplayLang(PROMPT_LANGUAGE.ZH)
          return
        }
        // 2. 次优命中同会话内存缓存（0 请求秒开）
        const cached = translationCacheRef.current.get(currentEn)
        if (cached !== undefined) {
          translatedSourceEnRef.current = currentEn
          setChineseDraft(cached)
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
        setChineseDirty(false)
        setDisplayLang(PROMPT_LANGUAGE.ZH)
        return
      }

      // 切换回 EN：如果中文模式下被编辑过，则自动保真回译并同步到中英双字段
      if (!readOnly && !disabled && chineseDirty) {
        await syncChineseToEnglish()
        return
      }
      setDisplayLang(PROMPT_LANGUAGE.EN)
    },
    [enabled, translating, displayLang, readOnly, disabled, chineseDirty, runTranslate, commitBilingual, onApplyChinese, syncChineseToEnglish],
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
      setChineseDirty(true)
    },
    [enabled, displayLang, commitBilingual],
  )

  const discardChineseEdits = useCallback(() => {
    const currentEn = latestRef.current.value
    const fallbackZh = latestRef.current.zhValue.trim() || translationCacheRef.current.get(currentEn)
    setTranslationError('')
    setChineseDirty(false)
    if (fallbackZh !== undefined) {
      setChineseDraft(fallbackZh)
    } else {
      setDisplayLang(PROMPT_LANGUAGE.EN)
    }
  }, [])

  const displayValue = enabled && displayLang === PROMPT_LANGUAGE.ZH ? chineseDraft : value

  return {
    displayLang,
    displayValue,
    chineseDirty,
    translating,
    translationError,
    switchLanguage,
    handleChange,
    syncChineseToEnglish,
    discardChineseEdits,
    resetToEnglish,
    seedTranslationPair,
  }
}
