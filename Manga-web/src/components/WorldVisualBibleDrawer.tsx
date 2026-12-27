import { useCallback, useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Compass, LoaderCircle, Save, X } from 'lucide-react'
import { getWorldVisualBible, setProjectStyleAnchor, updateWorldVisualBible } from '@/api/worldVisualBibleApi'
import { getErrorMessage } from '@/lib/errors'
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
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'

interface WorldVisualBibleDrawerProps {
  accessToken: string
  projectId: number | string
  initialData?: WorldVisualBibleResponse | null
  onUpdated?: (next: WorldVisualBibleResponse) => void
  onClose: () => void
}

/** 项目级《世界美术圣经》、画风锚点图与场景空间拓扑管理抽屉（Obsidian 极简风格）。 */
export default function WorldVisualBibleDrawer({
  accessToken,
  projectId,
  initialData,
  onUpdated,
  onClose,
}: WorldVisualBibleDrawerProps) {
  const { t } = useTranslation()
  const [snapshot, setSnapshot] = useState<WorldVisualBibleResponse | null>(initialData ?? null)
  const [form, setForm] = useState<WorldVisualBible>(() => ({ ...(initialData?.bible ?? {}) }))
  const [loading, setLoading] = useState(!initialData)
  const [saving, setSaving] = useState(false)
  const [anchorBusy, setAnchorBusy] = useState(false)
  const [error, setError] = useState('')

  const onUpdatedRef = useRef(onUpdated)
  const hasInitialSnapshotRef = useRef(Boolean(initialData))

  // 将回调引用保持最新，避免父组件内联回调导致初始化副作用反复重跑
  useEffect(() => {
    onUpdatedRef.current = onUpdated
  }, [onUpdated])

  const fetchLatest = useCallback(async (silent = false) => {
    if (!silent) setLoading(true)
    setError('')
    try {
      const data = await getWorldVisualBible(accessToken, projectId)
      setSnapshot(data)
      setForm({ ...data.bible })
    } catch (failure: unknown) {
      setError(getErrorMessage(failure))
    } finally {
      setLoading(false)
    }
  }, [accessToken, projectId])

  // 1. 初始化加载：仅在凭证或项目切换时拉取一次，绝不因父级重渲染覆盖用户表单
  useEffect(() => {
    void fetchLatest(hasInitialSnapshotRef.current)
  }, [fetchLatest])

  const handleSave = async () => {
    if (saving) return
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

  const busy = saving || anchorBusy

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

          {/* 项目级画风锚点图 */}
          <WorldVisualBibleAnchorCard
            snapshot={snapshot}
            busy={busy}
            onClearAnchor={() => { void handleClearAnchor() }}
          />

          {/* 五维世界美术圣经表单 */}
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

          {/* 场景空间拓扑总览 */}
          <WorldVisualBibleTopologySection scenes={snapshot?.sceneTopology ?? []} />
        </div>
      </DrawerContent>
    </Dialog>
  )
}
