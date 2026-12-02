import i18n from 'i18next'
import { initReactI18next } from 'react-i18next'
import { APP_LOCALE, LANGUAGE_OPTIONS, LOCALE_CONFIG } from '@/constants/locale'
import { MESSAGES } from '@/i18n/messages'

const SUPPORTED_LOCALES = new Set<string>(LANGUAGE_OPTIONS.map(({ locale }) => locale))

export function readStoredLocale(): string {
  try {
    const stored = typeof window !== 'undefined'
      ? window.localStorage.getItem(LOCALE_CONFIG.storageKey)
      : null
    return stored && SUPPORTED_LOCALES.has(stored) ? stored : LOCALE_CONFIG.defaultLocale
  } catch {
    return LOCALE_CONFIG.defaultLocale
  }
}

export function changeAppLocale(nextLocale: string): void {
  if (!SUPPORTED_LOCALES.has(nextLocale)) return
  void i18n.changeLanguage(nextLocale)
  try {
    window.localStorage.setItem(LOCALE_CONFIG.storageKey, nextLocale)
  } catch {
    // 存储不可用时保留当前会话内的语言切换结果。
  }
}

if (!i18n.isInitialized) {
  void i18n.use(initReactI18next).init({
    resources: {
      [APP_LOCALE.ENGLISH]: { translation: MESSAGES[APP_LOCALE.ENGLISH] },
      [APP_LOCALE.SIMPLIFIED_CHINESE]: { translation: MESSAGES[APP_LOCALE.SIMPLIFIED_CHINESE] },
    },
    lng: readStoredLocale(),
    fallbackLng: APP_LOCALE.ENGLISH,
    keySeparator: false,
    nsSeparator: false,
    interpolation: {
      prefix: '{',
      suffix: '}',
      escapeValue: false,
    },
    returnNull: false,
  })
}

export default i18n
