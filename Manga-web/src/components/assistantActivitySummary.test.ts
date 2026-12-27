import { describe, expect, it } from 'vitest'
import { CHANGE_SET_KIND, CHANGE_SET_STATUS } from '@/constants/changeSet'
import { CREATIVE_OPERATION } from '@/constants/creative'
import {
  groupTimelineRows,
  isDuplicateRunError,
  isRetryableCreativeRun,
  mediaJobLoadingLabel,
  summarizeChangeSet,
} from './assistantActivitySummary'

describe('assistantActivitySummary', () => {
  it('summarizes image, script, and asset changesets into compact rows', () => {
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
      proposed: { width: 1024, height: 1536, model: 'agnes-image' },
    })
    expect(imageRow.badge).toBe('图片')
    expect(imageRow.title).toBe('生成资产图片 · 1024×1536')
  })

  it('groups consecutive tool calls without merging text or reasoning blocks', () => {
    const blocks = groupTimelineRows([
      { id: 'r1', type: 'REASONING_DELTA' },
      { id: 't1', type: 'TOOL_FINISHED', actionName: 'list_chapters' },
      { id: 't2', type: 'TOOL_FINISHED', actionName: 'get_chapter_content' },
      { id: 'c1', type: 'CONTENT_DELTA', resultSummary: '已完成分析。' },
      { id: 't3', type: 'TOOL_STARTED', actionName: 'start_prompt_draft' },
    ])
    expect(blocks.map((block) => block.kind)).toEqual(['ITEM', 'TOOL_GROUP', 'ITEM', 'TOOL_GROUP'])
    expect(blocks[1].items?.map((item) => item.id)).toEqual(['t1', 't2'])
    expect(blocks[3].items?.map((item) => item.id)).toEqual(['t3'])
  })

  it('shows image loading and saving states', () => {
    expect(mediaJobLoadingLabel('MATERIALIZING')).toBe('正在保存图像')
    expect(mediaJobLoadingLabel('RUNNING')).toBe('正在创建图像')
    expect(mediaJobLoadingLabel('QUEUED')).toBe('正在排队创建图像')
  })

  it('deduplicates identical run/job failure messages and marks failed media proposals accurately', () => {
    const providerError = '供应商返回 HTTP 503 (image_queue_full)：图片队列已满，请稍后重试'
    expect(isDuplicateRunError(providerError, ` ${providerError} `)).toBe(true)
    expect(isDuplicateRunError(providerError, '其他错误')).toBe(false)
    expect(isDuplicateRunError(providerError, null)).toBe(false)

    const failedImageRow = summarizeChangeSet(
      {
        kind: CHANGE_SET_KIND.IMAGE_GENERATION,
        status: CHANGE_SET_STATUS.APPLIED,
        proposed: { model: 'agnes-image' },
      },
      { mediaFailed: true },
    )
    expect(failedImageRow.statusTone).toBe('failed')

    const nonMediaRow = summarizeChangeSet(
      {
        kind: CHANGE_SET_KIND.SCRIPT,
        status: CHANGE_SET_STATUS.APPLIED,
        chapterId: 1,
        proposed: { title: '初入' },
      },
      { mediaFailed: true },
    )
    expect(nonMediaRow.statusTone).toBe('done')
  })

  it('identifies retryable creative runs including asset image and conversation runs', () => {
    expect(isRetryableCreativeRun({ status: 'FAILED', operationType: CREATIVE_OPERATION.GENERATE_ASSET_IMAGE })).toBe(true)
    expect(isRetryableCreativeRun({ status: 'CANCELLED', operationType: CREATIVE_OPERATION.GENERATE_ASSET_IMAGE })).toBe(true)
    expect(isRetryableCreativeRun({ status: 'FAILED', operationType: CREATIVE_OPERATION.ASSISTANT_CHAT })).toBe(true)
    expect(isRetryableCreativeRun({ status: 'COMPLETED', operationType: CREATIVE_OPERATION.GENERATE_ASSET_IMAGE })).toBe(false)
    expect(isRetryableCreativeRun({ status: 'ACTIVE', operationType: CREATIVE_OPERATION.GENERATE_ASSET_IMAGE })).toBe(false)
    expect(isRetryableCreativeRun({ status: 'FAILED', operationType: CREATIVE_OPERATION.GENERATE_PROMPT_DRAFT })).toBe(false)
  })
})
