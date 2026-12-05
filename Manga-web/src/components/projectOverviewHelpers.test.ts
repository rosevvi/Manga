import { describe, expect, it } from 'vitest'
import type { ProjectOverviewSnapshot } from '@/types/project'
import {
  assetCategoryQueryValue,
  buildAssetProfileFields,
  formatDuration,
  formatWordCount,
  outputKindLabel,
  resolveNextBestAction,
} from './projectOverviewHelpers'

function baseOverview(): ProjectOverviewSnapshot {
  return {
    project: { id: 1, name: '玄鉴仙族' },
    workflowStage: 'SCRIPT',
    artStyle: null,
    pipeline: {
      hasScript: true,
      scriptId: 10,
      chapterCount: 1,
      totalWordCount: 1768,
      sceneCount: 0,
      scriptAnalyzed: false,
      totalAssetCount: 0,
      characterCount: 0,
      sceneAssetCount: 0,
      propCount: 0,
      assetReadyCount: 0,
      shotCount: 0,
      unassignedShotCount: 0,
      totalDurationSeconds: 0,
      shotWithImageCount: 0,
      shotReadyCount: 0,
      shotCompletedCount: 0,
      shotWithVideoCount: 0,
    },
    assets: {
      totalCount: 0,
      readyCount: 0,
      characterCount: 0,
      sceneCount: 0,
      propCount: 0,
      items: [],
    },
    chapters: [
      {
        id: 101,
        chapterNumber: 1,
        title: '第1章 初入',
        wordCount: 1768,
        sceneCount: 0,
        assetCount: 0,
        assetReadyCount: 0,
        shotCount: 0,
        shotWithImageCount: 0,
        shotWithVideoCount: 0,
        durationSeconds: 0,
      },
    ],
    attention: {
      activeRunCount: 0,
      waitingRunCount: 0,
      pendingApprovalCount: 0,
      activeScriptTaskCount: 0,
      runs: [],
      scriptTasks: [],
    },
    scriptAnalysis: null,
    recentOutputs: [],
  }
}

describe('projectOverviewHelpers', () => {
  it('formats word counts and durations cleanly', () => {
    expect(formatWordCount(0)).toBe('0 字')
    expect(formatWordCount(1768)).toBe('1,768 字')
    expect(formatWordCount(12500)).toBe('1.3 万字')
    expect(formatWordCount(20000)).toBe('2 万字')

    expect(formatDuration(0)).toBe('0 秒')
    expect(formatDuration(45)).toBe('45 秒')
    expect(formatDuration(135)).toBe('02:15')
  })

  it('prioritizes pending approvals over other pipeline stages', () => {
    const overview = baseOverview()
    overview.attention.pendingApprovalCount = 2
    overview.attention.runs = [
      {
        runId: 'run-wait',
        operationType: 'GENERATE_CHAPTER_STORYBOARD',
        status: 'WAITING',
        hasPendingApproval: true,
      },
    ]

    const next = resolveNextBestAction(overview)
    expect(next.tone).toBe('amber')
    expect(next.primaryAction).toBe('open-approval')
    expect(next.targetRunId).toBe('run-wait')
  })

  it('guides empty script -> script analysis -> asset completion -> storyboard -> video -> done', () => {
    const empty = baseOverview()
    empty.pipeline.hasScript = false
    empty.pipeline.chapterCount = 0
    empty.chapters = []
    expect(resolveNextBestAction(empty).primaryAction).toBe('new-chapter')

    const unanalyzed = baseOverview()
    expect(resolveNextBestAction(unanalyzed).primaryAction).toBe('parse-script')

    const missingAssets = baseOverview()
    missingAssets.pipeline.scriptAnalyzed = true
    missingAssets.pipeline.totalAssetCount = 2
    missingAssets.pipeline.assetReadyCount = 1
    missingAssets.assets.items = [
      {
        id: 201,
        assetKind: 'CHARACTER',
        displayName: '李通崖',
        previewUrl: null,
        hasPrimaryVisual: false,
        visualCount: 1,
        generatedVisualCount: 0,
        generating: false,
        chapterCount: 1,
        firstChapterId: 101,
      },
    ]
    const assetStep = resolveNextBestAction(missingAssets)
    expect(assetStep.primaryAction).toBe('complete-assets')
    expect(assetStep.targetAsset?.id).toBe(201)

    const readyForStoryboard = baseOverview()
    readyForStoryboard.pipeline.scriptAnalyzed = true
    expect(resolveNextBestAction(readyForStoryboard).primaryAction).toBe('generate-first-storyboard')

    const readyForVideo = baseOverview()
    readyForVideo.pipeline.scriptAnalyzed = true
    readyForVideo.pipeline.shotCount = 4
    readyForVideo.pipeline.shotWithVideoCount = 1
    readyForVideo.pipeline.totalDurationSeconds = 24
    expect(resolveNextBestAction(readyForVideo).primaryAction).toBe('open-video')

    const done = baseOverview()
    done.pipeline.scriptAnalyzed = true
    done.pipeline.shotCount = 4
    done.pipeline.shotWithVideoCount = 4
    expect(resolveNextBestAction(done).tone).toBe('success')
  })

  it('maps asset kinds, output kinds, and profile fields accurately', () => {
    expect(assetCategoryQueryValue('CHARACTER')).toBe('characters')
    expect(assetCategoryQueryValue('SCENE')).toBe('scenes')
    expect(assetCategoryQueryValue('PROP')).toBe('props')

    expect(outputKindLabel('SHOT_VIDEO', null)).toBe('镜头视频')
    expect(outputKindLabel('SHOT_IMAGE', null)).toBe('分镜图')
    expect(outputKindLabel('ASSET_IMAGE', 'CHARACTER')).toBe('角色定妆')
    expect(outputKindLabel('ASSET_IMAGE', 'SCENE')).toBe('场景设定')

    const fields = buildAssetProfileFields({
      id: 1,
      assetKind: 'CHARACTER',
      displayName: '李通崖',
      roleLabel: '族长',
      identityDescription: '望月李氏核心人物',
      appearanceDescription: '  剑眉星目  ',
      costumeDescription: '',
      hasPrimaryVisual: false,
      visualCount: 0,
      generatedVisualCount: 0,
      generating: false,
      chapterCount: 1,
    })
    expect(fields).toEqual([
      ['角色定位', '族长'],
      ['身份背景', '望月李氏核心人物'],
      ['外貌特征', '剑眉星目'],
    ])
  })
})
