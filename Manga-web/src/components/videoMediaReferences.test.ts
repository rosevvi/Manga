import { describe, expect, it } from 'vitest'
import { VIDEO_GENERATION_MODE } from '@/constants/generation'
import {
  buildVideoMediaPayload,
  EMPTY_VIDEO_MEDIA_SELECTION,
  formatMediaLabel,
  isValidExternalMediaUrl,
  validateVideoMediaSelection,
  videoModeLabel,
} from './videoMediaReferences'

const sampleImg = (n: number) => ({
  value: `/uploads/video-refs/img-${n}.png`,
  previewUrl: `/uploads/video-refs/img-${n}.png`,
  label: `img-${n}.png`,
})

const sampleAudio = (n: number) => ({
  value: `/uploads/video-audios/voice-${n}.mp3`,
  previewUrl: `/uploads/video-audios/voice-${n}.mp3`,
  label: `voice-${n}.mp3`,
})

describe('videoMediaReferences', () => {
  it('使用配置返回的参考图上限', () => {
    const selection = { ...EMPTY_VIDEO_MEDIA_SELECTION, mode: VIDEO_GENERATION_MODE.REFERENCE,
      referenceImages: Array.from({ length: 9 }, (_, index) => sampleImg(index)),
    }
    expect(validateVideoMediaSelection(selection, 9)).toBeNull()
    expect(validateVideoMediaSelection(selection, 8)).toContain('最多支持 8 张')
  })

  it('validates mode requirements cleanly', () => {
    expect(validateVideoMediaSelection(EMPTY_VIDEO_MEDIA_SELECTION, 5)).toBeNull()

    expect(
      validateVideoMediaSelection(
        { ...EMPTY_VIDEO_MEDIA_SELECTION, mode: VIDEO_GENERATION_MODE.KEYFRAME },
        5,
      ),
    ).toContain('至少选择首帧图或尾帧图')

    expect(
      validateVideoMediaSelection(
        { ...EMPTY_VIDEO_MEDIA_SELECTION, mode: VIDEO_GENERATION_MODE.KEYFRAME, lastFrame: sampleImg(1) },
        5,
      ),
    ).toBeNull()

    expect(
      validateVideoMediaSelection(
        { ...EMPTY_VIDEO_MEDIA_SELECTION, mode: VIDEO_GENERATION_MODE.REFERENCE },
        5,
      ),
    ).toContain('至少添加 1 张参考图或 1 段参考音频')

    expect(
      validateVideoMediaSelection(
        {
          ...EMPTY_VIDEO_MEDIA_SELECTION,
          mode: VIDEO_GENERATION_MODE.REFERENCE,
          referenceImages: [1, 2, 3, 4, 5, 6].map(sampleImg),
        },
        5,
      ),
    ).toContain('最多支持 5 张')

    expect(
      validateVideoMediaSelection(
        {
          ...EMPTY_VIDEO_MEDIA_SELECTION,
          mode: VIDEO_GENERATION_MODE.REFERENCE,
          referenceImages: [1, 2, 3, 4, 5, 6].map(sampleImg),
        },
        8,
      ),
    ).toBeNull()

    expect(
      validateVideoMediaSelection(
        {
          ...EMPTY_VIDEO_MEDIA_SELECTION,
          mode: VIDEO_GENERATION_MODE.REFERENCE,
          referenceAudios: [1, 2, 3, 4].map(sampleAudio),
        },
        8,
      ),
    ).toContain('最多支持 3 段')
  })

  it('builds strictly mutually-exclusive video payloads per mode', () => {
    expect(buildVideoMediaPayload(EMPTY_VIDEO_MEDIA_SELECTION)).toEqual({
      mode: VIDEO_GENERATION_MODE.TEXT,
    })

    expect(
      buildVideoMediaPayload({
        mode: VIDEO_GENERATION_MODE.KEYFRAME,
        firstFrame: sampleImg(1),
        lastFrame: sampleImg(2),
        referenceImages: [sampleImg(9)],
        referenceAudios: [sampleAudio(9)],
      }),
    ).toEqual({
      mode: VIDEO_GENERATION_MODE.KEYFRAME,
      firstFrameImage: '/uploads/video-refs/img-1.png',
      lastFrameImage: '/uploads/video-refs/img-2.png',
    })

    expect(
      buildVideoMediaPayload({
        mode: VIDEO_GENERATION_MODE.REFERENCE,
        firstFrame: sampleImg(9),
        lastFrame: null,
        referenceImages: [sampleImg(1), sampleImg(2)],
        referenceAudios: [sampleAudio(1)],
      }),
    ).toEqual({
      mode: VIDEO_GENERATION_MODE.REFERENCE,
      referenceImages: ['/uploads/video-refs/img-1.png', '/uploads/video-refs/img-2.png'],
      referenceAudios: ['/uploads/video-audios/voice-1.mp3'],
    })
  })

  it('validates external URLs and formats labels', () => {
    expect(isValidExternalMediaUrl('https://cdn.example.com/a.png?sig=1')).toBe(true)
    expect(isValidExternalMediaUrl('ftp://cdn.example.com/a.png')).toBe(false)
    expect(isValidExternalMediaUrl('https://user:pass@cdn.example.com/a.png')).toBe(false)
    expect(isValidExternalMediaUrl('https://cdn.example.com/a.png#frag')).toBe(false)
    expect(formatMediaLabel('https://cdn.example.com/path/hero%20shot.png?sig=1')).toBe('hero shot.png')
    expect(videoModeLabel('KEYFRAME')).toBe('首尾帧控制')
    expect(videoModeLabel('REFERENCE')).toBe('多模态参考')
    expect(videoModeLabel(null)).toBe('纯文生视频')
  })
})
