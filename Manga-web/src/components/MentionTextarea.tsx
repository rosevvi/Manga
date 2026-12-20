import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type ChangeEvent,
  type ComponentProps,
  type KeyboardEvent,
  type RefObject,
  type UIEvent,
} from 'react'
import { AtSign, Film, Image as ImageIcon, Music, Plus } from 'lucide-react'
import { resolveMediaUrl } from '@/api/mediaUrl'
import type { PromptLanguage } from '@/api/promptDraftApi'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'
import {
  extractReferencedTokens,
  referenceTokenBadgeClass,
  renderOverlayHighlightedText,
} from './mentionHighlight'
import {
  filterVideoMentionOptions,
  findActiveMentionQuery,
  insertMentionToken,
  type ActiveMentionMatch,
  type VideoMentionOption,
} from './videoPromptHelpers'

export interface MentionSupportProps {
  mentionOptions?: VideoMentionOption[]
  mentionLang?: PromptLanguage
  onSelectMention?: (option: VideoMentionOption, lang: PromptLanguage) => string | null
}

type MentionTextareaProps = Omit<ComponentProps<'textarea'>, 'value' | 'onChange'> & MentionSupportProps & {
  value: string
  onValueChange: (nextValue: string) => void
  /** 是否在编辑框下方展示本文已引用 @ 资产的彩色映射条，默认开启。 */
  showReferencedBar?: boolean
}

