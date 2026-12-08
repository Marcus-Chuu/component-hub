import { describe, expect, it } from 'vitest'
import { scanFeedback } from './autoScanFeedback'
import type { AutoScanLog } from '../../api/admin'

const log = (id: number, componentCount: number, skippedCount: number, status = 'SUCCESS', errorMessage?: string): AutoScanLog => ({
  id, systemId: 1, systemName: '基础组件库', commitId: 'abc1234', status, componentCount, skippedCount, errorMessage,
  createdAt: '2026-10-08 17:30:00',
})

describe('auto scan feedback', () => {
  it('reports how many drafts were created and files skipped', () => {
    const feedback = scanFeedback([log(1010, 6, 4), log(1002, 0, 4)], 1002)
    expect(feedback.type).toBe('success')
    expect(feedback.message).toContain('生成 6 个组件草稿')
    expect(feedback.message).toContain('跳过 4 个非组件文件')
    expect(feedback.message).toContain('待发布草稿')
  })

  it('explains a run that produced no new draft', () => {
    const feedback = scanFeedback([log(1011, 0, 4)], 1010)
    expect(feedback.type).toBe('warning')
    expect(feedback.message).toContain('没有生成新草稿')
    expect(feedback.message).toContain('SKIP')
  })

  it('surfaces a failed run', () => {
    const feedback = scanFeedback([log(1012, 0, 0, 'FAILED', '组件入口路径越界')], 1011)
    expect(feedback.type).toBe('warning')
    expect(feedback.message).toContain('扫描失败')
    expect(feedback.message).toContain('组件入口路径越界')
  })

  it('warns when no log row was produced at all', () => {
    // 定时任务因提交号未变化而整体跳过时，只会在后端日志留下记录
    expect(scanFeedback([log(1002, 0, 4)], 1002)).toEqual({
      type: 'warning',
      message: '扫描结束，但没有产生新的执行记录；请查看后端日志确认仓库是否可访问',
    })
    expect(scanFeedback([], 0).type).toBe('warning')
  })
})
