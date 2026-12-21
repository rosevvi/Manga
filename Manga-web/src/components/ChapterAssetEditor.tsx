import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { CheckCircle2, LoaderCircle, Sparkles, X } from 'lucide-react'
import {
  generatePromptDraft,
  PROMPT_DRAFT_FIELD,
  PROMPT_USER_INSTRUCTION_MAX_LENGTH,
} from '@/api/promptDraftApi'
import { getErrorMessage, isAbortError } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import { SCENE_SPATIAL_RELATION_MAX_LENGTH } from '@/types/worldVisualBible'
import {
  buildPromptDraftPayload,
  resolvePromptInstructionPlaceholder,
} from './promptDraftInstruction'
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
  accessToken?: string
  projectId?: number | string
  chapterId?: number | string
  autoEnhance?: boolean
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
  accessToken,
  projectId,
  chapterId,
  autoEnhance = false,
  parentSceneOptions = [],
  loadAvailable,
  onSave,
  onAttach,
  onClose,
}: ChapterAssetEditorProps) {
  const [fields, setFields] = useState<Record<string, string>>(() => {
    const raw = (asset?.fields ?? {}) as Record<string, unknown>
    const result: Record<string, string> = {}
    for (const [key, val] of Object.entries(raw)) {
      if (typeof val === 'string') result[key] = val
    }
    return result
  })
  const [parentAssetId, setParentAssetId] = useState<string>(() =>
    asset?.parentAssetId != null ? String(asset.parentAssetId) : '',
  )
  const [mode, setMode] = useState<'new' | 'existing'>('new')
  const [available, setAvailable] = useState<WorkspaceSelectOption<number>[] | null>(null)
  const [selected, setSelected] = useState<string | number>('')
  const [busy, setBusy] = useState(false)
  const [enhancing, setEnhancing] = useState(false)
  const [guidance, setGuidance] = useState('')
  const [enhancedNotice, setEnhancedNotice] = useState(false)
  const [error, setError] = useState('')
  const enhanceAbortRef = useRef<AbortController | null>(null)
  const existing = mode === 'existing'
  const canEnhance = Boolean(asset?.id && accessToken && projectId != null)

  const cancelEnhance = useCallback(() => {
    enhanceAbortRef.current?.abort()
    enhanceAbortRef.current = null
    setEnhancing(false)
  }, [])

  useEffect(() => () => {
    enhanceAbortRef.current?.abort()
    enhanceAbortRef.current = null
  }, [])

  const runEnhance = useCallback(async (instructionOverride?: string) => {
    if (!canEnhance || !asset?.id || !accessToken || projectId == null || enhancing || busy) return
    enhanceAbortRef.current?.abort()
    const controller = new AbortController()
    enhanceAbortRef.current = controller
    setEnhancing(true)
    setEnhancedNotice(false)
    setError('')
    try {
      const payload = buildPromptDraftPayload(
        {
          field: PROMPT_DRAFT_FIELD.ASSET_PROFILE,
          chapterId: chapterId ?? undefined,
          assetId: asset.id,
        },
        instructionOverride ?? guidance,
      )
      const result = await generatePromptDraft(accessToken, projectId, payload, controller.signal)
      if (controller.signal.aborted) return
      if (result.status !== 'COMPLETED' || !result.value) {
        throw new Error(result.errorMessage || '美术概念设计师未能生成有效设定，请重试。')
      }
      const parsed = JSON.parse(result.value) as Record<string, unknown>
      const allowedLimits = new Map<string, number>([
        ['overview', 2000],
        ...(ASSET_DETAILS[category.value] || []).map(([key, , limit]): [string, number] => [key, limit]),
      ])
      setFields((prev) => {
        const next = { ...prev }
        for (const [key, limit] of allowedLimits) {
          const raw = parsed[key]
          if (typeof raw === 'string' && raw.trim()) {
            next[key] = raw.trim().slice(0, limit)
          }
        }
        return next
      })
      setEnhancedNotice(true)
      toast.success('已生成优化后的视觉概念设定，确认后请点击「保存资料」。', '美术概念设计师')
    } catch (failure: unknown) {
      if (isAbortError(failure, controller.signal)) return
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message, 'AI 优化设定失败')
    } finally {
      if (enhanceAbortRef.current === controller) {
        enhanceAbortRef.current = null
      }
      setEnhancing(false)
    }
  }, [accessToken, asset?.id, busy, canEnhance, category.value, chapterId, enhancing, guidance, projectId])

  useEffect(() => {
    if (!autoEnhance || !canEnhance) return undefined
    const timer = window.setTimeout(() => {
      void runEnhance('')
    }, 0)
    return () => {
      window.clearTimeout(timer)
    }
    // 仅在弹窗以 autoEnhance 模式打开同一资产时自动触发一次
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [autoEnhance, asset?.id])

  const close = () => {
    if (busy) return
    cancelEnhance()
    onClose()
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
    if (busy || enhancing) return
    setBusy(true)
    setError('')
    try {
      if (existing) await onAttach(selected)
      else {
        const payload: Record<string, unknown> = { ...fields }
        if (category.kind === 'SCENE') {
          payload.parentAssetId = parentAssetId ? Number(parentAssetId) : null
          payload.spatialRelation = fields.spatialRelation || ''
        }
        await onSave(payload)
      }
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
            disabled={enhancing}
            value={currentValue}
            onChange={(event) => setFields({ ...fields, [key]: event.target.value })}
          />
        ) : (
          <Input
            aria-label={label}
            required={key === 'displayName'}
            maxLength={limit}
            disabled={enhancing}
            value={currentValue}
            onChange={(event) => setFields({ ...fields, [key]: event.target.value })}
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
          if (enhancing || enhancedNotice) event.preventDefault()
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

          {canEnhance && (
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
                  自动对齐项目画风、章节原文并避开已有资产撞脸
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
                {enhancing ? (
                  <Button
                    type="button"
                    variant="secondary"
                    size="sm"
                    onClick={cancelEnhance}
                    className="h-8 shrink-0 border-white/[0.12] bg-white/[0.06] px-3 text-xs text-zinc-200 hover:bg-white/[0.12]"
                  >
                    <LoaderCircle size={13} className="animate-spin text-indigo-300" aria-hidden="true" />
                    <span>优化中…</span>
                    <X size={12} className="ml-0.5 text-zinc-400" aria-hidden="true" />
                  </Button>
                ) : (
                  <Button
                    type="button"
                    variant="secondary"
                    size="sm"
                    disabled={busy}
                    onClick={() => { void runEnhance() }}
                    className="h-8 shrink-0 border-indigo-400/30 bg-indigo-500/20 px-3 text-xs text-indigo-100 hover:bg-indigo-500/30 hover:text-white"
                  >
                    <Sparkles size={13} aria-hidden="true" />
                    <span>AI 优化设定</span>
                  </Button>
                )}
              </div>
              {enhancedNotice && (
                <p className="flex items-center gap-1.5 text-[11px] text-emerald-300">
                  <CheckCircle2 size={13} aria-hidden="true" className="shrink-0" />
                  <span>已由「美术概念设计师」深化视觉设定，可微调后点击「保存资料」生效。</span>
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
                      value={parentAssetId}
                      disabled={enhancing}
                      options={[
                        { value: '', label: '无（独立 / 顶层母场景）' },
                        ...parentSceneOptions.filter((opt) => !asset?.id || opt.value !== String(asset.id)),
                      ]}
                      onChange={(value) => setParentAssetId(String(value))}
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
            <Button variant="secondary" disabled={busy} onClick={close}>取消</Button>
            <Button
              type="submit"
              disabled={busy || enhancing || (existing ? !selected : !fields.displayName?.trim())}
              className={enhancedNotice ? 'bg-indigo-500 text-white hover:bg-indigo-400' : undefined}
            >
              {busy ? '保存中…' : existing ? '加入章节' : enhancedNotice ? '保存优化后的资料' : '保存资料'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