/** 支持输入 @ 呼出视频参考素材联想浮层，并在编辑态实时彩色高亮 @图N / @PictureN / @音频N / @首帧 / @尾帧 的文本域。 */
export function MentionTextarea({
  value,
  onValueChange,
  mentionOptions = [],
  mentionLang = 'EN',
  onSelectMention,
  showReferencedBar = true,
  className,
  disabled,
  onKeyDown,
  onClick,
  onKeyUp,
  onBlur,
  onScroll,
  ...rest
}: MentionTextareaProps) {
  const textareaRef = useRef<HTMLTextAreaElement>(null)
  const backdropRef = useRef<HTMLDivElement>(null)
  const {
    activeMatch,
    filteredOptions,
    activeIndex,
    setActiveIndex,
    syncFromElement,
    handleKeyDown,
    pickOption,
    close,
  } = useMentionController({
    inputRef: textareaRef,
    value,
    disabled: Boolean(disabled),
    mentionOptions,
    mentionLang,
    onValueChange,
    onSelectMention,
  })

  const syncBackdropGeometry = useCallback(() => {
    const el = textareaRef.current
    const backdrop = backdropRef.current
    if (!el || !backdrop) return
    const computed = window.getComputedStyle(el)
    const borderX = (parseFloat(computed.borderLeftWidth) || 0) + (parseFloat(computed.borderRightWidth) || 0)
    const borderY = (parseFloat(computed.borderTopWidth) || 0) + (parseFloat(computed.borderBottomWidth) || 0)
    if (el.clientWidth > 0) {
      backdrop.style.width = `${el.clientWidth + borderX}px`
    }
    if (el.clientHeight > 0) {
      backdrop.style.height = `${el.clientHeight + borderY}px`
    }
    backdrop.scrollTop = el.scrollTop
    backdrop.scrollLeft = el.scrollLeft
  }, [])

  useLayoutEffect(() => {
    syncBackdropGeometry()
  }, [value, className, syncBackdropGeometry])

  useEffect(() => {
    const el = textareaRef.current
    if (!el || typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(() => {
      syncBackdropGeometry()
    })
    observer.observe(el)
    return () => observer.disconnect()
  }, [syncBackdropGeometry])

  const referencedTokens = useMemo(
    () => (showReferencedBar ? extractReferencedTokens(value, mentionOptions) : []),
    [showReferencedBar, value, mentionOptions],
  )
  const hasText = value.length > 0

  return (
    <div className="space-y-1.5">
      <div className="relative">
        <div
          ref={backdropRef}
          aria-hidden="true"
          className={cn(
            'pointer-events-none absolute top-0 left-0 z-0 min-h-[76px] w-full min-w-0 select-none overflow-hidden whitespace-pre-wrap break-words rounded-lg border border-transparent bg-muted px-3 py-2 text-[13px] text-foreground',
            className,
            'border-transparent',
          )}
        >
          {hasText ? renderOverlayHighlightedText(value, mentionOptions) : null}
        </div>
        <Textarea
          ref={textareaRef}
          value={value}
          disabled={disabled}
          onChange={(event: ChangeEvent<HTMLTextAreaElement>) => {
            onValueChange(event.target.value)
            syncFromElement(event.target.value, event.target.selectionStart ?? event.target.value.length)
            syncBackdropGeometry()
          }}
          onScroll={(event: UIEvent<HTMLTextAreaElement>) => {
            syncBackdropGeometry()
            onScroll?.(event)
          }}
          onClick={(event) => {
            syncFromElement(event.currentTarget.value, event.currentTarget.selectionStart ?? 0)
            onClick?.(event)
          }}
          onKeyUp={(event) => {
            if (!['ArrowDown', 'ArrowUp', 'Enter', 'Tab', 'Escape'].includes(event.key)) {
              syncFromElement(event.currentTarget.value, event.currentTarget.selectionStart ?? 0)
            }
            onKeyUp?.(event)
          }}
          onKeyDown={(event) => {
            if (handleKeyDown(event)) return
            onKeyDown?.(event)
          }}
          onBlur={(event) => {
            close()
            onBlur?.(event)
          }}
          className={cn(
            className,
            'relative z-10 bg-transparent',
            hasText && 'text-transparent caret-zinc-100 selection:bg-sky-500/35',
          )}
          {...rest}
        />

        {activeMatch && (
          <MentionPopover
            options={filteredOptions}
            activeIndex={activeIndex}
            lang={mentionLang}
            onHover={setActiveIndex}
            onPick={pickOption}
          />
        )}
      </div>

      {referencedTokens.length > 0 && (
        <div className="flex flex-wrap items-center gap-1 text-[10px]">
          <span className="text-zinc-500">已引用：</span>
          {referencedTokens.map((item) => (
            <span
              key={item.raw}
              title={item.attached && item.label ? `已关联：${item.label}` : '当前右侧未挂载此参考素材'}
              className={cn(
                'inline-flex max-w-[200px] items-center gap-1 rounded border px-1.5 py-px leading-tight',
                referenceTokenBadgeClass(item.category, item.attached),
              )}
            >
              <span className="shrink-0 font-mono font-medium">{item.raw}</span>
              <span className="truncate opacity-80">
                {item.attached && item.label ? item.label : '未关联'}
              </span>
            </span>
          ))}
        </div>
      )}
    </div>
  )
}

type MentionInputProps = Omit<ComponentProps<'input'>, 'value' | 'onChange'> & MentionSupportProps & {
  inputRef?: RefObject<HTMLInputElement | null>
  value: string
  onValueChange: (nextValue: string) => void
  onSubmitEnter?: () => void
}

/** 支持输入 @ 呼出视频参考素材联想浮层的单行输入框（供 AI 引导关键词栏使用）。 */
export function MentionInput({
  inputRef,
  value,
  onValueChange,
  mentionOptions = [],
  mentionLang = 'ZH',
  onSelectMention,
  onSubmitEnter,
  className,
  disabled,
  onKeyDown,
  onClick,
  onKeyUp,
  onBlur,
  ...rest
}: MentionInputProps) {
  const internalRef = useRef<HTMLInputElement>(null)
  const resolvedRef = inputRef ?? internalRef
  const {
    activeMatch,
    filteredOptions,
    activeIndex,
    setActiveIndex,
    syncFromElement,
    handleKeyDown,
    pickOption,
    close,
  } = useMentionController({
    inputRef: resolvedRef,
    value,
    disabled: Boolean(disabled),
    mentionOptions,
    mentionLang,
    onValueChange,
    onSelectMention,
  })

  return (
    <div className="relative min-w-0 flex-1">
      <input
        ref={resolvedRef}
        value={value}
        disabled={disabled}
        onChange={(event: ChangeEvent<HTMLInputElement>) => {
          onValueChange(event.target.value)
          syncFromElement(event.target.value, event.target.selectionStart ?? event.target.value.length)
        }}
        onClick={(event) => {
          syncFromElement(event.currentTarget.value, event.currentTarget.selectionStart ?? 0)
          onClick?.(event)
        }}
        onKeyUp={(event) => {
          if (!['ArrowDown', 'ArrowUp', 'Enter', 'Tab', 'Escape'].includes(event.key)) {
            syncFromElement(event.currentTarget.value, event.currentTarget.selectionStart ?? 0)
          }
          onKeyUp?.(event)
        }}
        onKeyDown={(event) => {
          if (handleKeyDown(event)) return
          if (event.key === 'Enter' && !event.shiftKey && onSubmitEnter) {
            if (event.nativeEvent.isComposing || event.keyCode === 229) return
            event.preventDefault()
            event.stopPropagation()
            onSubmitEnter()
            return
          }
          onKeyDown?.(event)
        }}
        onBlur={(event) => {
          close()
          onBlur?.(event)
        }}
        className={className}
        {...rest}
      />

      {activeMatch && (
        <MentionPopover
          options={filteredOptions}
          activeIndex={activeIndex}
          lang={mentionLang}
          onHover={setActiveIndex}
          onPick={pickOption}
        />
      )}
    </div>
  )
}

function useMentionController<T extends HTMLTextAreaElement | HTMLInputElement>({
  inputRef,
  value,
  disabled,
  mentionOptions,
  mentionLang,
  onValueChange,
  onSelectMention,
}: {
  inputRef: RefObject<T | null>
  value: string
  disabled: boolean
  mentionOptions: VideoMentionOption[]
  mentionLang: PromptLanguage
  onValueChange: (nextValue: string) => void
  onSelectMention?: (option: VideoMentionOption, lang: PromptLanguage) => string | null
}) {
  const [activeMatch, setActiveMatch] = useState<ActiveMentionMatch | null>(null)
  const [activeIndex, setActiveIndex] = useState(0)

  const enabled = !disabled && mentionOptions.length > 0

  const filteredOptions = useMemo(
    () => (activeMatch && enabled ? filterVideoMentionOptions(mentionOptions, activeMatch.query) : []),
    [activeMatch, enabled, mentionOptions],
  )

  useEffect(() => {
    setActiveIndex(0)
  }, [activeMatch?.query, filteredOptions.length])

  useEffect(() => {
    if (!enabled) setActiveMatch(null)
  }, [enabled])

  const syncFromElement = (nextText: string, cursorPos: number) => {
    if (!enabled) {
      setActiveMatch(null)
      return
    }
    setActiveMatch(findActiveMentionQuery(nextText, cursorPos))
  }

  const pickOption = (option: VideoMentionOption) => {
    if (!activeMatch) return
    const resolvedToken = onSelectMention
      ? onSelectMention(option, mentionLang)
      : (mentionLang === 'ZH' ? option.tokenZh : option.tokenEn)
    setActiveMatch(null)
    if (!resolvedToken) return
    const { nextText, nextCursor } = insertMentionToken(value, activeMatch.start, activeMatch.end, resolvedToken)
    onValueChange(nextText)
    window.requestAnimationFrame(() => {
      const el = inputRef.current
      if (!el) return
      el.focus()
      el.setSelectionRange(nextCursor, nextCursor)
    })
  }

  const handleKeyDown = (event: KeyboardEvent<T>): boolean => {
    if (!activeMatch || !enabled) return false
    if (event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
      setActiveMatch(null)
      return true
    }
    if (filteredOptions.length === 0) return false
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      setActiveIndex((prev) => (prev + 1) % filteredOptions.length)
      return true
    }
    if (event.key === 'ArrowUp') {
      event.preventDefault()
      setActiveIndex((prev) => (prev - 1 + filteredOptions.length) % filteredOptions.length)
      return true
    }
    if (event.key === 'Enter' || event.key === 'Tab') {
      if (event.nativeEvent.isComposing || event.keyCode === 229) return false
      event.preventDefault()
      event.stopPropagation()
      const chosen = filteredOptions[Math.min(activeIndex, filteredOptions.length - 1)]
      if (chosen) pickOption(chosen)
      return true
    }
    return false
  }

  return {
    activeMatch: enabled ? activeMatch : null,
    filteredOptions,
    activeIndex,
    setActiveIndex,
    syncFromElement,
    handleKeyDown,
    pickOption,
    close: () => setActiveMatch(null),
  }
}

