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
    expect(feedback.message).not.toContain('SKIP')
  })

  it('surfaces a failed run', () => {
    const feedback = scanFeedback([log(1012, 0, 0, 'FAILED', '组件入口路径越界')], 1011)
    expect(feedback.type).toBe('warning')
    expect(feedback.message).toContain('扫描失败')
    expect(feedback.message).toContain('基础组件库')
  })

  it('includes previous failures, skipped repositories and drafts even from partial failures', () => {
    const feedback = scanFeedback([
      log(1020, 4, 1), log(1019, 0, 0, 'SKIPPED'),
      { ...log(1018, 2, 0, 'FAILED'), systemName: '工程甲' }, log(1017, 20, 0),
    ], 1017)
    expect(feedback.type).toBe('warning')
    expect(feedback.message).toContain('成功 1 个，失败 1 个，已跳过 1 个')
    expect(feedback.message).toContain('工程甲')
    expect(feedback.message).toContain('生成 6 个组件草稿')
  })

  it('warns when logs are missing', () => {
    expect(scanFeedback([log(1002, 0, 4)], 1002).message).toContain('没有执行记录')
    expect(scanFeedback([], 0).type).toBe('warning')
    expect(scanFeedback([log(1003, 2, 0)], 1002, 2).message).toContain('记录不全')
  })
})
