import { describe, expect, it, beforeEach } from 'vitest'
import { toast, useToastStore } from './toastStore'

describe('toastStore', () => {
  beforeEach(() => {
    toast.clear()
  })

  it('pushes error and success toasts in newest-first order and supports dismiss', () => {
    const firstId = toast.error('服务器内部错误', '图片上传失败')
    const secondId = toast.success('项目已保存')

    const items = useToastStore.getState().items
    expect(items).toHaveLength(2)
    expect(items[0]).toMatchObject({ id: secondId, variant: 'success', message: '项目已保存' })
    expect(items[1]).toMatchObject({
      id: firstId,
      variant: 'error',
      title: '图片上传失败',
      message: '服务器内部错误',
    })

    toast.dismiss(firstId)
    expect(useToastStore.getState().items).toHaveLength(1)
    expect(useToastStore.getState().items[0].id).toBe(secondId)
  })

  it('deduplicates identical active messages and caps max visible count', () => {
    toast.error('服务器内部错误', '图片上传失败')
    toast.error('服务器内部错误', '图片上传失败')
    expect(useToastStore.getState().items).toHaveLength(1)

    toast.error('错误 1')
    toast.error('错误 2')
    toast.error('错误 3')
    toast.error('错误 4')
    toast.error('错误 5')
    expect(useToastStore.getState().items).toHaveLength(4)
    expect(useToastStore.getState().items[0].message).toBe('错误 5')
  })

  it('ignores blank messages', () => {
    expect(toast.error('   ')).toBe('')
    expect(useToastStore.getState().items).toHaveLength(0)
  })
})