function MentionPopover({
  options,
  activeIndex,
  lang,
  onHover,
  onPick,
}: {
  options: VideoMentionOption[]
  activeIndex: number
  lang: PromptLanguage
  onHover: (index: number) => void
  onPick: (option: VideoMentionOption) => void
}) {
  const boundOptions = options.filter((item) => item.attached)
  const attachableOptions = options.filter((item) => !item.attached)

  return (
    <div
      role="listbox"
      aria-label="关联视频参考素材"
      className="animate-studio-popover absolute left-0 top-full z-50 mt-1.5 w-full min-w-[260px] max-w-md overflow-hidden rounded-xl border border-white/[0.14] bg-[#16161b] shadow-[0_14px_36px_rgba(0,0,0,0.75)]"
    >
      <div className="flex items-center justify-between border-b border-white/[0.07] bg-[#121216] px-2.5 py-1.5 text-[10px] text-zinc-400">
        <span className="inline-flex items-center gap-1">
          <AtSign className="h-3 w-3 text-zinc-400" aria-hidden="true" />
          <span>关联参考素材 / 首尾帧 / 章节资产</span>
        </span>
        <span className="text-zinc-500">↑↓ 选择 · Enter 确认</span>
      </div>

      {options.length === 0 ? (
        <p className="px-3 py-3 text-center text-[11px] text-zinc-500">未匹配到参考素材</p>
      ) : (
        <div className="max-h-60 overflow-y-auto p-1">
          {boundOptions.length > 0 && (
            <div className="mb-1">
              <div className="px-2 py-1 text-[10px] font-medium text-zinc-500">已绑定素材</div>
              {boundOptions.map((option) => {
                const flatIndex = options.indexOf(option)
                return (
                  <MentionOptionRow
                    key={option.id}
                    option={option}
                    lang={lang}
                    active={flatIndex === activeIndex}
                    onHover={() => onHover(flatIndex)}
                    onPick={() => onPick(option)}
                  />
                )
              })}
            </div>
          )}

          {attachableOptions.length > 0 && (
            <div>
              <div className="px-2 py-1 text-[10px] font-medium text-zinc-500">
                章节资产 / 镜头图（选中自动加入参考图）
              </div>
              {attachableOptions.map((option) => {
                const flatIndex = options.indexOf(option)
                return (
                  <MentionOptionRow
                    key={option.id}
                    option={option}
                    lang={lang}
                    active={flatIndex === activeIndex}
                    onHover={() => onHover(flatIndex)}
                    onPick={() => onPick(option)}
                  />
                )
              })}
            </div>
          )}
        </div>
      )}
    </div>
  )
}

