import { describe, expect, it } from 'vitest'
import { VIDEO_GENERATION_MODE } from '@/constants/generation'
import {
  buildVideoMentionOptions,
  buildVideoReferenceHints,
  filterVideoMentionOptions,
  findActiveMentionQuery,
  insertMentionToken,
  recommendVideoDuration,
} from './videoPromptHelpers'
import type { VideoMediaSelection } from './videoMediaReferences'

describe('videoPromptHelpers', () => {
  it('recommends video duration accurately for dialogue length, shot duration, and overflow', () => {
    expect(recommendVideoDuration({ dialogue: '', durationSeconds: 4, content: '简洁静景' }).seconds).toBe(4)

    const shot27 = recommendVideoDuration({
      dialogue: '「将《太阴吐纳练气诀》与《月华纪要秘旨》交出，我等可以只废去你修为。」',
      durationSeconds: 4,
      content: '黑暗中一道白光刺破黑暗',
    })
    expect(shot27.seconds).toBe(8)
    expect(shot27.hasDialogue).toBe(true)
    expect(shot27.exceedsMax).toBe(false)

    const withSpeakerPrefix = recommendVideoDuration({
      dialogue: '冷峻女声：将秘籍交出。',
      durationSeconds: 4,
      content: '',
    })
    expect(withSpeakerPrefix.dialogueUnits).toBe(5)
    expect(withSpeakerPrefix.seconds).toBe(4)

    const overflow = recommendVideoDuration({
      dialogue: '这是一段非常漫长的仙侠宗门宣判台词'.repeat(4),
      durationSeconds: 5,
      content: '',
    })
    expect(overflow.seconds).toBe(12)
    expect(overflow.exceedsMax).toBe(true)
  })

  it('builds video reference hints matching active video generation mode', () => {
    const keyframeSelection: VideoMediaSelection = {
      mode: VIDEO_GENERATION_MODE.KEYFRAME,
      firstFrame: { value: '/uploads/f1.png', previewUrl: '/uploads/f1.png', label: '镜头首帧' },
      lastFrame: { value: '/uploads/f2.png', previewUrl: '/uploads/f2.png', label: '镜头尾帧' },
      referenceImages: [{ value: '/uploads/r1.png', previewUrl: '/uploads/r1.png', label: '陆江仙' }],
      referenceAudios: [],
    }
    expect(buildVideoReferenceHints(keyframeSelection)).toEqual([
      { token: '@FirstFrame', kind: 'FIRST_FRAME', label: '镜头首帧' },
      { token: '@LastFrame', kind: 'LAST_FRAME', label: '镜头尾帧' },
    ])

    const refSelection: VideoMediaSelection = {
      ...keyframeSelection,
      mode: VIDEO_GENERATION_MODE.REFERENCE,
      referenceAudios: [{ value: '/uploads/a1.mp3', previewUrl: '/uploads/a1.mp3', label: '冷峻女声.mp3' }],
    }
    expect(buildVideoReferenceHints(refSelection)).toEqual([
      { token: '@Picture1', kind: 'IMAGE', label: '陆江仙' },
      { token: '@Audio1', kind: 'AUDIO', label: '冷峻女声.mp3' },
    ])

    expect(buildVideoReferenceHints({ ...refSelection, mode: VIDEO_GENERATION_MODE.TEXT })).toEqual([])
  })

  it('builds deduplicated @ mention options with bound media before attachable chapter assets', () => {
    const selection: VideoMediaSelection = {
      mode: VIDEO_GENERATION_MODE.REFERENCE,
      firstFrame: null,
      lastFrame: null,
      referenceImages: [{ value: '/uploads/front.png', previewUrl: '/uploads/front.png', label: '陆江仙 · 正面' }],
      referenceAudios: [{ value: '/uploads/voice.mp3', previewUrl: '/uploads/voice.mp3', label: '女声.mp3' }],
    }
    const chapterAssets = [
      {
        id: 10,
        assetKind: 'CHARACTER',
        fields: { displayName: '陆江仙' },
        visuals: [
          { id: 101, displayName: '正面', previewUrl: '/uploads/front.png' },
          { id: 102, displayName: '三视图', previewUrl: '/uploads/turn.png' },
        ],
      },
    ]
    const options = buildVideoMentionOptions(selection, chapterAssets, {
      value: '/uploads/shot.png',
      previewUrl: '/uploads/shot.png',
      label: '当前镜头 · 梦魇白光',
    })

    expect(options.map((item) => item.tokenEn)).toEqual(['@Picture1', '@Audio1', '@Picture+', '@Picture+'])
    expect(options[0].attached).toBe(true)
    expect(options[1].attached).toBe(true)
    expect(options[2].label).toBe('当前镜头 · 梦魇白光')
    expect(options[3].label).toBe('陆江仙 · 三视图')
    expect(filterVideoMentionOptions(options, '音频')).toHaveLength(1)
    expect(filterVideoMentionOptions(options, '三视图')).toHaveLength(1)
  })

  it('detects active @ queries safely and inserts tokens cleanly', () => {
    expect(findActiveMentionQuery('Animate @pic', 12)).toEqual({ start: 8, end: 12, query: 'pic' })
    expect(findActiveMentionQuery('角色@图1', 5)).toEqual({ start: 2, end: 5, query: '图1' })
    expect(findActiveMentionQuery('email test@pic', 14)).toBeNull()
    expect(findActiveMentionQuery('hello @pic world', 16)).toBeNull()

    const inserted = insertMentionToken('Animate @pic smoothly', 8, 12, '@Picture1')
    expect(inserted).toEqual({ nextText: 'Animate @Picture1 smoothly', nextCursor: 17 })

    const atEnd = insertMentionToken('Animate @', 8, 9, '@Picture1')
    expect(atEnd).toEqual({ nextText: 'Animate @Picture1 ', nextCursor: 18 })
  })
})
