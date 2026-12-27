import { expect, it } from 'vitest'
import { creativeTaskName } from './creativeTaskEvents'

it('displays asset task names', () => {
  expect(creativeTaskName({ operationType: 'GENERATE_ASSET_IMAGE' }))
    .toBe('生成资产图片')
  expect(creativeTaskName({ operationType: 'EXTRACT_CHAPTER_ASSETS' })).toBe('识别章节资产')
})
