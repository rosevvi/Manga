import type { ComponentType } from 'react'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
} from '@/components/ui/select'
import { cn } from '@/lib/utils'

const EMPTY_VALUE_SENTINEL = '__MANGA_SELECT_EMPTY__'

export interface WorkspaceSelectOption<T = string | number> {
  value: T
  label: string
  description?: string
  icon?: ComponentType<{ size?: number; className?: string; 'aria-hidden'?: boolean }>
  danger?: boolean
}

export interface WorkspaceSelectProps<T = string | number> {
  value: T
  options: WorkspaceSelectOption<T>[]
  onChange: (value: T) => void
  label?: string
  disabled?: boolean
  placeholder?: string
  className?: string
}

function encodeValue(value: unknown): string {
  const text = value === null || value === undefined ? '' : String(value)
  return text === '' ? EMPTY_VALUE_SENTINEL : text
}

/** 共用深色主题选择器（基于 shadcn Select / Radix UI），完整保留 combobox/option 无障碍契约。 */
export default function WorkspaceSelect<T = string | number>({
  value,
  options,
  onChange,
  label,
  disabled,
  placeholder = '请选择',
  className,
}: WorkspaceSelectProps<T>) {
  const selected = options.find((option) => String(option.value) === String(value))
  const SelectedIcon = selected?.icon

  return (
    <div className={cn('workbench-select w-full', className)}>
      <Select
        value={selected ? encodeValue(selected.value) : ''}
        disabled={disabled}
        onValueChange={(nextEncoded) => {
          const match = options.find((option) => encodeValue(option.value) === nextEncoded)
          if (match) onChange(match.value)
        }}
      >
        <SelectTrigger
          aria-label={label}
          data-danger={selected?.danger || undefined}
          className={cn(
            'h-9 w-full justify-between text-left',
            selected?.danger && 'border-danger/40 text-danger',
          )}
        >
          <span className="inline-flex min-w-0 items-center gap-2 truncate">
            {SelectedIcon && <SelectedIcon size={14} aria-hidden />}
            <span className="truncate">{selected?.label || placeholder}</span>
          </span>
        </SelectTrigger>

        <SelectContent aria-label={label}>
          {options.length === 0 ? (
            <div className="px-2.5 py-2 text-xs text-muted-foreground">暂无可用选项</div>
          ) : (
            options.map((option) => {
              const OptionIcon = option.icon
              return (
                <SelectItem
                  key={encodeValue(option.value)}
                  value={encodeValue(option.value)}
                  data-danger={option.danger || undefined}
                  className={cn(option.danger && 'text-danger focus:text-danger')}
                >
                  <span className="flex items-start gap-2">
                    {OptionIcon && <OptionIcon size={15} className="mt-0.5 shrink-0" aria-hidden />}
                    <span className="flex min-w-0 flex-col">
                      <span className="leading-snug">{option.label}</span>
                      {option.description && (
                        <small className="mt-0.5 text-[11px] font-normal text-muted-foreground">
                          {option.description}
                        </small>
                      )}
                    </span>
                  </span>
                </SelectItem>
              )
            })
          )}
        </SelectContent>
      </Select>
    </div>
  )
}