function MentionOptionRow({
  option,
  lang,
  active,
  onHover,
  onPick,
}: {
  option: VideoMentionOption
  lang: PromptLanguage
  active: boolean
  onHover: () => void
  onPick: () => void
}) {
  const token = lang === 'ZH' ? option.tokenZh : option.tokenEn
  return (
    <button
      type="button"
      role="option"
      aria-selected={active}
      onMouseEnter={onHover}
      onMouseDown={(event) => {
        event.preventDefault()
        onPick()
      }}
      className={cn(
        'flex w-full cursor-pointer items-center gap-2 rounded-lg px-2 py-1.5 text-left transition-colors',
        active ? 'bg-white/[0.1] text-white' : 'text-zinc-200 hover:bg-white/[0.06]',
      )}
    >
      {option.previewUrl ? (
        <img
          src={resolveMediaUrl(option.previewUrl)}
          alt=""
          className="h-7 w-9 shrink-0 rounded border border-white/[0.08] object-cover"
        />
      ) : (
        <span className="flex h-7 w-9 shrink-0 items-center justify-center rounded border border-white/[0.08] bg-white/[0.04] text-zinc-400">
          {option.kind === 'AUDIO' ? (
            <Music className="h-3.5 w-3.5" aria-hidden="true" />
          ) : option.kind === 'FIRST_FRAME' || option.kind === 'LAST_FRAME' ? (
            <Film className="h-3.5 w-3.5" aria-hidden="true" />
          ) : (
            <ImageIcon className="h-3.5 w-3.5" aria-hidden="true" />
          )}
        </span>
      )}

      <div className="min-w-0 flex-1">
        <div className="flex items-center gap-1.5">
          <span
            className={cn(
              'shrink-0 rounded px-1.5 py-0.5 font-mono text-[10px] font-medium',
              option.attached
                ? 'bg-white/[0.12] text-zinc-100'
                : 'inline-flex items-center gap-0.5 border border-dashed border-white/[0.2] bg-white/[0.04] text-zinc-300',
            )}
          >
            {!option.attached && <Plus className="h-2.5 w-2.5" aria-hidden="true" />}
            <span>{option.attached ? token : (lang === 'ZH' ? '关联参考图' : 'Attach @Picture')}</span>
          </span>
          <span className="truncate text-[11px] font-medium">{option.label}</span>
        </div>
        <p className="truncate text-[10px] text-zinc-500">{option.subtitle}</p>
      </div>
    </button>
  )
}
