import { describe, expect, it } from 'vitest'
import { useConfirmStore } from './confirmStore'

describe('useConfirmStore', () => {
  it('resolves confirm promise and prevents stacked dialogs', async () => {
    const first = useConfirmStore.getState().confirm({
      title: 'Delete',
      message: 'Are you sure?',
      confirmLabel: 'Confirm',
      danger: true,
    })
    expect(useConfirmStore.getState().request?.title).toBe('Delete')

    // 二次并发调用直接返回 false，不叠加弹窗
    const duplicate = await useConfirmStore.getState().confirm({
      title: 'Second',
      message: 'Ignored',
      confirmLabel: 'OK',
    })
    expect(duplicate).toBe(false)

    useConfirmStore.getState().resolve(true)
    await expect(first).resolves.toBe(true)
    expect(useConfirmStore.getState().request).toBeNull()
  })
})
