import { useCallback, useEffect, useState } from 'react'
import { AlertTriangle, Clapperboard, Film, LoaderCircle, Plus, RefreshCw, Sparkles, Trash2 } from 'lucide-react'
import { getCreativeRun, listProjectCreativeRuns } from '@/api/creativeRunApi'
import { createStoryboardShot } from '@/api/projectApi'
import { openCreativeTask } from '@/components/creativeTaskEvents'
import { CREATIVE_TERMINAL_STATUSES } from '@/constants/changeSet'
import { CREATIVE_OPERATION } from '@/constants/creative'
import {
  acknowledgeSceneStale,
  attachTakeMotionRef,
  autoDirectChapter,
  backCalculateSceneShotDurations,
  buildTimelineFromScene,
  carryOverPreviousShotFrame,
  compileShotPrompt,
  createShotFrame,
  createShotTake,
  createStoryboardScene,
  deleteStoryboardScene,
  dispatchShotFrame,
  dispatchShotTake,
  exportTimeline,
  getSceneExperimentSummary,
  getSceneLineageReport,
  getSceneMotionRoi,
  getShotBudgetGuard,
  getShotReferencePlan,
  getShotSamplingPlan,
  getVlmCalibrationReport,
  listDirectingAssets,
  listDirectingGenerationOptions,
  listShotQcReviews,
  listStoryboardScenes,
  listTimelines,
  processTakeLipSync,
  reviewShotFrame,
  runVlmQcReview,
  saveSceneAnimaticReview,
  saveSceneDialogues,
  saveTimeline,
  submitHumanQcReview,
  synthesizeDialogueTts,
  updateAssetDirectingMeta,
  updateCharacterVoiceProfile,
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
  AnimaticReviewRecord,
  DirectingAssetOption,
  GenerationOptionsBundleResponse,
  MotionRefMeta,
  QcBudgetPolicy,
  QcEventCheckItem,
  QcIssueItem,
  QcReviewView,
  QcRollbackStage,
  QcTargetType,
  QcVerdict,
  SampledFramePoint,
  SceneExperimentSummaryResponse,
  SceneLineageReportResponse,
  SceneMotionRoiResponse,
  SceneView,
  ShotBudgetGuardResponse,
  ShotDriveMode,
  ShotFrameRole,
  ShotMediaReviewStatus,
  ShotPromptCompileResponse,
  ShotReferencePlanResponse,
  ShotTakeEvaluation,
  SpatialSlot,
  TimelineMixConfig,
  TimelineView,
  VlmCalibrationReportResponse,
  VoiceProfile,
} from '@/types/storyboardScene'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Badge } from '@/components/ui/badge'
import SceneDirectingCardPanel from './SceneDirectingCardPanel'
import ShotDirectingEditor from './ShotDirectingEditor'
import ShotFramesAndTakesPanel from './ShotFramesAndTakesPanel'
import SceneAnimaticPlayer from './SceneAnimaticPlayer'
import ShotQcReviewPanel from './ShotQcReviewPanel'
import SceneAudioAndTimelinePanel from './SceneAudioAndTimelinePanel'
import ShotMotionControlPanel from './ShotMotionControlPanel'

interface SceneDirectingWorkbenchProps {
  accessToken: string
  projectId: number | string
  projectAspectRatio?: string | null
  chapterId?: number | null
  chapters?: Array<{ id: number; title: string }>
  onSelectChapter?: (chapterId: number | null) => void
  unassignedShots?: Array<{ id: number; shotNumber: string; title: string }>
  onShotsChanged?: () => void
}

/**
 * Manga 2.0（P0–P3）单场导演、动态预演、版本血缘与质量校准一体化工作台：
 * 左侧场次与镜头目录 / 中部动态预演与单镜导演规格 / 右侧场次导演卡与跨镜对白轨 /
 * 底部双帧末帧接续、候选视频熔断池以及 P3 触发区间加密抽帧与 VLM 校准面板。
 */
