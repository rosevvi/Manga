import { useCallback, useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Compass, LoaderCircle, Save, Sparkles, X } from 'lucide-react'
import { generatePromptDraft, PROMPT_DRAFT_FIELD, PROMPT_USER_INSTRUCTION_MAX_LENGTH } from '@/api/promptDraftApi'
import { getWorldVisualBible, setProjectStyleAnchor, updateWorldVisualBible } from '@/api/worldVisualBibleApi'
import { getErrorMessage, isAbortError } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import {
  WORLD_VISUAL_BIBLE_SECTION_MAX_LENGTH,
  WORLD_VISUAL_BIBLE_SECTIONS,
  type WorldVisualBible,
  type WorldVisualBibleResponse,
} from '@/types/worldVisualBible'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import AssetArtGuides from './AssetArtGuides'
import WorldVisualBibleAnchorCard from './WorldVisualBibleAnchorCard'
import WorldVisualBibleTopologySection from './WorldVisualBibleTopologySection'
import { Dialog, DialogTitle, DrawerContent } from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'

interface WorldVisualBibleDrawerProps {
  accessToken: string
  projectId: number | string
  chapterId?: number | string | null
  initialData?: WorldVisualBibleResponse | null
  onUpdated?: (next: WorldVisualBibleResponse) => void
  onClose: () => void
}

