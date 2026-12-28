import { lazy, Suspense, useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Check, Copy, FileText, Maximize2, Save } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogTitle, DialogTrigger } from '@/components/ui/dialog'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'
import { toast } from '@/stores/toastStore'

const PROMPT_LIMIT = 24000
const COPY_FEEDBACK_MS = 1600
const Markdown = lazy(async () => ({ default: (await import('@ant-design/x-markdown')).XMarkdown }))

// 提示词里的链接和图片均为示例文本，阅读时不请求外部资源。
const literal = ({ raw }: { raw: string }) => raw.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;')
const markdownConfig = { breaks: true, renderer: { link: literal, image: literal } }

interface AdminAgentPromptProps {
  formId: string
  agentName: string
  value: string
  canEdit: boolean
  busy: boolean
  unsaved: boolean
  onChange: (value: string) => void
}

export default function AdminAgentPrompt({ formId, agentName, value, canEdit, busy, unsaved, onChange }: AdminAgentPromptProps) {
  const { t } = useTranslation()
  const [source, setSource] = useState(canEdit)
  const [copied, setCopied] = useState(false)
  const timer = useRef<number>(undefined)
  const title = t('adminAgents.config.systemPrompt')

  useEffect(() => () => window.clearTimeout(timer.current), [])

  const copyPrompt = async () => {
    try {
      await navigator.clipboard.writeText(value)
      setCopied(true)
      window.clearTimeout(timer.current)
      timer.current = window.setTimeout(() => setCopied(false), COPY_FEEDBACK_MS)
    } catch {
      toast.error(t('adminAgents.config.copyFailed'))
    }
  }

  const controls = (
    <>
      <div className="inline-flex rounded-lg border border-white/[0.08] bg-zinc-950 p-0.5">
        <Button size="sm" className="h-6" variant={source ? 'ghost' : 'default'} aria-pressed={!source}
          disabled={!value} onClick={() => setSource(false)}>
          {canEdit ? t('adminAgents.config.promptPreview') : t('adminAgents.config.promptRead')}
        </Button>
        <Button size="sm" className="h-6" variant={source ? 'default' : 'ghost'} aria-pressed={source} onClick={() => setSource(true)}>
          {canEdit ? t('common.edit') : t('adminAgents.config.promptSource')}
        </Button>
      </div>
      <Button size="sm" variant="ghost" disabled={!value} onClick={() => void copyPrompt()}>
        {copied ? <Check size={13} className="text-emerald-400" /> : <Copy size={13} />}
        {copied ? t('adminAgents.config.copied') : t('adminAgents.config.copy')}
      </Button>
    </>
  )

  const count = <span className="text-[11px] tabular-nums text-zinc-400">{value.length} / {PROMPT_LIMIT}</span>
  const body = (expanded: boolean) => source ? (
    <Textarea
      aria-label={title} required readOnly={!canEdit} disabled={busy} maxLength={PROMPT_LIMIT}
      value={value} onChange={event => onChange(event.target.value)} spellCheck={false}
      className={cn('rounded-xl bg-[#0c0c0f] p-4 text-sm leading-7 text-zinc-200 sm:p-6',
        expanded ? 'min-h-0 flex-1 resize-none' : 'h-[clamp(18rem,45dvh,32rem)]')}
    />
  ) : (
    <article aria-label={title} tabIndex={0}
      className={cn('conversation-markdown overflow-y-auto rounded-xl border border-white/[0.08] bg-[#0c0c0f] p-4 sm:p-6',
        expanded ? 'min-h-0 flex-1 sm:px-9 sm:py-7' : 'max-h-[clamp(18rem,45dvh,32rem)]')}>
      <Suspense fallback={<div className="whitespace-pre-wrap break-words text-sm leading-7">{value}</div>}>
        <Markdown content={value} config={markdownConfig} escapeRawHtml
          className={cn('[--margin-ul-ol:0_0_1em_0]! [--padding-ul-ol:0_0_0_1.5em]!',
            '[&_h1]:mt-6 [&_h1]:mb-2 [&_h1]:text-base [&_h1]:font-semibold [&_h1]:text-white',
            '[&_h2]:mt-4 [&_h2]:mb-1 [&_h2]:font-semibold [&_h2]:text-zinc-100 [&_h3]:font-medium',
            '[&_li]:marker:text-zinc-500 [&_strong]:font-semibold [&_strong]:text-zinc-50',
            '[&_pre]:rounded-lg [&_pre]:border [&_pre]:border-white/10 [&_pre]:bg-white/[0.03] [&_pre]:p-3 [&_pre]:text-[13px]',
            '[&_code]:rounded [&_code]:bg-white/[0.08] [&_pre_code]:bg-transparent',
            expanded ? 'text-[15px]/7!' : 'text-sm/6!')}
        />
      </Suspense>
    </article>
  )

  return (
    <Dialog>
      <section className="space-y-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-4 sm:p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <FileText size={15} className="text-zinc-400" />
            <h3 className="text-xs font-semibold text-zinc-200">{title}</h3>
            {count}
          </div>
          <div className="flex flex-wrap items-center gap-1">
            {controls}
            <DialogTrigger asChild>
              <Button variant="outline" size="sm"><Maximize2 size={13} />{t('adminAgents.config.promptExpand')}</Button>
            </DialogTrigger>
          </div>
        </div>
        {body(false)}
      </section>
      <DialogContent closeLabel={t('common.close')} className="flex h-[90dvh] max-w-[980px] flex-col gap-3 overflow-hidden p-4 sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-2 pr-9">
          <div className="min-w-0">
            <DialogTitle className="truncate text-base">{agentName} · {title}</DialogTitle>
            <DialogDescription>{count}</DialogDescription>
          </div>
          <div className="flex flex-wrap items-center gap-2">{controls}</div>
        </div>
        {body(true)}
        {canEdit && (
          <div className="flex items-center justify-between gap-3">
            <span className="text-xs text-zinc-400">
              {unsaved ? t('adminAgents.config.footerUnsavedHint') : t('adminAgents.config.footerSyncedHint')}
            </span>
            <Button type="submit" form={formId} disabled={!unsaved || busy || !value.trim()} size="sm">
              <Save size={13} />{t('adminAgents.header.saveDraft')}
            </Button>
          </div>
        )}
      </DialogContent>
    </Dialog>
  )
}
