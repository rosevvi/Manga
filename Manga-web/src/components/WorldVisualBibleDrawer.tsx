import { useCallback, useEffect, useRef, useState } from 'react'
import { Compass, ImageOff, LoaderCircle, Mountain, Save, Sparkles, Star, Trash2, X } from 'lucide-react'
import { generatePromptDraft, PROMPT_DRAFT_FIELD, PROMPT_USER_INSTRUCTION_MAX_LENGTH } from '@/api/promptDraftApi'
import { getWorldVisualBible, setProjectStyleAnchor, updateWorldVisualBible } from '@/api/worldVisualBibleApi'
import { toast } from '@/stores/toastStore'
import {
  WORLD_VISUAL_BIBLE_SECTION_MAX_LENGTH,
  WORLD_VISUAL_BIBLE_SECTIONS,
  type WorldVisualBible,
  type WorldVisualBibleResponse,
} from '@/types/worldVisualBible'
import ChapterAssetImage from './ChapterAssetImage'
import { notifyCreativeProjectChanged } from './creativeProjectEvents'
import { Dialog, DialogTitle, DrawerContent } from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'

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
  const [snapshot, setSnapshot] = useState<WorldVisualBibleResponse | null>(initialData ?? null)
  const [form, setForm] = useState<WorldVisualBible>(() => ({ ...(initialData?.bible ?? {}) }))
  const [loading, setLoading] = useState(!initialData)
  const [saving, setSaving] = useState(false)
  const [generating, setGenerating] = useState(false)
  const [anchorBusy, setAnchorBusy] = useState(false)
  const [guidance, setGuidance] = useState('')
  const [error, setError] = useState('')
  const generateAbortRef = useRef<AbortController | null>(null)

  const fetchLatest = useCallback(async (silent = false) => {
    if (!silent) setLoading(true)
    setError('')
    try {
      const data = await getWorldVisualBible(accessToken, projectId)
      setSnapshot(data)
      setForm({ ...(data.bible ?? {}) })
      onUpdated?.(data)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setLoading(false)
    }
  }, [accessToken, projectId, onUpdated])

  useEffect(() => {
    void fetchLatest(Boolean(initialData))
    return () => {
      generateAbortRef.current?.abort()
      generateAbortRef.current = null
    }
  }, [fetchLatest, initialData])

  const handleSave = async () => {
    if (saving || generating) return
    setSaving(true)
    setError('')
    try {
      const updated = await updateWorldVisualBible(accessToken, projectId, form)
      setSnapshot(updated)
      setForm({ ...(updated.bible ?? {}) })
      onUpdated?.(updated)
      notifyCreativeProjectChanged(projectId)
      toast.success('《世界美术圣经》已保存，后续提示词与概念设计将自动生效。')
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, '保存世界美术圣经失败')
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
        throw new Error(result.errorMessage || '未能生成有效的世界美术圣经，请重试。')
      }
      // 等待后端步骤回调完成落库后再拉取最新圣经与场景拓扑
      await new Promise((resolve) => window.setTimeout(resolve, 350))
      if (controller.signal.aborted) return
      await fetchLatest(true)
      notifyCreativeProjectChanged(projectId)
      setGuidance('')
      toast.success('《世界美术圣经》与场景空间拓扑已由 AI 生成并同步保存。')
    } catch (failure: any) {
      if (controller.signal.aborted || failure?.name === 'AbortError') return
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, 'AI 更新世界美术圣经失败')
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
      onUpdated?.(updated)
      notifyCreativeProjectChanged(projectId)
      toast.success('已清除项目画风锚点图')
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : String(failure)
      setError(message)
      toast.error(message, '清除画风锚点失败')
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
                世界美术圣经与画风锚点
              </DialogTitle>
              <p className="text-[11px] text-zinc-500">
                全项目角色、场景、道具与分镜自动共享同一套视觉介质、色盘与建筑材质规范
              </p>
            </div>
          </div>
          <div className="flex items-center gap-1.5">
            <Button size="sm" disabled={busy || loading} onClick={() => { void handleSave() }}>
              {saving ? <LoaderCircle size={13} className="animate-spin" /> : <Save size={13} />}
              <span>{saving ? '保存中…' : '保存圣经'}</span>
            </Button>
            <Button variant="ghost" size="icon" aria-label="关闭世界美术圣经" onClick={onClose}>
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
                <span>AI 自动提炼 / 增量更新圣经与场景拓扑</span>
              </div>
              <span className="text-[11px] text-zinc-400">
                通读项目画风、已导入章节与场景资产，保留已有设定并补全空间关联
              </span>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Input
                aria-label="世界美术圣经更新引导词"
                value={guidance}
                disabled={busy || loading}
                maxLength={PROMPT_USER_INSTRUCTION_MAX_LENGTH}
                placeholder="可选补充要求，如：村落统一为灰黄夯土与枯茅草顶、整体低饱和清冷色调…"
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
                  <span>停止等待</span>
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
                  <span>AI 生成 / 更新</span>
                </Button>
              )}
            </div>
          </section>

          {/* 2. 项目级画风锚点图 */}
          <section className="space-y-2.5 rounded-xl border border-white/[0.08] bg-[#151519] p-3.5">
            <div className="flex items-center justify-between gap-2">
              <h3 className="inline-flex items-center gap-1.5 text-xs font-semibold text-zinc-100">
                <Star size={13} className="text-amber-300" />
                <span>项目画风锚点图</span>
              </h3>
              {snapshot?.styleAnchorVisualId && (
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  disabled={busy}
                  onClick={() => { void handleClearAnchor() }}
                  className="h-7 px-2 text-[11px] text-zinc-400 hover:bg-red-500/12 hover:text-red-300"
                >
                  <Trash2 size={12} />
                  <span>清除锚点</span>
                </Button>
              )}
            </div>
            {snapshot?.styleAnchorVisualId && snapshot.styleAnchorPreviewUrl ? (
              <div className="flex items-center gap-3 rounded-xl border border-amber-400/25 bg-amber-500/[0.05] p-2.5">
                <div className="relative h-16 w-24 shrink-0 overflow-hidden rounded-lg border border-white/[0.1] bg-[#0b0b0d]">
                  <ChapterAssetImage preview={{ src: snapshot.styleAnchorPreviewUrl }} alt={snapshot.styleAnchorAssetName || '画风锚点'} compact />
                </div>
                <div className="min-w-0 flex-1 space-y-0.5">
                  <strong className="block truncate text-xs font-semibold text-zinc-100">
                    {snapshot.styleAnchorAssetName}
                    {snapshot.styleAnchorVisualName ? ` · ${snapshot.styleAnchorVisualName}` : ''}
                  </strong>
                  <p className="text-[11px] leading-relaxed text-zinc-400">
                    新建场景图与实景图时将自动推荐带入此图作为「画风锚点」，从像素层面对齐全项目的线条、笔触与色彩介质。
                  </p>
                </div>
              </div>
            ) : (
              <div className="flex items-center gap-2.5 rounded-xl border border-dashed border-white/[0.1] bg-[#101014] px-3 py-2.5 text-[11px] text-zinc-400">
                <ImageOff size={15} className="shrink-0 text-zinc-600" />
                <span>
                  尚未设置画风锚点图。先生成一张满意的母场景或定调图，在图片详情抽屉底部点击「设为项目画风锚点」即可全项目联动复用。
                </span>
              </div>
            )}
          </section>

          {/* 3. 五维世界美术圣经表单 */}
          {loading ? (
            <div className="flex items-center justify-center gap-2 py-8 text-xs text-zinc-400">
              <LoaderCircle size={15} className="animate-spin" />
              <span>正在读取世界美术圣经…</span>
            </div>
          ) : (
            <section className="space-y-3.5">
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
          <section className="space-y-2.5 border-t border-white/[0.08] pt-4">
            <div className="flex items-center justify-between gap-2">
              <h3 className="inline-flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
                <Mountain size={13} className="text-zinc-400" />
                <span>场景空间拓扑</span>
                <small className="font-normal text-zinc-500">{snapshot?.sceneTopology?.length ?? 0}</small>
              </h3>
              <span className="text-[11px] text-zinc-500">可在各场景的「编辑资料」中调整归属母场景</span>
            </div>
            {snapshot?.sceneTopology && snapshot.sceneTopology.length > 0 ? (
              <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                {snapshot.sceneTopology.map((scene) => (
                  <div
                    key={scene.assetId}
                    className="flex items-start gap-2.5 rounded-xl border border-white/[0.07] bg-[#141418] p-2.5"
                  >
                    <div className="relative h-12 w-16 shrink-0 overflow-hidden rounded-lg border border-white/[0.08] bg-[#0b0b0d]">
                      <ChapterAssetImage
                        preview={scene.previewUrl ? { src: scene.previewUrl } : null}
                        alt={scene.displayName}
                        compact
                      />
                    </div>
                    <div className="min-w-0 flex-1 space-y-1">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <strong className="truncate text-xs font-medium text-zinc-100">{scene.displayName}</strong>
                        <span className={cn(
                          'inline-flex items-center rounded border px-1.5 py-0.5 text-[10px] font-medium',
                          scene.parentAssetName
                            ? 'border-emerald-400/25 bg-emerald-500/10 text-emerald-200'
                            : 'border-white/[0.1] bg-white/[0.05] text-zinc-300',
                        )}>
                          {scene.parentAssetName ? `归属 · ${scene.parentAssetName}` : '母场景'}
                        </span>
                      </div>
                      {scene.spatialRelation && (
                        <p className="line-clamp-2 text-[11px] leading-snug text-zinc-400">
                          {scene.spatialRelation}
                        </p>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            ) : (
              <p className="rounded-xl border border-dashed border-white/[0.08] py-4 text-center text-xs text-zinc-500">
                当前项目暂无场景资产，导入并识别剧本章节后会自动构建场景空间拓扑。
              </p>
            )}
          </section>
        </div>
      </DrawerContent>
    </Dialog>
  )
}