export default function SceneDirectingWorkbench({
  accessToken,
  projectId,
  projectAspectRatio = '16:9',
  chapterId,
  chapters = [],
  onSelectChapter,
  unassignedShots = [],
  onShotsChanged,
}: SceneDirectingWorkbenchProps) {
  const [scenes, setScenes] = useState<SceneView[]>([])
  const [assets, setAssets] = useState<DirectingAssetOption[]>([])
  const [selectedSceneId, setSelectedSceneId] = useState<number | null>(null)
  const [selectedShotId, setSelectedShotId] = useState<number | null>(null)
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const [compiling, setCompiling] = useState(false)
  const [compiledPrompt, setCompiledPrompt] = useState<ShotPromptCompileResponse | null>(null)
  const [referencePlan, setReferencePlan] = useState<ShotReferencePlanResponse | null>(null)
  const [experimentSummary, setExperimentSummary] = useState<SceneExperimentSummaryResponse | null>(null)
  const [lineageReport, setLineageReport] = useState<SceneLineageReportResponse | null>(null)
  const [budgetGuard, setBudgetGuard] = useState<ShotBudgetGuardResponse | null>(null)
  const [qcReviews, setQcReviews] = useState<QcReviewView[]>([])
  const [calibration, setCalibration] = useState<VlmCalibrationReportResponse | null>(null)
  const [genOptions, setGenOptions] = useState<GenerationOptionsBundleResponse>({ imageOptions: [], videoOptions: [] })
  const [timelines, setTimelines] = useState<TimelineView[]>([])
  const [motionRoi, setMotionRoi] = useState<SceneMotionRoiResponse | null>(null)
  const [autoDirecting, setAutoDirecting] = useState(false)
  const [activeAutoDirectRun, setActiveAutoDirectRun] = useState<{
    runId: string
    status: string
    chapterId?: number | null
    chapterTitle?: string | null
  } | null>(null)
  const [newSceneTitle, setNewSceneTitle] = useState('')
  const [newShotTitle, setNewShotTitle] = useState('')
  const [bindShotId, setBindShotId] = useState('')

  const loadScenesAndAssets = useCallback(async () => {
    setLoading(true)
    try {
      const [sceneList, assetList, optionBundle] = await Promise.all([
        listStoryboardScenes(accessToken, projectId, chapterId ?? null),
        listDirectingAssets(accessToken, projectId).catch(() => []),
        listDirectingGenerationOptions(accessToken, projectId).catch(() => ({ imageOptions: [], videoOptions: [] })),
      ])
      setScenes(sceneList)
      setAssets(assetList)
      setGenOptions(optionBundle)
      setSelectedSceneId((prev) => {
        if (prev && sceneList.some((s) => s.id === prev)) return prev
        return sceneList[0]?.id ?? null
      })
    } catch (err) {
      toast.error(getErrorMessage(err), '加载导演场次失败')
    } finally {
      setLoading(false)
    }
  }, [accessToken, projectId, chapterId])

  useEffect(() => {
    void loadScenesAndAssets()
  }, [loadScenesAndAssets])

  /** 恢复当前项目正在后台运行的 V2 AI 自动拆场任务（刷新页面后仍可无缝接回进度与自动刷新）。 */
  const syncActiveAutoDirectRun = useCallback(async () => {
    try {
      const page: any = await listProjectCreativeRuns(accessToken, projectId)
      const candidates = [
        ...(Array.isArray(page?.items) ? page.items : []),
        ...(page?.activeRun ? [page.activeRun] : []),
      ]
      const active = candidates.find(
        (item: any) =>
          item?.operationType === CREATIVE_OPERATION.AUTO_DIRECT_CHAPTER
          && item?.runId
          && item?.status
          && !CREATIVE_TERMINAL_STATUSES.has(item.status),
      )
      if (active) {
        setActiveAutoDirectRun({
          runId: String(active.runId),
          status: String(active.status),
          chapterId: active.targetId != null ? Number(active.targetId) : null,
          chapterTitle: active.targetLabel ?? null,
        })
      }
    } catch {
      // 静默忽略任务列表初始化读取异常，不阻塞工作台展示
    }
  }, [accessToken, projectId])

  useEffect(() => {
    void syncActiveAutoDirectRun()
  }, [syncActiveAutoDirectRun])

  // 当存在后台运行的 AI 自动拆场任务时轻量轮询终态，完成后自动刷新导演场次列表
  useEffect(() => {
    if (!activeAutoDirectRun?.runId) return
    let cancelled = false
    const timer = window.setInterval(() => {
      void getCreativeRun(accessToken, activeAutoDirectRun.runId)
        .then(async (snapshot: any) => {
          if (cancelled || !snapshot?.status) return
          if (!CREATIVE_TERMINAL_STATUSES.has(snapshot.status)) {
            setActiveAutoDirectRun((prev) => (prev ? { ...prev, status: snapshot.status } : prev))
            return
          }
          setActiveAutoDirectRun(null)
          if (snapshot.status === 'COMPLETED') {
            await loadScenesAndAssets()
            onShotsChanged?.()
            toast.success('AI 自动拆场已完成，已刷新 V2 导演场次列表')
          } else if (snapshot.status === 'FAILED') {
            toast.error(snapshot.errorMessage || '模型调用或结构化落库失败', 'AI 自动拆场失败')
          } else if (snapshot.status === 'CANCELLED') {
            toast.info('AI 自动拆场任务已停止')
          }
        })
        .catch(() => {})
    }, 3000)
    return () => {
      cancelled = true
      window.clearInterval(timer)
    }
  }, [accessToken, activeAutoDirectRun?.runId, loadScenesAndAssets, onShotsChanged])

  const selectedScene = scenes.find((s) => s.id === selectedSceneId) ?? scenes[0] ?? null

  const loadSceneTelemetry = useCallback(
    async (sceneId: number) => {
      const [exp, lineage, calib, tlList, roi] = await Promise.all([
        getSceneExperimentSummary(accessToken, projectId, sceneId).catch(() => null),
        getSceneLineageReport(accessToken, projectId, sceneId).catch(() => null),
        getVlmCalibrationReport(accessToken, projectId, sceneId).catch(() => null),
        listTimelines(accessToken, projectId, sceneId).catch(() => []),
        getSceneMotionRoi(accessToken, projectId, sceneId).catch(() => null),
      ])
      setExperimentSummary(exp)
      setLineageReport(lineage)
      setCalibration(calib)
      setTimelines(tlList)
      setMotionRoi(roi)
    },
    [accessToken, projectId],
  )

  useEffect(() => {
    if (!selectedScene) {
      setSelectedShotId(null)
      setExperimentSummary(null)
      setLineageReport(null)
      setCalibration(null)
      return
    }
    setSelectedShotId((prev) => {
      if (prev && selectedScene.shots.some((s) => s.id === prev)) return prev
      return selectedScene.shots[0]?.id ?? null
    })
    void loadSceneTelemetry(selectedScene.id)
  }, [selectedScene?.id, selectedScene?.updatedAt, loadSceneTelemetry])

  const selectedShotIndex = selectedScene
    ? selectedScene.shots.findIndex((s) => s.id === selectedShotId)
    : -1
  const selectedShot = (selectedShotIndex >= 0 ? selectedScene?.shots[selectedShotIndex] : selectedScene?.shots[0]) ?? null
  const hasPreviousShot = selectedShotIndex > 0

  const loadShotQcTelemetry = useCallback(
    async (shotId: number) => {
      const [guard, reviews] = await Promise.all([
        getShotBudgetGuard(accessToken, projectId, shotId).catch(() => null),
        listShotQcReviews(accessToken, projectId, shotId).catch(() => []),
      ])
      setBudgetGuard(guard)
      setQcReviews(reviews)
    },
    [accessToken, projectId],
  )

  useEffect(() => {
    setCompiledPrompt(null)
    setReferencePlan(null)
    if (!selectedShot) {
      setBudgetGuard(null)
      setQcReviews([])
      return
    }
    void loadShotQcTelemetry(selectedShot.id)
  }, [selectedShot?.id, loadShotQcTelemetry])

  // 当当前镜头存在进行中的真实异步生图/生视频作业时自动轻量轮询刷新
  useEffect(() => {
    if (!selectedShot) return
    const activeStatuses = new Set(['PENDING_SUBMISSION', 'SUBMITTED', 'RUNNING', 'POLLING', 'MATERIALIZING'])
    const hasInFlight = selectedShot.frames.some((f) => f.generationStatus && activeStatuses.has(f.generationStatus))
      || selectedShot.takes.some((t) => t.generationStatus && activeStatuses.has(t.generationStatus))
    if (!hasInFlight) return
    const timer = window.setInterval(() => {
      void listStoryboardScenes(accessToken, projectId, chapterId ?? null)
        .then((next) => setScenes(next))
        .catch(() => {})
    }, 4500)
    return () => window.clearInterval(timer)
  }, [accessToken, projectId, chapterId, selectedShot])

  const refreshAll = async (sceneId?: number, shotId?: number) => {
    await loadScenesAndAssets()
    const targetSceneId = sceneId ?? selectedScene?.id
    if (targetSceneId) {
      await loadSceneTelemetry(targetSceneId)
    }
    const targetShotId = shotId ?? selectedShot?.id
    if (targetShotId) {
      await loadShotQcTelemetry(targetShotId)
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
      await refreshAll(created.id)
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
      await refreshAll(selectedScene.id, created.id)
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
      const shotIdNum = Number(bindShotId)
      await updateShotDirecting(accessToken, projectId, shotIdNum, { sceneId: selectedScene.id })
      setBindShotId('')
      setSelectedShotId(shotIdNum)
      await refreshAll(selectedScene.id, shotIdNum)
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
      await refreshAll(selectedScene.id)
      toast.success('场次导演卡已保存')
    } catch (err) {
      toast.error(getErrorMessage(err), '保存场次失败')
    } finally {
      setSaving(false)
    }
  }

  const handleSaveAnimaticReview = async (animaticReview: AnimaticReviewRecord) => {
    if (!selectedScene) return
    setSaving(true)
    try {
      await saveSceneAnimaticReview(accessToken, projectId, selectedScene.id, { animaticReview })
      await refreshAll(selectedScene.id)
      toast.success('S2.5 动态预演审片记录已保存（未触发下游标脏）')
    } catch (err) {
      toast.error(getErrorMessage(err), '保存预演审片失败')
    } finally {
      setSaving(false)
    }
  }

  const handleSaveBudgetPolicy = async (qcBudgetPolicy: QcBudgetPolicy) => {
    if (!selectedScene) return
    setSaving(true)
    try {
      await saveSceneAnimaticReview(accessToken, projectId, selectedScene.id, { qcBudgetPolicy })
      await refreshAll(selectedScene.id)
      toast.success('质量熔断与 VLM 准入策略已更新')
    } catch (err) {
      toast.error(getErrorMessage(err), '保存策略失败')
    } finally {
      setSaving(false)
    }
  }

  const handleSaveSceneSpatialSlots = async (assetId: number, spatialSlots: SpatialSlot[]) => {
    setSaving(true)
    try {
      await updateAssetDirectingMeta(accessToken, projectId, assetId, { spatialSlots })
      await refreshAll(selectedScene?.id)
      toast.success('场景可站位槽位已更新')
    } catch (err) {
      toast.error(getErrorMessage(err), '保存场景槽位失败')
    } finally {
      setSaving(false)
    }
  }

  const handleAcknowledgeStale = async (frameIds: number[], takeIds: number[]) => {
    if (!selectedScene) return
    setSaving(true)
    try {
      await acknowledgeSceneStale(accessToken, projectId, selectedScene.id, { frameIds, takeIds })
      await refreshAll(selectedScene.id)
      toast.success('已确认保留选定历史产物并清除待复核标记')
    } catch (err) {
      toast.error(getErrorMessage(err), '清除待复核失败')
    } finally {
      setSaving(false)
    }
  }

  const handleDeleteScene = async (sceneId: number) => {
    setSaving(true)
    try {
      await deleteStoryboardScene(accessToken, projectId, sceneId)
      await refreshAll()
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
      await refreshAll(selectedScene.id)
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
      await refreshAll(selectedScene?.id, selectedShot.id)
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
      const [result, plan] = await Promise.all([
        compileShotPrompt(accessToken, projectId, selectedShot.id, {
          target,
          driveMode: selectedShot.driveMode,
          nativeAudio,
          chinese: true,
        }),
        getShotReferencePlan(accessToken, projectId, selectedShot.id, target).catch(() => null),
      ])
      setCompiledPrompt(result)
      setReferencePlan(plan)
    } catch (err) {
      toast.error(getErrorMessage(err), '编译提示词失败')
    } finally {
      setCompiling(false)
    }
  }

  const handleInspectReferencePlan = async (target: 'FIRST_FRAME' | 'LAST_FRAME' | 'VIDEO') => {
    if (!selectedShot) return
    setCompiling(true)
    try {
      const plan = await getShotReferencePlan(accessToken, projectId, selectedShot.id, target)
      setReferencePlan(plan)
    } catch (err) {
      toast.error(getErrorMessage(err), '核查参考优先级失败')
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
      await refreshAll(selectedScene?.id, selectedShot.id)
      toast.success(`已登记${role === 'FIRST' ? '首帧' : '尾帧'}版本`)
    } catch (err) {
      toast.error(getErrorMessage(err), '登记关键帧失败')
    } finally {
      setSaving(false)
    }
  }

  const handleCarryOverPreviousFrame = async (allowFirstFrameFallback: boolean) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      const res = await carryOverPreviousShotFrame(accessToken, projectId, selectedShot.id, {
        allowFirstFrameFallback,
        adopt: true,
      })
      await refreshAll(selectedScene?.id, selectedShot.id)
      if (res.continuityWarnings.length > 0) {
        toast.info(res.continuityWarnings[0], `已复刻 ${res.sourceShotNumber} 关键帧（请复核提示）`)
      } else {
        toast.success(`已复刻上一镜 ${res.sourceShotNumber} 末帧作为本镜首帧`)
      }
    } catch (err) {
      toast.error(getErrorMessage(err), '复刻上一镜末帧失败')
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
      await refreshAll(selectedScene?.id, selectedShot.id)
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
    bypassBudgetGuard?: boolean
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
        bypassBudgetGuard: payload.bypassBudgetGuard,
      })
      await refreshAll(selectedScene?.id, selectedShot.id)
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
      await refreshAll(selectedScene?.id, selectedShot.id)
      toast.success(payload.adopt ? '已保存裁切/复盘并设为采纳' : '已保存候选视频复盘与裁切')
    } catch (err) {
      toast.error(getErrorMessage(err), '更新候选视频失败')
    } finally {
      setSaving(false)
    }
  }

  const handleFetchSamplingPlan = async (takeId?: number | null) => {
    if (!selectedShot) return null
    try {
      return await getShotSamplingPlan(accessToken, projectId, selectedShot.id, takeId)
    } catch (err) {
      toast.error(getErrorMessage(err), '获取加密抽帧计划失败')
      return null
    }
  }

  const handleSubmitHumanQc = async (payload: {
    targetType: QcTargetType
    targetId: number
    verdict: QcVerdict
    firstFailureMs?: number | null
    recommendedRollbackStage?: QcRollbackStage | null
    eventChecks: QcEventCheckItem[]
    issues: QcIssueItem[]
    sampledFrames: SampledFramePoint[]
    summary?: string | null
  }) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      const saved = await submitHumanQcReview(accessToken, projectId, selectedShot.id, {
        ...payload,
        syncMediaReviewStatus: true,
      })
      await refreshAll(selectedScene?.id, selectedShot.id)
      toast.success(saved.hardGateFailed ? '已触发硬门禁一票否决并记录回退阶段' : '人工质量门禁已提交')
    } catch (err) {
      toast.error(getErrorMessage(err), '提交质量门禁失败')
    } finally {
      setSaving(false)
    }
  }

  const handleRunVlmQc = async (payload: {
    targetType: QcTargetType
    targetId: number
    sampledFrames: SampledFramePoint[]
  }) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      const res = await runVlmQcReview(accessToken, projectId, selectedShot.id, payload)
      await refreshAll(selectedScene?.id, selectedShot.id)
      toast.info(res.summary || `VLM 初筛结论：${res.verdict}`, 'VLM 辅助质检完成')
    } catch (err) {
      toast.error(getErrorMessage(err), 'VLM 辅助质检失败')
    } finally {
      setSaving(false)
    }
  }

  /** 提交 AI 自动拆场异步任务至统一任务管理器；若已有在途拆场任务则直接定位打开该任务。 */
  const handleAutoDirectChapter = async (explicitChapterId?: number | null) => {
    if (activeAutoDirectRun?.runId) {
      openCreativeTask(activeAutoDirectRun.runId, projectId)
      return
    }
    const targetChapterId = explicitChapterId ?? chapterId ?? chapters[0]?.id ?? null
    if (!targetChapterId) {
      toast.warning('当前项目尚未导入剧本章节，请先在「剧本」阶段导入章节或手动新建导演场次')
      return
    }
    setAutoDirecting(true)
    try {
      const receipt = await autoDirectChapter(accessToken, projectId, { chapterId: targetChapterId })
      setActiveAutoDirectRun({
        runId: receipt.runId,
        status: receipt.status,
        chapterId: receipt.chapterId,
        chapterTitle: receipt.chapterTitle,
      })
      openCreativeTask(receipt.runId, projectId)
      toast.success(receipt.message || '已提交 AI 自动拆场任务，可在任务管理器查看实时进度')
    } catch (err) {
      await syncActiveAutoDirectRun()
      toast.error(getErrorMessage(err), '提交 AI 自动拆场失败')
    } finally {
      setAutoDirecting(false)
    }
  }

  /** 在 V2 工作台一键派发真实首帧/尾帧异步生图作业。 */
  const handleDispatchFrame = async (payload: {
    frameRole: ShotFrameRole
    provider?: string | null
    configId?: number | null
    width?: number | null
    height?: number | null
    adoptImmediately?: boolean
  }) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      await dispatchShotFrame(accessToken, projectId, selectedShot.id, {
        ...payload,
        promptOverride: compiledPrompt?.target === (payload.frameRole === 'FIRST' ? 'FIRST_FRAME' : 'LAST_FRAME')
          ? compiledPrompt.compiledDraft : null,
        chinese: true,
      })
      await refreshAll(selectedScene?.id, selectedShot.id)
      toast.success(`已派发${payload.frameRole === 'FIRST' ? '首帧' : '尾帧'}异步生图作业，完成后将自动回填`)
    } catch (err) {
      toast.error(getErrorMessage(err), '派发关键帧生图失败')
    } finally {
      setSaving(false)
    }
  }

  /** 在 V2 工作台一键派发真实候选视频异步生成作业。 */
  const handleDispatchTake = async (payload: {
    experimentGroup: string
    driveMode: ShotDriveMode
    configId?: number | null
    seconds: number
    resolution?: string | null
    aspectRatio?: string | null
    nativeAudio: boolean
    adoptImmediately?: boolean
    bypassBudgetGuard?: boolean
  }) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      await dispatchShotTake(accessToken, projectId, selectedShot.id, {
        ...payload,
        promptOverride: compiledPrompt?.target === 'VIDEO' ? compiledPrompt.compiledDraft : null,
        chinese: true,
      })
      await refreshAll(selectedScene?.id, selectedShot.id)
      toast.success('已派发真实视频生成作业，完成后将自动挂载至候选 Take 池')
    } catch (err) {
      toast.error(getErrorMessage(err), '派发视频生成失败')
    } finally {
      setSaving(false)
    }
  }

  /** P4 执行候选视频按需口型同步门禁或绑定口型视频。 */
  const handleRunTakeLipSync = async (takeId: number, lipsyncMediaUrl?: string | null, forceOverride = false) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      const res = await processTakeLipSync(accessToken, projectId, selectedShot.id, takeId, {
        lipsyncMediaUrl,
        forceOverride,
      })
      await refreshAll(selectedScene?.id, selectedShot.id)
      toast.info(res.reason, res.skipped ? '按需口型已自动跳过（省成本）' : `口型状态：${res.lipsyncStatus}`)
    } catch (err) {
      toast.error(getErrorMessage(err), '执行口型门禁失败')
    } finally {
      setSaving(false)
    }
  }

  /** P4 保存角色固定音色档案。 */
  const handleSaveVoiceProfile = async (assetId: number, profile: VoiceProfile) => {
    setSaving(true)
    try {
      await updateCharacterVoiceProfile(accessToken, projectId, assetId, profile)
      await refreshAll(selectedScene?.id)
      toast.success('角色固定音色档案已保存')
    } catch (err) {
      toast.error(getErrorMessage(err), '保存音色档案失败')
    } finally {
      setSaving(false)
    }
  }

  /** P4 单条对白 TTS 合成或外部干声绑定测时。 */
  const handleSynthesizeDialogue = async (
    dialogueId: number,
    payload: { pronunciationText?: string | null; emotionStrength?: number | null; uploadedAudioUrl?: string | null },
  ) => {
    setSaving(true)
    try {
      const res = await synthesizeDialogueTts(accessToken, projectId, dialogueId, payload)
      await refreshAll(selectedScene?.id)
      toast.success(res.message || `对白干声就绪（${res.actualDurationMs ?? 0}ms）`)
    } catch (err) {
      toast.error(getErrorMessage(err), '合成对白干声失败')
    } finally {
      setSaving(false)
    }
  }

  /** P4 按对白实测时长反推整场镜头时长。 */
  const handleBackCalculateDurations = async (apply: boolean) => {
    if (!selectedScene) return null
    setSaving(true)
    try {
      const res = await backCalculateSceneShotDurations(accessToken, projectId, selectedScene.id, apply)
      await refreshAll(selectedScene.id, selectedShot?.id)
      toast.success(`已按干声时长更新 ${res.updatedShotCount} 个镜头的剪辑与生成时长`)
      return res
    } catch (err) {
      toast.error(getErrorMessage(err), '反推镜头时长失败')
      return null
    } finally {
      setSaving(false)
    }
  }

  /** P4 从当前场次一键装配多轨时间线。 */
  const handleBuildTimeline = async (bgmMediaUrl?: string | null) => {
    if (!selectedScene) return
    setSaving(true)
    try {
      await buildTimelineFromScene(accessToken, projectId, {
        sceneId: selectedScene.id,
        bgmMediaUrl,
      })
      await loadSceneTelemetry(selectedScene.id)
      toast.success('已装配 5 轨精剪时间线（视频/对白/音效/闪避BGM/字幕）')
    } catch (err) {
      toast.error(getErrorMessage(err), '装配多轨时间线失败')
    } finally {
      setSaving(false)
    }
  }

  /** P4 保存多轨时间线精剪布局与混音配置。 */
  const handleSaveTimeline = async (timeline: TimelineView, mixConfig: TimelineMixConfig) => {
    setSaving(true)
    try {
      await saveTimeline(accessToken, projectId, timeline.id, {
        title: timeline.title,
        fps: timeline.fps,
        width: timeline.width,
        height: timeline.height,
        mixConfig,
        tracks: timeline.tracks.map((tr) => ({
          trackType: tr.trackType,
          name: tr.name,
          volumeDb: tr.volumeDb,
          muted: tr.muted,
          duckingEnabled: tr.duckingEnabled,
          clips: tr.clips.map((c) => ({
            shotId: c.shotId,
            takeId: c.takeId,
            dialogueId: c.dialogueId,
            artifactId: c.artifactId,
            mediaUrl: c.mediaUrl,
            timelineStartMs: c.timelineStartMs,
            timelineEndMs: c.timelineEndMs,
            sourceTrimStartMs: c.sourceTrimStartMs,
            sourceTrimEndMs: c.sourceTrimEndMs,
            gainDb: c.gainDb,
            fadeInMs: c.fadeInMs,
            fadeOutMs: c.fadeOutMs,
            textContent: c.textContent,
          })),
        })),
      })
      if (selectedScene) await loadSceneTelemetry(selectedScene.id)
      toast.success('多轨时间线布局已保存')
    } catch (err) {
      toast.error(getErrorMessage(err), '保存时间线失败')
    } finally {
      setSaving(false)
    }
  }

  /** P4 执行服务端 FFmpeg 成片渲染或脚本+SRT 导出。 */
  const handleExportTimeline = async (timelineId: number, mixConfig: TimelineMixConfig, scriptOnly: boolean) => {
    setSaving(true)
    try {
      const exported = await exportTimeline(accessToken, projectId, timelineId, { mixConfig, scriptOnly })
      if (selectedScene) await loadSceneTelemetry(selectedScene.id)
      if (exported.exportStatus === 'READY') {
        toast.success('服务端 FFmpeg 成片已导出完成')
      } else {
        toast.info(exported.exportError || '已生成完整 FFmpeg 导出命令与 SRT 字幕', `导出状态：${exported.exportStatus}`)
      }
    } catch (err) {
      toast.error(getErrorMessage(err), '导出时间线失败')
    } finally {
      setSaving(false)
    }
  }

  /** P5 挂载动作参考视频或 3D 白模预演结果至候选视频。 */
  const handleAttachMotionRef = async (
    takeId: number,
    motionRefUrl: string | null,
    motionRefMeta: MotionRefMeta,
    switchToMotionRefMode: boolean,
  ) => {
    if (!selectedShot) return
    setSaving(true)
    try {
      await attachTakeMotionRef(accessToken, projectId, selectedShot.id, takeId, {
        motionRefUrl,
        motionRefMeta,
        switchToMotionRefMode,
      })
      await refreshAll(selectedScene?.id, selectedShot.id)
      toast.success('已挂载 P5 动作参考控制配置')
    } catch (err) {
      toast.error(getErrorMessage(err), '挂载动作参考失败')
    } finally {
      setSaving(false)
    }
  }

  const boundSceneAsset = assets.find((a) => a.assetId === selectedScene?.sceneAssetId) ?? null

  return (
    <div className="grid flex-1 grid-cols-1 gap-3 lg:min-h-0 lg:grid-cols-[240px_minmax(0,1fr)] lg:overflow-hidden">
      {/* 左：场次与分镜树目录 */}
      <aside className="flex flex-col gap-3 rounded-2xl border border-white/[0.08] bg-[#111113] p-3 lg:min-h-0 lg:overflow-y-auto">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-zinc-100">
            <Clapperboard size={14} className="text-amber-300" />
            <span>导演场次 ({scenes.length})</span>
          </div>
          <Button variant="ghost" size="icon" disabled={loading} onClick={() => { void loadScenesAndAssets() }} title="刷新场次">
            <RefreshCw size={13} className={loading ? 'animate-spin' : ''} />
          </Button>
        </div>

        {chapters.length > 0 && (
          <div className="space-y-1.5">
            <select
              value={chapterId != null ? String(chapterId) : ''}
              onChange={(e) => onSelectChapter?.(e.target.value ? Number(e.target.value) : null)}
              className="h-8 w-full rounded-lg border border-white/[0.1] bg-[#09090b] px-2 text-xs text-zinc-100"
            >
              <option value="">全部章节（共 {chapters.length} 章）</option>
              {chapters.map((c) => (
                <option key={c.id} value={String(c.id)}>{c.title}</option>
              ))}
            </select>
            <Button
              variant={activeAutoDirectRun ? 'default' : 'secondary'}
              size="sm"
              className="w-full"
              disabled={autoDirecting || (!activeAutoDirectRun && saving)}
              onClick={() => { void handleAutoDirectChapter() }}
            >
              {autoDirecting || activeAutoDirectRun ? <LoaderCircle size={13} className="animate-spin" /> : <Sparkles size={13} className="text-amber-300" />}
              <span>
                {autoDirecting
                  ? '正在提交拆场任务…'
                  : activeAutoDirectRun
                    ? 'AI 后台拆场中 · 查看任务'
                    : chapterId != null
                      ? 'AI 自动拆当前章 (V2)'
                      : `AI 自动拆首章 (${chapters[0].title})`}
              </span>
            </Button>
          </div>
        )}

        <div className="flex gap-1">
          <Input
            placeholder="手动新建场次标题…"
            value={newSceneTitle}
            onChange={(e) => setNewSceneTitle(e.target.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') void handleCreateScene() }}
          />
          <Button size="icon" disabled={saving || !newSceneTitle.trim()} onClick={() => { void handleCreateScene() }} title="手动创建场次">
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
            尚无导演场次。创建第一场戏（如“云海对峙”），即可围绕核心冲突拆镜、预演与质量校准。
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

      {/* 右主区：动态预演 + 场次导演卡 + 单镜意图编辑 + 双帧与候选视频池 + P3 质量门禁校准 */}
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
                  lineageReport={lineageReport}
                  saving={saving}
                  onSelectShot={setSelectedShotId}
                  onSaveAnimaticReview={handleSaveAnimaticReview}
                  onAcknowledgeStale={handleAcknowledgeStale}
                />
                {selectedShot ? (
                  <ShotDirectingEditor
                    shot={selectedShot}
                    dialogues={selectedScene.dialogues}
                    assets={assets}
                    sceneSpatialSlots={boundSceneAsset?.spatialSlots ?? []}
                    saving={saving}
                    compiledPrompt={compiledPrompt}
                    referencePlan={referencePlan}
                    compiling={compiling}
                    onSaveShot={handleSaveShot}
                    onCompile={handleCompile}
                    onInspectReferencePlan={handleInspectReferencePlan}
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
                assets={assets}
                saving={saving}
                onSaveScene={handleSaveScene}
                onSaveDialogues={handleSaveDialogues}
                onSaveBudgetPolicy={handleSaveBudgetPolicy}
                onSaveSceneSpatialSlots={handleSaveSceneSpatialSlots}
              />
            </div>

            {selectedShot && (
              <>
                <ShotFramesAndTakesPanel
                  shot={selectedShot}
                  projectAspectRatio={projectAspectRatio}
                  hasPreviousShot={hasPreviousShot}
                  compiledPrompt={compiledPrompt}
                  budgetGuard={budgetGuard}
                  imageOptions={genOptions.imageOptions}
                  videoOptions={genOptions.videoOptions}
                  saving={saving}
                  onDispatchFrame={handleDispatchFrame}
                  onDispatchTake={handleDispatchTake}
                  onCreateFrame={handleCreateFrame}
                  onCarryOverPreviousFrame={handleCarryOverPreviousFrame}
                  onReviewFrame={handleReviewFrame}
                  onCreateTake={handleCreateTake}
                  onUpdateTake={handleUpdateTake}
                  onRunTakeLipSync={handleRunTakeLipSync}
                />

                <ShotQcReviewPanel
                  shot={selectedShot}
                  reviews={qcReviews}
                  calibration={calibration}
                  saving={saving}
                  onFetchSamplingPlan={handleFetchSamplingPlan}
                  onSubmitHumanReview={handleSubmitHumanQc}
                  onRunVlmReview={handleRunVlmQc}
                />

                <ShotMotionControlPanel
                  accessToken={accessToken}
                  shot={selectedShot}
                  motionRoi={motionRoi}
                  saving={saving}
                  onAttachMotionRef={handleAttachMotionRef}
                />
              </>
            )}

            <SceneAudioAndTimelinePanel
              scene={selectedScene}
              assets={assets}
              timelines={timelines}
              saving={saving}
              onSaveVoiceProfile={handleSaveVoiceProfile}
              onSynthesizeDialogue={handleSynthesizeDialogue}
              onBackCalculateDurations={handleBackCalculateDurations}
              onBuildTimeline={handleBuildTimeline}
              onSaveTimeline={handleSaveTimeline}
              onExportTimeline={handleExportTimeline}
            />
          </>
        ) : (
          <div className="flex h-full min-h-[320px] flex-col items-center justify-center gap-3 rounded-2xl border border-dashed border-white/[0.1] bg-[#111113] p-8 text-center text-xs text-zinc-500">
            <Clapperboard size={26} className="text-amber-300/80" />
            <p className="text-sm font-medium text-zinc-200">Manga 2.0 工业化漫剧导演工作台（P0–P5 全链路闭环）</p>
            <p className="max-w-md text-zinc-400">
              方式 1（推荐）：直接由 AI 读取剧本章节原文与资产清单，自动拆出导演场次、跨镜对白与三态分镜；方式 2：在左侧输入框手动填写场次标题后点「+」创建。
            </p>
            {chapters.length > 0 && (
              <div className="flex flex-wrap items-center justify-center gap-2 pt-1">
                <Button
                  size="sm"
                  disabled={autoDirecting || (!activeAutoDirectRun && saving)}
                  onClick={() => { void handleAutoDirectChapter() }}
                >
                  {autoDirecting || activeAutoDirectRun ? <LoaderCircle size={13} className="animate-spin" /> : <Sparkles size={13} />}
                  <span>
                    {autoDirecting
                      ? '正在提交拆场任务…'
                      : activeAutoDirectRun
                        ? 'AI 后台拆场中 · 查看任务进度'
                        : `AI 一键自动拆场（${(chapters.find((c) => c.id === chapterId) ?? chapters[0]).title}）`}
                  </span>
                </Button>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  )
}
