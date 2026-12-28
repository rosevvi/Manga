import { describe, expect, it } from 'vitest'
import type { ProjectOverviewSnapshot } from '@/types/project'
import {
  assetCategoryQueryValue,
  buildAssetProfileFields,
  formatWordCount,
  resolveNextBestAction,
} from './projectOverviewHelpers'

function baseOverview(): ProjectOverviewSnapshot {
  return {
    project: { id: 1, name: '玄鉴仙族' },
    workflowStage: 'SCRIPT',
    artStyle: null,
    boards: { chapters: 0, beats: 0, scripts: 0, active: 0 },
    pipeline: {
      hasScript: true,
      scriptId: 10,
      chapterCount: 1,
      totalWordCount: 1768,
      sceneCount: 0,
      totalAssetCount: 0,
      characterCount: 0,
      sceneAssetCount: 0,
      propCount: 0,
      assetReadyCount: 0,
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
  }
}

describe('projectOverviewHelpers', () => {
  it('formats word counts cleanly', () => {
    expect(formatWordCount(0)).toBe('0 字')
    expect(formatWordCount(1768)).toBe('1,768 字')
    expect(formatWordCount(12500)).toBe('1.3 万字')
    expect(formatWordCount(20000)).toBe('2 万字')

  })

  it('prioritizes pending approvals over other pipeline stages', () => {
    const overview = baseOverview()
    overview.attention.pendingApprovalCount = 2
    overview.attention.runs = [
      {
        runId: 'run-wait',
        operationType: 'ASSISTANT_CHAT',
        status: 'WAITING',
        hasPendingApproval: true,
      },
    ]

    const next = resolveNextBestAction(overview)
    expect(next.tone).toBe('amber')
    expect(next.primaryAction).toBe('open-approval')
    expect(next.targetRunId).toBe('run-wait')
  })

  it('tracks planning, direction and completion without requiring asset images', () => {
    const overview = baseOverview()
    overview.boards = { chapters: 1, beats: 3, scripts: 1, active: 1 }
    expect(resolveNextBestAction(overview).primaryAction).toBe('storyboard')
    overview.boards = { chapters: 1, beats: 3, scripts: 3, active: 0 }
    expect(resolveNextBestAction(overview).tone).toBe('success')
  })

  it('guides chapter import, editing and asset completion', () => {
    const empty = baseOverview()
    empty.pipeline.hasScript = false
    empty.pipeline.chapterCount = 0
    empty.chapters = []
    expect(resolveNextBestAction(empty).primaryAction).toBe('new-chapter')

    expect(resolveNextBestAction(baseOverview()).primaryAction).toBe('open-first-chapter')

    const missingAssets = baseOverview()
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
  })

  it('maps asset kinds and profile fields accurately', () => {
    expect(assetCategoryQueryValue('CHARACTER')).toBe('characters')
    expect(assetCategoryQueryValue('SCENE')).toBe('scenes')
    expect(assetCategoryQueryValue('PROP')).toBe('props')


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
