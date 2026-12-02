import type { ReactNode } from 'react'
import { useCallback, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import i18n, { changeAppLocale } from '@/lib/i18n'

/** 保留向后兼容的 Provider 包装，底层由 react-i18next 统一驱动。 */
export function LanguageProvider({ children }: { children: ReactNode }) {
  return children
}

/** 读取全局语言能力（底层委托给 react-i18next，方便组件无缝衔接）。 */
export function useLanguage() {
  const { t, i18n: instance } = useTranslation()
  const locale = instance.language || i18n.language

  const setLocale = useCallback((nextLocale: string) => {
    changeAppLocale(nextLocale)
  }, [])

  const translate = useCallback(
    (key: string, parameters: Record<string, unknown> = {}): string => {
      return String(t(key, parameters))
    },
    [t],
  )

  return useMemo(() => ({ locale, setLocale, translate }), [locale, setLocale, translate])
}
