import { clsx, type ClassValue } from 'clsx'
import { twMerge } from 'tailwind-merge'

/** 合并并去重 Tailwind 类名，供 shadcn/ui 与业务组件共用。 */
export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs))
}
