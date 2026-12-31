// @vitest-environment jsdom
import { nextTick } from 'vue'
import { beforeEach, describe, expect, it } from 'vitest'
import { useLibraryHistory } from './useLibraryHistory'

describe('收藏与最近浏览', () => {
  beforeEach(() => localStorage.clear())

  it('按账号隔离收藏，浏览后可以取消收藏', async () => {
    const entry = { name: '文件上传', code: 'Upload' }
    useLibraryHistory(1).toggleFavorite(entry)
    await nextTick()
    expect(useLibraryHistory(2).favorites.value).toEqual([])
    const history = useLibraryHistory(1)
    expect(history.favorites.value).toEqual([entry])
    history.toggleFavorite(entry)
    await nextTick()
    expect(useLibraryHistory(1).favorites.value).toEqual([])
  })

  it('最近浏览只保留 20 个不同的组件入口，重复浏览移到最前面', async () => {
    const history = useLibraryHistory(2)
    for (let i = 0; i < 24; i++) history.visit({ code: String(i), name: '按钮' })
    history.visit({ code: '12', name: '更新后的按钮' })
    await nextTick()
    const saved = useLibraryHistory(2).recent.value
    expect(saved).toHaveLength(20)
    expect(saved[0]).toEqual({ code: '12', name: '更新后的按钮' })
    expect(new Set(saved.map(item => item.code)).size).toBe(20)
  })
})
