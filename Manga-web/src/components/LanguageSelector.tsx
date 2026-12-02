import { useTranslation } from 'react-i18next'
import { ChevronDown, Globe2 } from 'lucide-react'
import { LANGUAGE_OPTIONS } from '@/constants/locale'
import { changeAppLocale } from '@/lib/i18n'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { cn } from '@/lib/utils'

interface LanguageSelectorProps {
  compact?: boolean
}

/** 全站通用语言切换菜单（shadcn DropdownMenu + react-i18next）。 */
export default function LanguageSelector({ compact = false }: LanguageSelectorProps) {
  const { t, i18n } = useTranslation()
  const locale = i18n.language
  const activeOption = LANGUAGE_OPTIONS.find((option) => option.locale === locale) ?? LANGUAGE_OPTIONS[0]

  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <button
          type="button"
          aria-label={t('common.language')}
          className={cn(
            'inline-flex cursor-pointer items-center gap-1.5 rounded-full border border-white/12 bg-white/[0.04] text-foreground transition-colors hover:border-accent-foreground/45 hover:bg-white/[0.08] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
            compact ? 'h-8 px-2.5 text-xs' : 'h-9 px-3 text-[13px]',
          )}
        >
          <Globe2 size={compact ? 15 : 16} className="text-muted-foreground" />
          <span className="font-medium">{activeOption.shortLabel}</span>
          <ChevronDown size={compact ? 12 : 14} className="text-muted-foreground" />
        </button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="min-w-[140px]">
        <DropdownMenuRadioGroup value={activeOption.locale} onValueChange={changeAppLocale}>
          {LANGUAGE_OPTIONS.map((option) => (
            <DropdownMenuRadioItem key={option.locale} value={option.locale}>
              {option.label}
            </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
