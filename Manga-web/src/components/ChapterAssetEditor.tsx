import { useState, type FormEvent } from 'react'
import { CheckCircle2, LoaderCircle, Sparkles } from 'lucide-react'
import {
  PROMPT_DRAFT_FIELD,
  PROMPT_USER_INSTRUCTION_MAX_LENGTH,
} from '@/api/promptDraftApi'
import { getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import { SCENE_SPATIAL_RELATION_MAX_LENGTH } from '@/types/worldVisualBible'
import { resolvePromptInstructionPlaceholder } from './promptDraftInstruction'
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
  enhancing: boolean
  onEnhance: (asset: ChapterAssetView, guidance: string) => Promise<boolean>
  /** 仅场景编辑时传入的同项目候选母场景列表。 */
  parentSceneOptions?: WorkspaceSelectOption<string>[]
  loadAvailable: () => Promise<WorkspaceSelectOption<number>[]>
  onSave: (fields: Record<string, unknown>) => Promise<void>
  onAttach: (id: number | string) => Promise<void>
  onClose: () => void
}

/** 新建项目资产、编辑资料、AI 美术概念深化或选取已有资产加入当前章节（shadcn Dialog + Obsidian 风格）。 */
export default function ChapterAssetEditor({
  category,
  asset,
  enhancing,
  onEnhance,
  parentSceneOptions = [],
  loadAvailable,
  onSave,
  onAttach,
  onClose,
}: ChapterAssetEditorProps) {
  const [changes, setChanges] = useState<Record<string, string>>({})
  const fields = { ...asset?.fields, ...changes }
  const dirty = Object.keys(changes).length > 0
  const [mode, setMode] = useState<'new' | 'existing'>('new')
  const [available, setAvailable] = useState<WorkspaceSelectOption<number>[] | null>(null)
  const [selected, setSelected] = useState<string | number>('')
  const [busy, setBusy] = useState(false)
  const [guidance, setGuidance] = useState('')
  const [enhancedNotice, setEnhancedNotice] = useState(false)
  const [error, setError] = useState('')
  const existing = mode === 'existing'
  const saved = enhancedNotice && !dirty

  const payload = () => category.kind === 'SCENE'
    ? { ...fields, parentAssetId: Number(fields.parentAssetId) || null, spatialRelation: fields.spatialRelation || '' }
    : fields

  const runEnhance = async () => {
    if (!asset || enhancing || busy || !fields.displayName?.trim()) return
    setEnhancedNotice(false)
    setError('')
    if (dirty) {
      setBusy(true)
      try {
        await onSave(payload())
        setChanges({})
      } catch (failure) {
        setError(getErrorMessage(failure))
        return
      } finally {
        setBusy(false)
      }
    }
    setEnhancedNotice(await onEnhance(asset, guidance))
  }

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
    if (busy || enhancing || saved) return
    setBusy(true)
    setError('')
    try {
      if (existing) await onAttach(selected)
      else await onSave(payload())
      onClose()
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, '保存资产失败')
    } finally {
      setBusy(false)
    }
  }

  const renderField = ([key, label, limit]: [string, string, number], forceMultiline = false) => {
    const multiline = forceMultiline || limit >= 300
    const currentValue = fields[key] || ''
    return (
      <div key={key} className="space-y-1.5">
        <div className="flex items-center justify-between gap-2">
          <Label>{label}</Label>
          {multiline && (
            <span className="text-[10px] tabular-nums text-zinc-500">
              {currentValue.length}/{limit}
            </span>
          )}
        </div>
        {multiline ? (
          <Textarea
            aria-label={label}
            rows={limit >= 800 ? 4 : 2}
            maxLength={limit}
            disabled={enhancing || busy}
            value={currentValue}
            onChange={(event) => setChanges({ ...changes, [key]: event.target.value })}
          />
        ) : (
          <Input
            aria-label={label}
            required={key === 'displayName'}
            maxLength={limit}
            disabled={enhancing || busy}
            value={currentValue}
            onChange={(event) => setChanges({ ...changes, [key]: event.target.value })}
          />
        )}
      </div>
    )
  }

  return (
    <Dialog open onOpenChange={(open) => { if (!open) close() }}>
      <DialogContent
        closeLabel="关闭资产编辑"
        onInteractOutside={(event) => {
          if (dirty || enhancing) event.preventDefault()
        }}
        className="flex max-h-[88dvh] max-w-[600px] flex-col gap-0 overflow-hidden p-0"
      >
        <form onSubmit={submit} className="flex min-h-0 flex-1 flex-col overflow-hidden">
          <DialogHeader className="shrink-0 border-b border-white/[0.08] px-6 py-4 pr-12">
            <DialogTitle>{asset ? '编辑' : '添加'}{category.label}</DialogTitle>
          </DialogHeader>

          <div className="min-h-0 flex-1 space-y-4 overflow-y-auto px-6 py-4">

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

          {asset && (
            <section
              aria-label="AI 美术概念优化"
              className="space-y-2 rounded-xl border border-indigo-400/20 bg-indigo-500/[0.06] p-3"
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-1.5 text-xs font-medium text-indigo-200">
                  <Sparkles size={13} aria-hidden="true" className="text-indigo-300" />
                  <span>美术概念设计师 · AI 优化设定</span>
                </div>
                <span className="text-[11px] text-zinc-400">
                  {enhancing ? '可关闭窗口，优化完成后自动保存' : dirty ? '将先保存当前修改，再优化并自动保存' : '优化完成后自动保存'}
                </span>
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <Input
                  aria-label="美术概念优化引导词"
                  value={guidance}
                  disabled={enhancing || busy}
                  maxLength={PROMPT_USER_INSTRUCTION_MAX_LENGTH}
                  placeholder={resolvePromptInstructionPlaceholder(PROMPT_DRAFT_FIELD.ASSET_PROFILE, category.kind)}
                  onChange={(event) => setGuidance(event.target.value)}
                  onKeyDown={(event) => {
                    if (event.key === 'Enter') {
                      event.preventDefault()
                      void runEnhance()
                    }
                  }}
                  className="h-8 min-w-[200px] flex-1 border-white/[0.1] bg-[#0b0b0d]/90 text-xs placeholder:text-zinc-500"
                />
                <Button
                  type="button"
                  variant="secondary"
                  size="sm"
                  disabled={busy || enhancing || !fields.displayName?.trim()}
                  onClick={() => { void runEnhance() }}
                  className="h-8 shrink-0 border-indigo-400/30 bg-indigo-500/20 px-3 text-xs text-indigo-100 hover:bg-indigo-500/30 hover:text-white"
                >
                  {enhancing
                    ? <LoaderCircle size={13} className="animate-spin text-indigo-300" aria-hidden="true" />
                    : <Sparkles size={13} aria-hidden="true" />}
                  <span>{enhancing ? '优化中…' : 'AI 优化设定'}</span>
                </Button>
              </div>
              {saved && (
                <p className="flex items-center gap-1.5 text-[11px] text-emerald-300">
                  <CheckCircle2 size={13} aria-hidden="true" className="shrink-0" />
                  <span>优化后的设定已自动保存。</span>
                </p>
              )}
            </section>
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
              {category.kind === 'SCENE' && (
                <div className="space-y-3 border-t border-white/[0.07] pt-3">
                  <div className="space-y-1.5">
                    <Label>归属母场景（用于同区域联动）</Label>
                    <WorkspaceSelect
                      label="归属母场景"
                      value={String(fields.parentAssetId ?? '')}
                      disabled={enhancing || busy}
                      options={[
                        { value: '', label: '无（独立 / 顶层母场景）' },
                        ...parentSceneOptions.filter((opt) => !asset?.id || opt.value !== String(asset.id)),
                      ]}
                      onChange={(value) => setChanges({ ...changes, parentAssetId: String(value) })}
                    />
                  </div>
                  {renderField(['spatialRelation', '空间方位与视觉呼应', SCENE_SPATIAL_RELATION_MAX_LENGTH], true)}
                </div>
              )}
            </div>
          )}

          {error && (
            <p role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
              {error}
            </p>
          )}
          </div>

          <DialogFooter className="shrink-0 border-t border-white/[0.08] bg-[#111113] px-6 py-3.5">
            <Button variant="secondary" disabled={busy} onClick={close}>{enhancing || saved ? '关闭' : '取消'}</Button>
            {!saved && !enhancing && (
              <Button type="submit" disabled={busy || (existing ? !selected : !fields.displayName?.trim())}>
                {busy ? '保存中…' : existing ? '加入章节' : '保存资料'}
              </Button>
            )}
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
