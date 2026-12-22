import { useCallback, useEffect, useState } from 'react'
import { AlertTriangle, Clapperboard, Film, LoaderCircle, Plus, RefreshCw, Trash2 } from 'lucide-react'
import { createStoryboardShot } from '@/api/projectApi'
import {
  compileShotPrompt,
  createShotFrame,
  createShotTake,
  createStoryboardScene,
  deleteStoryboardScene,
  getSceneExperimentSummary,
  listStoryboardScenes,
  reviewShotFrame,
  saveSceneDialogues,
  updateShotDirecting,
  updateShotTake,
  updateStoryboardScene,
  type DialogueItemPayload,
  type SceneUpsertPayload,
  type ShotDirectingPayload,
} from '@/api/storyboardSceneApi'
import { getErrorMessage } from '@/lib/errors'
import { toast } from '@/stores/toastStore'
import type {
  SceneExperimentSummaryResponse,
  SceneView,
  ShotDriveMode,
  ShotFrameRole,
  ShotMediaReviewStatus,
  ShotPromptCompileResponse,
  ShotTakeEvaluation,
} from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Badge } from '@/components/ui/badge'
import SceneDirectingCardPanel from './SceneDirectingCardPanel'
import ShotDirectingEditor from './ShotDirectingEditor'
import ShotFramesAndTakesPanel from './ShotFramesAndTakesPanel'
import SceneAnimaticPlayer from './SceneAnimaticPlayer'

interface SceneDirectingWorkbenchProps {
  accessToken: string
  projectId: number | string
  chapterId?: number | null
  unassignedShots?: Array<{ id: number; shotNumber: string; title: string }>
  onShotsChanged?: () => void
}

/**
 * Manga 2.0 单场导演闭环工作台：
 * 左侧场次与镜头目录 / 中部动态预演与单镜导演规格 / 右侧场次导演卡与跨镜对白轨 / 底部双帧与候选视频池。
 */
