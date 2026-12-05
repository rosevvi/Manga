import { useState, type FormEvent } from 'react'
import { toast } from '@/stores/toastStore'
import { ASSET_DETAILS, type ChapterAssetView } from './scriptChapterAssetImages'
import WorkspaceSelect, { type WorkspaceSelectOption } from './WorkspaceSelect'
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { Label } from '@/components/ui/label'
import { cn } from '@/lib/utils'

interface ChapterAssetEditorProps {
  category: { value: string; kind: string; label: string }
  asset?: ChapterAssetView | null
  loadAvailable: () => Promise<WorkspaceSelectOption<number>[]>
  onSave: (fields: Record<string, string>) => Promise<void>
  onAttach: (id: number | string) => Promise<void>
  onClose: () => void
}

/** 新建项目资产、编辑资料或选取已有资产加入当前章节（shadcn Dialog + Obsidian 风格）。 */
export default function ChapterAssetEditor({
  category,
  asset,
  loadAvailable,
  onSave,
  onAttach,
  onClose,
}: ChapterAssetEditorProps) {
  const [fields, setFields] = useState<Record<string, string>>(() => ({ ...(asset?.fields as Record<string, string>) }))
  const [mode, setMode] = useState<'new' | 'existing'>('new')
  const [available, setAvailable] = useState<WorkspaceSelectOption<number>[] | null>(null)
  const [selected, setSelected] = useState<string | number>('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const existing = mode === 'existing'

  const close = () => {
    if (!busy) onClose()
  }

  const chooseExisting = async () => {
    setMode('existing')
    if (available) return
    setError('')
    try {
      setAvailable(await loadAvailable())
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message)
      setAvailable([])
    }
  }

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (busy) return
    setBusy(true)
    setError('')
    try {
      if (existing) await onAttach(selected)
      else await onSave(fields)
      onClose()
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, '保存资产失败')
    } finally {
      setBusy(false)
    }
  }

  const renderField = ([key, label, limit]: [string, string, number], multiline = false) => (
    <div key={key} className="space-y-1.5">
      <Label>{label}</Label>
      {multiline ? (
        <Textarea
          aria-label={label}
          rows={3}
          maxLength={limit}
          value={fields[key] || ''}
          onChange={(event) => setFields({ ...fields, [key]: event.target.value })}
        />
      ) : (
        <Input
          aria-label={label}
          required={key === 'displayName'}
          maxLength={limit}
          value={fields[key] || ''}
          onChange={(event) => setFields({ ...fields, [key]: event.target.value })}
        />
      )}
    </div>
  )

  return (
    <Dialog open onOpenChange={(open) => { if (!open) close() }}>
      <DialogContent closeLabel="关闭资产编辑" className="max-w-[520px] p-6">
        <form onSubmit={submit} className="space-y-4">
          <DialogHeader className="border-b border-white/[0.08] pb-3">
            <DialogTitle>{asset ? '编辑' : '添加'}{category.label}</DialogTitle>
          </DialogHeader>

          {!asset && (
            <div
              role="group"
              aria-label="资产来源"
              className="inline-flex gap-1 rounded-xl border border-white/[0.08] bg-[#0b0b0d] p-1"
            >
              <button
                type="button"
                aria-pressed={!existing}
                onClick={() => { setMode('new'); setError('') }}
                className={cn(
                  'h-7 cursor-pointer rounded-lg px-3 text-xs font-medium transition-colors',
                  !existing ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
                )}
              >
                新建资产
              </button>
              <button
                type="button"
                aria-pressed={existing}
                onClick={() => { void chooseExisting() }}
                className={cn(
                  'h-7 cursor-pointer rounded-lg px-3 text-xs font-medium transition-colors',
                  existing ? 'bg-white text-zinc-950' : 'text-zinc-400 hover:text-zinc-100',
                )}
              >
                选择已有资产
              </button>
            </div>
          )}

          {existing ? (
            <div className="space-y-1.5">
              <Label>项目{category.label}</Label>
              {available?.length ? (
                <WorkspaceSelect
                  label={`项目${category.label}`}
                  options={available}
                  value={selected}
                  onChange={setSelected}
                />
              ) : (
                <p className="py-4 text-xs text-zinc-500">
                  {available ? '暂无可加入本章的资产' : '正在读取资产…'}
                </p>
              )}
            </div>
          ) : (
            <div className="space-y-3">
              {renderField(['displayName', '资产名称', 120])}
              {renderField(['overview', '资产概述', 2000], true)}
              {(ASSET_DETAILS[category.value] || []).map((field) => renderField(field))}
            </div>
          )}

          {error && (
            <p role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
              {error}
            </p>
          )}

          <DialogFooter className="border-t border-white/[0.08] pt-3.5">
            <Button variant="secondary" disabled={busy} onClick={close}>取消</Button>
            <Button
              type="submit"
              disabled={busy || (existing ? !selected : !fields.displayName?.trim())}
            >
              {busy ? '保存中…' : existing ? '加入章节' : '保存资料'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
