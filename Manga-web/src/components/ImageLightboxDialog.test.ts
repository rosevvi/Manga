import { describe, expect, it } from 'vitest'
import { clampLightboxZoom, IMAGE_LIGHTBOX_ZOOM } from './ImageLightboxDialog'

describe('clampLightboxZoom', () => {
  it('clamps zoom ratio within supported min and max bounds', () => {
    expect(clampLightboxZoom(0.2)).toBe(IMAGE_LIGHTBOX_ZOOM.min)
    expect(clampLightboxZoom(1)).toBe(1)
    expect(clampLightboxZoom(2.25)).toBe(2.25)
    expect(clampLightboxZoom(10)).toBe(IMAGE_LIGHTBOX_ZOOM.max)
  })

  it('rounds floating-point step increments cleanly', () => {
    expect(clampLightboxZoom(1 + 0.1 + 0.2)).toBe(1.3)
  })
})
