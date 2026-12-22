import { describe, expect, it, vi, beforeEach } from 'vitest'

const { mockAuthorizedRequest } = vi.hoisted(() => ({
  mockAuthorizedRequest: vi.fn(),
}))

vi.mock('./authorizedApi', () => ({
  authorizedRequest: mockAuthorizedRequest,
}))

import {
  compileShotPrompt,
  createShotFrame,
  createShotTake,
  createStoryboardScene,
  getSceneExperimentSummary,
  listStoryboardScenes,
  reviewShotFrame,
  saveSceneDialogues,
  updateShotDirecting,
  updateShotTake,
} from './storyboardSceneApi'

describe('storyboardSceneApi', () => {
  beforeEach(() => {
    mockAuthorizedRequest.mockReset()
    mockAuthorizedRequest.mockResolvedValue({})
  })

  it('routes scene list, creation, dialogue timeline, and experiment summary correctly', async () => {
    await listStoryboardScenes('tok', 12, 34)
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-scenes?chapterId=34',
    )

    await createStoryboardScene('tok', 12, {
      chapterId: 34,
      scriptSceneId: 56,
      title: '云海对峙',
      realityMode: 'PHYSICAL',
      importScriptDialogues: true,
    })
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-scenes',
      expect.objectContaining({ method: 'POST' }),
    )

    await saveSceneDialogues('tok', 12, 78, [
      { speakerName: '蒙面女修', spokenText: '交出功法', startOffsetMs: 0, endOffsetMs: 3200 },
    ])
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-scenes/78/dialogues',
      expect.objectContaining({ method: 'PUT' }),
    )

    await getSceneExperimentSummary('tok', 12, 78)
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-scenes/78/experiment-summary',
    )
  })

  it('routes shot directing, compile-prompt, frames review, and take trim/evaluation updates', async () => {
    await updateShotDirecting('tok', 12, 99, {
      sceneId: 78,
      purpose: '展现握剑抵抗决定',
      driveMode: 'I2V',
      motionDifficulty: 'L2',
      editDurationMs: 2500,
      generationDurationMs: 4000,
    })
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-shots/99/directing',
      expect.objectContaining({ method: 'PUT' }),
    )

    await compileShotPrompt('tok', 12, 99, { target: 'VIDEO', driveMode: 'I2V', nativeAudio: false, chinese: true })
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-shots/99/compile-prompt',
      expect.objectContaining({ method: 'POST' }),
    )

    await createShotFrame('tok', 12, 99, { frameRole: 'FIRST', mediaUrl: '/uploads/images/f1.png', adopt: true })
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-shots/99/frames',
      expect.objectContaining({ method: 'POST' }),
    )

    await reviewShotFrame('tok', 12, 99, 501, { reviewStatus: 'APPROVED', clearStale: true, adopt: true })
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-shots/99/frames/501/review',
      expect.objectContaining({ method: 'PUT' }),
    )

    await createShotTake('tok', 12, 99, {
      experimentGroup: 'D',
      driveMode: 'I2V',
      mediaUrl: '/uploads/generated/d.mp4',
      trimStartMs: 1200,
      trimEndMs: 3700,
    })
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-shots/99/takes',
      expect.objectContaining({ method: 'POST' }),
    )

    await updateShotTake('tok', 12, 99, 601, {
      trimStartMs: 1200,
      trimEndMs: 3600,
      reviewStatus: 'APPROVED',
      adopt: true,
      evaluation: { silentReadable: true, actionCompletedCount: 2, actionRequiredCount: 2 },
    })
    expect(mockAuthorizedRequest).toHaveBeenLastCalledWith(
      'tok',
      '/api/v1/projects/12/storyboard-shots/99/takes/601',
      expect.objectContaining({ method: 'PUT' }),
    )
  })
})
