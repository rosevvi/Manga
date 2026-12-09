import { describe, expect, it } from 'vitest'
import { CHANGE_SET_KIND, CHANGE_SET_STATUS } from '@/constants/changeSet'
import { CREATIVE_OPERATION } from '@/constants/creative'
import {
  groupTimelineRows,
  isDuplicateRunError,
  isRetryableCreativeRun,
  mediaJobLoadingLabel,
  resolveRunMediaKind,
  summarizeChangeSet,
} from './assistantActivitySummary'

describe('assistantActivitySummary', () => {
  it('summarizes video, image, storyboard, script, and asset changesets into compact rows', () => {
    const videoRow = summarizeChangeSet({
      kind: CHANGE_SET_KIND.VIDEO_GENERATION,
      status: CHANGE_SET_STATUS.APPLIED,
      before: { title: '梦魇白光' },
      proposed: {
        shotId: 35,
        aspectRatio: '16:9',
        seconds: 8,
        mode: 'REFERENCE',
        model: 'agnes-video-2.5-flash',
      },
    })
    expect(videoRow).toEqual({
      badge: '视频',
      title: '生成镜头视频 · 16:9 · 8秒 · 多模态参考',
      meta: '梦魇白光 · agnes-video-2.5-flash',
      statusTone: 'done',
    })

    const storyboardRow = summarizeChangeSet({
      kind: CHANGE_SET_KIND.STORYBOARD,
      status: CHANGE_SET_STATUS.APPLIED,
      chapterId: 3,
      proposed: { shots: [{ title: '一' }, { title: '二' }] },
    })
    expect(storyboardRow).toEqual({
      badge: '分镜',
      title: '新增并保存 2 个分镜镜头',
      meta: '章节 #3',
      statusTone: 'done',
    })

    const scriptRow = summarizeChangeSet({
      kind: CHANGE_SET_KIND.SCRIPT,
      status: CHANGE_SET_STATUS.APPLIED,
      chapterId: null,
      proposed: { title: '第1章 初入', scenes: [{}, {}] },
    })
    expect(scriptRow.badge).toBe('剧本')
    expect(scriptRow.title).toBe('新建章节《第1章 初入》')
    expect(scriptRow.meta).toBe('2 个场次')

    const imageRow = summarizeChangeSet({
      kind: CHANGE_SET_KIND.IMAGE_GENERATION,
      status: CHANGE_SET_STATUS.APPLIED,
      proposed: { shotId: null, width: 1024, height: 1536, model: 'agnes-image' },
    })
    expect(imageRow.badge).toBe('图片')
    expect(imageRow.title).toBe('生成资产图片 · 1024×1536')
  })

  it('groups consecutive tool calls without merging text or reasoning blocks', () => {
    const blocks = groupTimelineRows([
      { id: 'r1', type: 'REASONING_DELTA' },
      { id: 't1', type: 'TOOL_FINISHED', actionName: 'list_chapters' },
      { id: 't2', type: 'TOOL_FINISHED', actionName: 'read_shot' },
      { id: 'c1', type: 'CONTENT_DELTA', resultSummary: '已完成分析。' },
      { id: 't3', type: 'TOOL_STARTED', actionName: 'start_prompt_draft' },
    ])
    expect(blocks.map((block) => block.kind)).toEqual(['ITEM', 'TOOL_GROUP', 'ITEM', 'TOOL_GROUP'])
    expect(blocks[1].items?.map((item) => item.id)).toEqual(['t1', 't2'])
    expect(blocks[3].items?.map((item) => item.id)).toEqual(['t3'])
  })

  it('resolves run media kinds and clean loading labels for image and video states', () => {
    expect(resolveRunMediaKind(CREATIVE_OPERATION.GENERATE_SHOT_VIDEO)).toBe('VIDEO')
    expect(resolveRunMediaKind(CREATIVE_OPERATION.GENERATE_ASSET_IMAGE)).toBe('IMAGE')
    expect(resolveRunMediaKind(CREATIVE_OPERATION.GENERATE_CHAPTER_STORYBOARD)).toBeNull()

    expect(mediaJobLoadingLabel('VIDEO', 'QUEUED', null)).toBe('排队中...')
    expect(mediaJobLoadingLabel('VIDEO', 'RUNNING', 45)).toBe('生成中 45%...')
    expect(mediaJobLoadingLabel('VIDEO', 'MATERIALIZING', 100)).toBe('正在保存视频...')
    expect(mediaJobLoadingLabel('IMAGE', 'RUNNING', 29)).toBe('正在创建图像')
    expect(mediaJobLoadingLabel('IMAGE', 'QUEUED', 0)).toBe('正在排队创建图像')
  })

  it('deduplicates identical run/job failure messages and marks failed media proposals accurately', () => {
    const providerError = '供应商返回 HTTP 503 (video_queue_full)：视频队列已满，请稍后重试'
    expect(isDuplicateRunError(providerError, ` ${providerError} `)).toBe(true)
    expect(isDuplicateRunError(providerError, '其他错误')).toBe(false)
    expect(isDuplicateRunError(providerError, null)).toBe(false)

    const failedVideoRow = summarizeChangeSet(
      {
        kind: CHANGE_SET_KIND.VIDEO_GENERATION,
        status: CHANGE_SET_STATUS.APPLIED,
        proposed: { shotId: 35, aspectRatio: '16:9', seconds: 11, mode: 'REFERENCE' },
      },
      { mediaFailed: true },
    )
    expect(failedVideoRow.statusTone).toBe('failed')

    const nonMediaRow = summarizeChangeSet(
      {
        kind: CHANGE_SET_KIND.STORYBOARD,
        status: CHANGE_SET_STATUS.APPLIED,
        chapterId: 1,
        proposed: { shots: [{}] },
      },
      { mediaFailed: true },
    )
    expect(nonMediaRow.statusTone).toBe('done')
  })

  it('identifies retryable creative runs including shot video, asset image, and conversation runs', () => {
    expect(isRetryableCreativeRun({ status: 'FAILED', operationType: CREATIVE_OPERATION.GENERATE_SHOT_VIDEO })).toBe(true)
    expect(isRetryableCreativeRun({ status: 'FAILED', operationType: CREATIVE_OPERATION.GENERATE_SHOT_IMAGE })).toBe(true)
    expect(isRetryableCreativeRun({ status: 'CANCELLED', operationType: CREATIVE_OPERATION.GENERATE_ASSET_IMAGE })).toBe(true)
    expect(isRetryableCreativeRun({ status: 'FAILED', operationType: CREATIVE_OPERATION.ASSISTANT_CHAT })).toBe(true)
    expect(isRetryableCreativeRun({ status: 'COMPLETED', operationType: CREATIVE_OPERATION.GENERATE_SHOT_VIDEO })).toBe(false)
    expect(isRetryableCreativeRun({ status: 'ACTIVE', operationType: CREATIVE_OPERATION.GENERATE_SHOT_VIDEO })).toBe(false)
    expect(isRetryableCreativeRun({ status: 'FAILED', operationType: CREATIVE_OPERATION.GENERATE_PROMPT_DRAFT })).toBe(false)
  })
})