/** 项目级《世界美术圣经》、画风锚点图与场景空间拓扑管理抽屉（Obsidian 极简风格）。 */
export default function WorldVisualBibleDrawer({
  accessToken,
  projectId,
  chapterId,
  initialData,
  onUpdated,
  onClose,
}: WorldVisualBibleDrawerProps) {
  const { t } = useTranslation()
  const [snapshot, setSnapshot] = useState<WorldVisualBibleResponse | null>(initialData ?? null)
  const [form, setForm] = useState<WorldVisualBible>(() => ({ ...(initialData?.bible ?? {}) }))
  const [loading, setLoading] = useState(!initialData)
  const [saving, setSaving] = useState(false)
  const [generating, setGenerating] = useState(false)
  const [anchorBusy, setAnchorBusy] = useState(false)
  const [guidance, setGuidance] = useState('')
  const [error, setError] = useState('')

  const generateAbortRef = useRef<AbortController | null>(null)
  const onUpdatedRef = useRef(onUpdated)
  const hasInitialSnapshotRef = useRef(Boolean(initialData))

  // 将回调引用保持最新，避免父组件内联回调导致初始化副作用反复重跑
  useEffect(() => {
    onUpdatedRef.current = onUpdated
  }, [onUpdated])

  const fetchLatest = useCallback(async (silent = false, notifyParent = false) => {
    if (!silent) setLoading(true)
    setError('')
    try {
      const data = await getWorldVisualBible(accessToken, projectId)
      setSnapshot(data)
      setForm(prev => notifyParent ? { ...data.bible, guides: prev.guides } : { ...data.bible })
      if (notifyParent) {
        onUpdatedRef.current?.(data)
      }
    } catch (failure: unknown) {
      setError(getErrorMessage(failure))
    } finally {
      setLoading(false)
    }
  }, [accessToken, projectId])

  // 1. 初始化加载：仅在凭证或项目切换时拉取一次，绝不因父级重渲染覆盖用户表单或中断 AI 任务
  useEffect(() => {
    void fetchLatest(hasInitialSnapshotRef.current, false)
  }, [fetchLatest])

  // 2. 卸载清理：抽屉关闭时中止尚未返回的 AI 轮询
  useEffect(() => () => {
    generateAbortRef.current?.abort()
    generateAbortRef.current = null
  }, [])

  const handleSave = async () => {
    if (saving || generating) return
    setSaving(true)
    setError('')
    try {
      const updated = await updateWorldVisualBible(accessToken, projectId, form)
      setSnapshot(updated)
      setForm({ ...(updated.bible ?? {}) })
      onUpdatedRef.current?.(updated)
      notifyCreativeProjectChanged(projectId)
      toast.success(t('worldBible.toast.saved'))
    } catch (failure: unknown) {
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message, t('worldBible.toast.saveFailed'))
    } finally {
      setSaving(false)
    }
  }

  const handleAiGenerate = async () => {
    if (generating || saving) return
    generateAbortRef.current?.abort()
    const controller = new AbortController()
    generateAbortRef.current = controller
    setGenerating(true)
    setError('')
    try {
      const payload: Record<string, unknown> = {
        field: PROMPT_DRAFT_FIELD.WORLD_VISUAL_BIBLE,
        autoApply: true,
        ...(chapterId ? { chapterId } : {}),
        ...(guidance.trim() ? { userInstruction: guidance.trim() } : {}),
      }
      const result = await generatePromptDraft(accessToken, projectId, payload, controller.signal)
      if (controller.signal.aborted) return
      if (result.status !== 'COMPLETED' || !result.value) {
        throw new Error(result.errorMessage || t('worldBible.toast.aiEmpty'))
      }
      if (result.persisted !== true) {
        throw new Error(result.persistError || t('worldBible.toast.aiNotPersisted'))
      }
      await fetchLatest(true, true)
      notifyCreativeProjectChanged(projectId)
      setGuidance('')
      toast.success(t('worldBible.toast.aiSuccess'))
    } catch (failure: unknown) {
      if (isAbortError(failure, controller.signal)) return
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message, t('worldBible.toast.aiFailed'))
    } finally {
      if (generateAbortRef.current === controller) {
        generateAbortRef.current = null
      }
      setGenerating(false)
    }
  }

  const handleClearAnchor = async () => {
    if (anchorBusy || !snapshot?.styleAnchorVisualId) return
    setAnchorBusy(true)
    setError('')
    try {
      const updated = await setProjectStyleAnchor(accessToken, projectId, null)
      setSnapshot(updated)
      onUpdatedRef.current?.(updated)
      notifyCreativeProjectChanged(projectId)
      toast.success(t('worldBible.toast.anchorCleared'))
    } catch (failure: unknown) {
      const message = getErrorMessage(failure)
      setError(message)
      toast.error(message, t('worldBible.toast.anchorClearFailed'))
    } finally {
      setAnchorBusy(false)
    }
  }

  const busy = saving || generating || anchorBusy

  return (
    <Dialog open onOpenChange={(open) => { if (!open && !saving) onClose() }}>
      <DrawerContent hideClose className="max-w-[680px] gap-0 p-0">
        <header className="flex shrink-0 items-center justify-between gap-3 border-b border-white/[0.08] px-5 py-3.5">
          <div className="flex min-w-0 items-center gap-2">
            <span
              aria-hidden="true"
              className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-amber-400/25 bg-amber-500/12 text-amber-300"
            >
              <Compass size={15} />
            </span>
            <div className="min-w-0">
              <DialogTitle className="truncate text-[15px] font-semibold text-zinc-50">
                {t('worldBible.title')}
              </DialogTitle>
              <p className="text-[11px] text-zinc-500">{t('worldBible.subtitle')}</p>
            </div>
          </div>
          <div className="flex items-center gap-1.5">
            <Button size="sm" disabled={busy || loading} onClick={() => { void handleSave() }}>
              {saving ? <LoaderCircle size={13} className="animate-spin" /> : <Save size={13} />}
              <span>{saving ? t('worldBible.savingBtn') : t('worldBible.saveBtn')}</span>
            </Button>
            <Button variant="ghost" size="icon" aria-label={t('worldBible.closeAria')} onClick={onClose}>
              <X size={16} />
            </Button>
          </div>
        </header>

        <div className="min-h-0 flex-1 space-y-5 overflow-y-auto px-5 py-4 text-[13px]">
          {error && (
            <p role="alert" className="rounded-xl border border-red-500/30 bg-red-500/10 px-3 py-2 text-xs text-red-300">
              {error}
            </p>
          )}

          {/* 1. AI 生成与增量更新区 */}
          <section className="space-y-2 rounded-xl border border-indigo-400/20 bg-indigo-500/[0.06] p-3.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-1.5 text-xs font-medium text-indigo-200">
                <Sparkles size={13} aria-hidden="true" className="text-indigo-300" />
                <span>{t('worldBible.ai.title')}</span>
              </div>
              <span className="text-[11px] text-zinc-400">{t('worldBible.ai.hint')}</span>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Input
                aria-label={t('worldBible.ai.guidanceAria')}
                value={guidance}
                disabled={busy || loading}
                maxLength={PROMPT_USER_INSTRUCTION_MAX_LENGTH}
                placeholder={t('worldBible.ai.guidancePlaceholder')}
                onChange={(event) => setGuidance(event.target.value)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter') {
                    event.preventDefault()
                    void handleAiGenerate()
                  }
                }}
                className="h-8 min-w-[200px] flex-1 border-white/[0.1] bg-[#0b0b0d]/90 text-xs placeholder:text-zinc-500"
              />
              {generating ? (
                <Button
                  type="button"
                  variant="secondary"
                  size="sm"
                  onClick={() => {
                    generateAbortRef.current?.abort()
                    setGenerating(false)
                  }}
                  className="h-8 shrink-0 text-xs"
                >
                  <LoaderCircle size={13} className="animate-spin text-indigo-300" />
                  <span>{t('worldBible.ai.stopBtn')}</span>
                </Button>
              ) : (
                <Button
                  type="button"
                  variant="secondary"
                  size="sm"
                  disabled={busy || loading}
                  onClick={() => { void handleAiGenerate() }}
                  className="h-8 shrink-0 border-indigo-400/30 bg-indigo-500/20 text-xs text-indigo-100 hover:bg-indigo-500/30"
                >
                  <Sparkles size={13} />
                  <span>{t('worldBible.ai.generateBtn')}</span>
                </Button>
              )}
            </div>
          </section>

          {/* 2. 项目级画风锚点图 */}
          <WorldVisualBibleAnchorCard
            snapshot={snapshot}
            busy={busy}
            onClearAnchor={() => { void handleClearAnchor() }}
          />

          {/* 3. 五维世界美术圣经表单 */}
          {loading ? (
            <div className="flex items-center justify-center gap-2 py-8 text-xs text-zinc-400">
              <LoaderCircle size={15} className="animate-spin" />
              <span>{t('worldBible.loading')}</span>
            </div>
          ) : (
            <section className="space-y-3.5">
              <AssetArtGuides accessToken={accessToken} projectId={projectId} disabled={busy}
                value={form.guides} onChange={guides => setForm(prev => ({ ...prev, guides }))} />
              {WORLD_VISUAL_BIBLE_SECTIONS.map((section) => {
                const value = form[section.key] ?? ''
                return (
                  <div key={section.key} className="space-y-1.5">
                    <div className="flex items-center justify-between gap-2">
                      <Label htmlFor={`world-bible-${section.key}`} className="text-xs font-medium text-zinc-200">
                        {section.label}
                      </Label>
                      <span className="text-[10px] tabular-nums text-zinc-500">
                        {value.length}/{WORLD_VISUAL_BIBLE_SECTION_MAX_LENGTH}
                      </span>
                    </div>
                    <Textarea
                      id={`world-bible-${section.key}`}
                      rows={3}
                      disabled={busy}
                      maxLength={WORLD_VISUAL_BIBLE_SECTION_MAX_LENGTH}
                      placeholder={section.placeholder}
                      value={value}
                      onChange={(event) => setForm((prev) => ({ ...prev, [section.key]: event.target.value }))}
                      className="text-xs leading-relaxed"
                    />
                  </div>
                )
              })}
            </section>
          )}

          {/* 4. 场景空间拓扑总览 */}
          <WorldVisualBibleTopologySection scenes={snapshot?.sceneTopology ?? []} />
        </div>
      </DrawerContent>
    </Dialog>
  )
}
