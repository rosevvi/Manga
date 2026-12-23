import { describe, expect, it, vi } from 'vitest'
import * as authorizedApi from './authorizedApi'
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
  dispatchShotFrame,
  dispatchShotTake,
  evaluateShotLipSyncEligibility,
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
  listStoryboardScenes,
  listTimelines,
  processTakeLipSync,
  runVlmQcReview,
  saveSceneAnimaticReview,
  saveSceneDialogues,
  submitHumanQcReview,
  synthesizeDialogueTts,
  updateCharacterVoiceProfile,
  updateShotDirecting,
  updateShotTake,
} from './storyboardSceneApi'

describe('storyboardSceneApi', () => {
  it('routes P0-P3 scene, lineage, carryover, and QC endpoints cleanly', async () => {
    const spy = vi.spyOn(authorizedApi, 'authorizedRequest').mockResolvedValue({} as never)

    await listStoryboardScenes('tok', 10, 2)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-scenes?chapterId=2')

    await createStoryboardScene('tok', 10, { title: '云海对峙', realityMode: 'PHYSICAL' })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-scenes',
      expect.objectContaining({ method: 'POST' }),
    )

    await saveSceneDialogues('tok', 10, 3, [{ spokenText: '交出功法', startOffsetMs: 0, endOffsetMs: 3200 }])
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-scenes/3/dialogues',
      expect.objectContaining({ method: 'PUT' }),
    )

    await saveSceneAnimaticReview('tok', 10, 3, {
      animaticReview: { silentPass: true, audioSyncPass: true, cutPointPass: true },
    })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-scenes/3/animatic-review',
      expect.objectContaining({ method: 'PUT' }),
    )

    await getSceneLineageReport('tok', 10, 3)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-scenes/3/lineage')

    await acknowledgeSceneStale('tok', 10, 3, { frameIds: [1], takeIds: [2] })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-scenes/3/lineage/acknowledge',
      expect.objectContaining({ method: 'POST' }),
    )

    await listDirectingAssets('tok', 10)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-directing/assets')

    await updateShotDirecting('tok', 10, 88, { purpose: '握剑决定抵抗', editDurationMs: 2500, generationDurationMs: 4000 })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/directing',
      expect.objectContaining({ method: 'PUT' }),
    )

    await compileShotPrompt('tok', 10, 88, { target: 'VIDEO', driveMode: 'I2V', chinese: true })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/compile-prompt',
      expect.objectContaining({ method: 'POST' }),
    )

    await getShotReferencePlan('tok', 10, 88, 'LAST_FRAME')
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/reference-plan?target=LAST_FRAME',
    )

    await createShotFrame('tok', 10, 88, { frameRole: 'FIRST', mediaUrl: '/uploads/f1.png', adopt: true })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/frames',
      expect.objectContaining({ method: 'POST' }),
    )

    await carryOverPreviousShotFrame('tok', 10, 88, { allowFirstFrameFallback: true, adopt: true })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/frames/carry-over',
      expect.objectContaining({ method: 'POST' }),
    )

    await createShotTake('tok', 10, 88, { experimentGroup: 'D', mediaUrl: '/uploads/t1.mp4', trimStartMs: 200, trimEndMs: 2700 })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/takes',
      expect.objectContaining({ method: 'POST' }),
    )

    await updateShotTake('tok', 10, 88, 9, { trimStartMs: 400, trimEndMs: 2900, adopt: true })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/takes/9',
      expect.objectContaining({ method: 'PUT' }),
    )

    await getShotSamplingPlan('tok', 10, 88, 9)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-shots/88/qc/sampling-plan?takeId=9')

    await getShotBudgetGuard('tok', 10, 88)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-shots/88/qc/budget-guard')

    await submitHumanQcReview('tok', 10, 88, { targetType: 'TAKE', targetId: 9, verdict: 'PASS' })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/qc/human-reviews',
      expect.objectContaining({ method: 'POST' }),
    )

    await runVlmQcReview('tok', 10, 88, { targetType: 'TAKE', targetId: 9 })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/qc/vlm-reviews',
      expect.objectContaining({ method: 'POST' }),
    )

    await getVlmCalibrationReport('tok', 10, 3)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-qc/calibration?sceneId=3')

    await getSceneExperimentSummary('tok', 10, 3)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-scenes/3/experiment-summary')

    // P3.5 + P4 + P5 endpoints
    await listDirectingGenerationOptions('tok', 10)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-directing/generation-options')

    await autoDirectChapter('tok', 10, { chapterId: 2 })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-scenes/auto-direct',
      expect.objectContaining({ method: 'POST' }),
    )

    await dispatchShotFrame('tok', 10, 88, { frameRole: 'FIRST' })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/frames/dispatch',
      expect.objectContaining({ method: 'POST' }),
    )

    await dispatchShotTake('tok', 10, 88, { experimentGroup: 'PROD', seconds: 4 })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/takes/dispatch',
      expect.objectContaining({ method: 'POST' }),
    )

    await updateCharacterVoiceProfile('tok', 10, 101, { provider: 'OPENAI_TTS', voiceId: 'alloy', defaultEmotionStrength: 0.3 })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-directing/assets/101/voice-profile',
      expect.objectContaining({ method: 'PUT' }),
    )

    await synthesizeDialogueTts('tok', 10, 7, { pronunciationText: '重(chong)剑', emotionStrength: 0.35 })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-dialogues/7/tts',
      expect.objectContaining({ method: 'POST' }),
    )

    await backCalculateSceneShotDurations('tok', 10, 3, true)
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-scenes/3/back-calculate-durations?apply=true',
      expect.objectContaining({ method: 'POST' }),
    )

    await evaluateShotLipSyncEligibility('tok', 10, 88)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-shots/88/lipsync-eligibility')

    await processTakeLipSync('tok', 10, 88, 9, {})
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/takes/9/lipsync',
      expect.objectContaining({ method: 'POST' }),
    )

    await listTimelines('tok', 10, 3)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-timelines?sceneId=3')

    await buildTimelineFromScene('tok', 10, { sceneId: 3 })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-timelines/build-from-scene',
      expect.objectContaining({ method: 'POST' }),
    )

    await exportTimeline('tok', 10, 5, { scriptOnly: true })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-timelines/5/export',
      expect.objectContaining({ method: 'POST' }),
    )

    await attachTakeMotionRef('tok', 10, 88, 9, {
      motionRefMeta: { sourceType: 'WHITEBOX_3D', controlWeight: 0.8, cameraControlSource: 'REFERENCE_MOTION' },
      switchToMotionRefMode: true,
    })
    expect(spy).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/10/storyboard-shots/88/takes/9/motion-ref',
      expect.objectContaining({ method: 'PUT' }),
    )

    await getSceneMotionRoi('tok', 10, 3)
    expect(spy).toHaveBeenLastCalledWith('tok', '/api/v1/projects/10/storyboard-scenes/3/motion-roi')

    spy.mockRestore()
  })
})