export default function SceneDirectingWorkbench({
  accessToken,
  projectId,
  chapterId,
  unassignedShots = [],
  onShotsChanged,
}: SceneDirectingWorkbenchProps) {
  const [scenes, setScenes] = useState<SceneView[]>([])
  const [selectedSceneId, setSelectedSceneId] = useState<number | null>(null)
  const [selectedShotId, setSelectedShotId] = useState<number | null>(null)
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const [compiling, setCompiling] = useState(false)
  const [compiledPrompt, setCompiledPrompt] = useState<ShotPromptCompileResponse | null>(null)
  const [experimentSummary, setExperimentSummary] = useState<SceneExperimentSummaryResponse | null>(null)
  const [newSceneTitle, setNewSceneTitle] = useState('')
  const [newShotTitle, setNewShotTitle] = useState('')
  const [bindShotId, setBindShotId] = useState('')

  const loadScenes = useCallback(async () => {
    setLoading(true)
    try {
      const data = await listStoryboardScenes(accessToken, projectId, chapterId ?? null)
      setScenes(data)
      setSelectedSceneId((prev) => {
        if (prev && data.some((s) => s.id === prev)) return prev
        return data[0]?.id ?? null
      })
    } catch (err) {
      toast.error(getErrorMessage(err), '加载导演场次失败')
    } finally {
      setLoading(false)
    }
  }, [accessToken, projectId, chapterId])

  useEffect(() => {
    void loadScenes()
  }, [loadScenes])

  const selectedScene = scenes.find((s) => s.id === selectedSceneId) ?? scenes[0] ?? null

  useEffect(() => {
    if (!selectedScene) {
      setSelectedShotId(null)
      setExperimentSummary(null)
      return
    }
    setSelectedShotId((prev) => {
      if (prev && selectedScene.shots.some((s) => s.id === prev)) return prev
      return selectedScene.shots[0]?.id ?? null
    })
    void getSceneExperimentSummary(accessToken, projectId, selectedScene.id)
      .then(setExperimentSummary)
      .catch(() => setExperimentSummary(null))
  }, [accessToken, projectId, selectedScene])

  const selectedShot = selectedScene?.shots.find((s) => s.id === selectedShotId) ?? selectedScene?.shots[0] ?? null

  useEffect(() => {
    setCompiledPrompt(null)
  }, [selectedShot?.id])

  const refreshSceneAndSummary = async (sceneId?: number) => {
    await loadScenes()
    const targetSceneId = sceneId ?? selectedScene?.id
    if (targetSceneId) {
      void getSceneExperimentSummary(accessToken, projectId, targetSceneId)
        .then(setExperimentSummary)
        .catch(() => undefined)
    }
    onShotsChanged?.()
  }

  /** 创建新的导演场次。 */
  const handleCreateScene = async () => {
    const title = newSceneTitle.trim()
    if (!title) return
    setSaving(true)
    try {
      const created = await createStoryboardScene(accessToken, projectId, {
        chapterId: chapterId ?? null,
        title,
        realityMode: 'PHYSICAL',
      })
      setNewSceneTitle('')
      setSelectedSceneId(created.id)
      await refreshSceneAndSummary(created.id)
      toast.success(`已创建导演场次《${created.title}》`)
    } catch (err) {
      toast.error(getErrorMessage(err), '创建场次失败')
    } finally {
      setSaving(false)
    }
  }

  /** 在当前场次下新建分镜并直接归入该场次。 */
  const handleCreateShotInScene = async () => {
    if (!selectedScene) return
    const title = newShotTitle.trim()
    if (!title) return
    setSaving(true)
    try {
      const created = await createStoryboardShot(accessToken, projectId, {
        chapterId: selectedScene.chapterId ?? chapterId ?? null,
        title,
        sceneName: selectedScene.title,
        durationSeconds: 4,
      })
      await updateShotDirecting(accessToken, projectId, created.id, {
        sceneId: selectedScene.id,
        driveMode: 'I2V',
        motionDifficulty: 'L2',
        editDurationMs: 4000,
        generationDurationMs: 4000,
      })
      setNewShotTitle('')
      setSelectedShotId(created.id)
      await refreshSceneAndSummary(selectedScene.id)
      toast.success(`已向场次添加镜头《${title}》`)
    } catch (err) {
      toast.error(getErrorMessage(err), '添加镜头失败')
    } finally {
      setSaving(false)
    }
  }

  /** 将已有未归属场次的镜头挂入当前场次。 */
  const handleBindExistingShot = async () => {
    if (!selectedScene || !bindShotId) return
    setSaving(true)
    try {
      await updateShotDirecting(accessToken, projectId, Number(bindShotId), { sceneId: selectedScene.id })
      setBindShotId('')
      setSelectedShotId(Number(bindShotId))
      await refreshSceneAndSummary(selectedScene.id)
      toast.success('已归入当前导演场次')
    } catch (err) {
      toast.error(getErrorMessage(err), '关联镜头失败')
    } finally {
      setSaving(false)
    }
  }

  const handleSaveScene = async (payload: SceneUpsertPayload) => {
    if (!selectedScene) return
    setSaving(true)
    try {
      await updateStoryboardScene(accessToken, projectId, selectedScene.id, payload)
      await refreshSceneAndSummary(selectedScene.id)
      toast.success('场次导演卡已保存')
    } catch (err) {
      toast.error(getErrorMessage(err), '保存场次失败')
    } finally {
      setSaving(false)
    }
  }

  const handleDeleteScene = async (sceneId: number) => {
    setSaving(true)
    try {
      await deleteStoryboardScene(accessToken, projectId, sceneId)
      await refreshSceneAndSummary()
      toast.success('已删除导演场次（分镜已保留）')
    } catch (err) {
      toast.error(getErrorMessage(err), '删除场次失败')
    } finally {
      setSaving(false)
    }
  }

  const handleSaveDialogues = async (dialogues: DialogueItemPayload[]) => {
    if (!selectedScene) return
    setSaving(true)
    try {
      await saveSceneDialogues(accessToken, projectId, selectedScene.id, dialogues)
      await refreshSceneAndSummary(selectedScene.id)
      toast.success('场次独立对白轨已保存')
    } catch (err) {
      toast.error(getErrorMessage(err), '保存对白失败')
    } finally {
      setSaving(false)
    }
  }

  const handleSaveShot = async (payload: ShotDirectingPayload) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      await updateShotDirecting(accessToken, projectId, selectedShot.id, payload)
      await refreshSceneAndSummary(selectedScene?.id)
      toast.success('单镜导演规格已保存')
    } catch (err) {
      toast.error(getErrorMessage(err), '保存镜头规格失败')
    } finally {
      setSaving(false)
    }
  }

  const handleCompile = async (target: 'FIRST_FRAME' | 'LAST_FRAME' | 'VIDEO', nativeAudio: boolean) => {
    if (!selectedShot) return
    setCompiling(true)
    try {
      const result = await compileShotPrompt(accessToken, projectId, selectedShot.id, {
        target,
        driveMode: selectedShot.driveMode,
        nativeAudio,
        chinese: true,
      })
      setCompiledPrompt(result)
    } catch (err) {
      toast.error(getErrorMessage(err), '编译提示词失败')
    } finally {
      setCompiling(false)
    }
  }

  const handleCreateFrame = async (role: ShotFrameRole, mediaUrl: string, jobId: string, adopt: boolean) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      await createShotFrame(accessToken, projectId, selectedShot.id, {
        frameRole: role,
        mediaUrl: mediaUrl || null,
        jobId: jobId || null,
        promptDraft: compiledPrompt?.compiledDraft ?? null,
        submittedPrompt: compiledPrompt?.finalProviderPrompt ?? null,
        adopt,
      })
      await refreshSceneAndSummary(selectedScene?.id)
      toast.success(`已登记${role === 'FIRST' ? '首帧' : '尾帧'}版本`)
    } catch (err) {
      toast.error(getErrorMessage(err), '登记关键帧失败')
    } finally {
      setSaving(false)
    }
  }

  const handleReviewFrame = async (
    frameId: number,
    status: ShotMediaReviewStatus,
    note: string,
    clearStale: boolean,
    adopt: boolean,
  ) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      await reviewShotFrame(accessToken, projectId, selectedShot.id, frameId, {
        reviewStatus: status,
        reviewNote: note,
        clearStale,
        adopt,
      })
      await refreshSceneAndSummary(selectedScene?.id)
      toast.success(adopt ? '关键帧已通过并采纳' : '已更新审核结论')
    } catch (err) {
      toast.error(getErrorMessage(err), '审核关键帧失败')
    } finally {
      setSaving(false)
    }
  }

  const handleCreateTake = async (payload: {
    experimentGroup: string
    driveMode: ShotDriveMode
    mediaUrl: string
    jobId: string
    modelName: string
    generationSeconds: number
    trimStartMs: number
    trimEndMs?: number
    adopt: boolean
  }) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      await createShotTake(accessToken, projectId, selectedShot.id, {
        experimentGroup: payload.experimentGroup,
        driveMode: payload.driveMode,
        mediaUrl: payload.mediaUrl || null,
        jobId: payload.jobId || null,
        modelName: payload.modelName || null,
        generationSeconds: payload.generationSeconds,
        trimStartMs: payload.trimStartMs,
        trimEndMs: payload.trimEndMs ?? null,
        promptDraft: compiledPrompt?.compiledDraft ?? selectedShot.videoPrompt ?? null,
        submittedPrompt: compiledPrompt?.finalProviderPrompt ?? null,
        adopt: payload.adopt,
      })
      await refreshSceneAndSummary(selectedScene?.id)
      toast.success('已登记新的候选视频 Take')
    } catch (err) {
      toast.error(getErrorMessage(err), '登记候选视频失败')
    } finally {
      setSaving(false)
    }
  }

  const handleUpdateTake = async (
    takeId: number,
    payload: {
      experimentGroup?: string
      trimStartMs?: number
      trimEndMs?: number | null
      reviewStatus?: ShotMediaReviewStatus
      evaluation?: ShotTakeEvaluation
      clearStale?: boolean
      adopt?: boolean
    },
  ) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      await updateShotTake(accessToken, projectId, selectedShot.id, takeId, payload)
      await refreshSceneAndSummary(selectedScene?.id)
      toast.success(payload.adopt ? '已保存裁切/复盘并设为采纳' : '已保存候选视频复盘与裁切')
    } catch (err) {
      toast.error(getErrorMessage(err), '更新候选视频失败')
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="grid flex-1 grid-cols-1 gap-3 lg:min-h-0 lg:grid-cols-[240px_minmax(0,1fr)] lg:overflow-hidden">
      {/* 左：场次与分镜树目录 */}
      <aside className="flex flex-col gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-3 lg:min-h-0 lg:overflow-y-auto">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-zinc-100">
            <Clapperboard size={14} className="text-amber-300" />
            <span>导演场次 ({scenes.length})</span>
          </div>
          <Button variant="ghost" size="icon" disabled={loading} onClick={() => { void loadScenes() }} title="刷新场次">
            <RefreshCw size={13} className={loading ? 'animate-spin' : ''} />
          </Button>
        </div>

        <div className="flex gap-1">
          <Input
            placeholder="新建场次标题…"
            value={newSceneTitle}
            onChange={(e) => setNewSceneTitle(e.target.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') void handleCreateScene() }}
          />
          <Button size="icon" disabled={saving || !newSceneTitle.trim()} onClick={() => { void handleCreateScene() }}>
            <Plus size={14} />
          </Button>
        </div>

        {loading ? (
          <div className="flex items-center justify-center py-8 text-xs text-zinc-500">
            <LoaderCircle size={15} className="mr-1.5 animate-spin" />
            <span>加载场次…</span>
          </div>
        ) : scenes.length === 0 ? (
          <p className="rounded-lg border border-dashed border-white/[0.08] p-3 text-center text-xs text-zinc-500">
            尚无导演场次。创建第一场戏（如“云海对峙”），即可围绕核心冲突拆镜、预演与对照复盘。
          </p>
        ) : (
          <div className="space-y-2">
            {scenes.map((scene) => {
              const active = scene.id === selectedScene?.id
              const staleCount = scene.shots.reduce(
                (acc, s) => acc + s.frames.filter((f) => f.stale).length + s.takes.filter((t) => t.stale).length,
                0,
              )
              return (
                <div
                  key={scene.id}
                  className={`rounded-xl border p-2 transition-colors ${
                    active ? 'border-white/[0.22] bg-white/[0.05]' : 'border-white/[0.06] bg-[#0d0d10]'
                  }`}
                >
                  <div className="flex items-center justify-between gap-1">
                    <button
                      type="button"
                      onClick={() => setSelectedSceneId(scene.id)}
                      className="min-w-0 flex-1 cursor-pointer text-left"
                    >
                      <div className="flex items-center gap-1.5">
                        <span className="font-mono text-[10px] text-zinc-400">{scene.sceneCode}</span>
                        <Badge variant="secondary" className="text-[10px]">{scene.realityMode}</Badge>
                      </div>
                      <div className="truncate text-xs font-medium text-zinc-100">{scene.title}</div>
                    </button>
                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label="删除场次"
                      onClick={() => { void handleDeleteScene(scene.id) }}
                    >
                      <Trash2 size={12} />
                    </Button>
                  </div>

                  {staleCount > 0 && (
                    <div className="mt-1 text-[10px] text-amber-300">⚠ {staleCount} 项帧/视频待复核</div>
                  )}

                  {active && (
                    <div className="mt-2 space-y-1 border-t border-white/[0.06] pt-2">
                      {scene.shots.map((shot) => {
                        const isShotActive = shot.id === selectedShot?.id
                        const hasStale = shot.frames.some((f) => f.stale) || shot.takes.some((t) => t.stale)
                        return (
                          <button
                            key={shot.id}
                            type="button"
                            onClick={() => setSelectedShotId(shot.id)}
                            className={`flex w-full cursor-pointer items-center justify-between rounded-lg px-2 py-1.5 text-left text-xs ${
                              isShotActive ? 'bg-sky-500/20 text-sky-100' : 'text-zinc-300 hover:bg-white/[0.05]'
                            }`}
                          >
                            <span className="truncate">
                              <span className="mr-1 font-mono text-[10px] text-zinc-400">{shot.shotNumber}</span>
                              {shot.title}
                            </span>
                            <span className="flex shrink-0 items-center gap-1 text-[10px]">
                              {shot.validationIssues.length > 0 && <AlertTriangle size={11} className="text-amber-300" />}
                              {hasStale && <span className="text-amber-300">旧</span>}
                              <span className="font-mono text-zinc-400">
                                {((shot.editDurationMs ?? (shot.durationSeconds || 4) * 1000) / 1000).toFixed(1)}s
                              </span>
                            </span>
                          </button>
                        )
                      })}

                      <div className="flex gap-1 pt-1">
                        <Input
                          placeholder="本场新增镜头…"
                          value={newShotTitle}
                          onChange={(e) => setNewShotTitle(e.target.value)}
                          onKeyDown={(e) => { if (e.key === 'Enter') void handleCreateShotInScene() }}
                        />
                        <Button size="icon" disabled={saving || !newShotTitle.trim()} onClick={() => { void handleCreateShotInScene() }}>
                          <Plus size={13} />
                        </Button>
                      </div>

                      {unassignedShots.length > 0 && (
                        <div className="flex gap-1 pt-1">
                          <select
                            value={bindShotId}
                            onChange={(e) => setBindShotId(e.target.value)}
                            className="h-8 min-w-0 flex-1 rounded-lg border border-white/[0.1] bg-[#09090b] px-1.5 text-[11px] text-zinc-200"
                          >
                            <option value="">归入已有镜头…</option>
                            {unassignedShots.map((s) => (
                              <option key={s.id} value={s.id}>{s.shotNumber} {s.title}</option>
                            ))}
                          </select>
                          <Button variant="secondary" size="sm" disabled={saving || !bindShotId} onClick={() => { void handleBindExistingShot() }}>
                            归入
                          </Button>
                        </div>
                      )}
                    </div>
                  )}
                </div>
              )
            })}
          </div>
        )}
      </aside>

      {/* 右主区：动态预演 + 场次导演卡 + 单镜意图编辑 + 双帧与候选视频池 */}
      <div className="space-y-3 lg:min-h-0 lg:overflow-y-auto lg:pr-1">
        {selectedScene ? (
          <>
            {selectedScene.validationIssues.length > 0 && (
              <div className="space-y-1 rounded-xl border border-amber-500/30 bg-amber-500/10 p-3 text-xs text-amber-200">
                {selectedScene.validationIssues.map((issue, idx) => (
                  <div key={`${issue.code}-${idx}`} className="flex items-start gap-1.5">
                    <AlertTriangle size={13} className="mt-0.5 shrink-0" />
                    <span>[场次提醒] {issue.message}</span>
                  </div>
                ))}
              </div>
            )}

            <div className="grid grid-cols-1 gap-3 xl:grid-cols-[minmax(0,1.25fr)_minmax(340px,0.95fr)]">
              <div className="space-y-3">
                <SceneAnimaticPlayer
                  scene={selectedScene}
                  selectedShot={selectedShot}
                  experimentSummary={experimentSummary}
                  onSelectShot={setSelectedShotId}
                />
                {selectedShot ? (
                  <ShotDirectingEditor
                    shot={selectedShot}
                    dialogues={selectedScene.dialogues}
                    saving={saving}
                    compiledPrompt={compiledPrompt}
                    compiling={compiling}
                    onSaveShot={handleSaveShot}
                    onCompile={handleCompile}
                  />
                ) : (
                  <div className="flex flex-col items-center justify-center gap-2 rounded-xl border border-dashed border-white/[0.1] bg-[#141417] p-8 text-xs text-zinc-500">
                    <Film size={20} />
                    <span>请在左侧为场次《{selectedScene.title}》添加或归入镜头</span>
                  </div>
                )}
              </div>

              <SceneDirectingCardPanel
                scene={selectedScene}
                saving={saving}
                onSaveScene={handleSaveScene}
                onSaveDialogues={handleSaveDialogues}
              />
            </div>

            {selectedShot && (
              <ShotFramesAndTakesPanel
                shot={selectedShot}
                compiledPrompt={compiledPrompt}
                saving={saving}
                onCreateFrame={handleCreateFrame}
                onReviewFrame={handleReviewFrame}
                onCreateTake={handleCreateTake}
                onUpdateTake={handleUpdateTake}
              />
            )}
          </>
        ) : (
          <div className="flex h-full min-h-[320px] flex-col items-center justify-center gap-2 rounded-2xl border border-dashed border-white/[0.1] bg-[#111113] p-8 text-center text-xs text-zinc-500">
            <Clapperboard size={24} className="text-zinc-600" />
            <p className="text-zinc-300">Manga 2.0 单场导演闭环工作台</p>
            <p className="max-w-md text-zinc-500">
              先在左侧创建一个导演场次（明确冲突、时空、轴线与独立跨镜对白），再拆分镜头、审核首尾帧并对比候选视频与 P0 对照指标。
            </p>
          </div>
        )}
      </div>
    </div>
  )
}
