import type { AutoScanLog } from '../../api/admin'

export interface ScanFeedback {
  type: 'success' | 'warning'
  message: string
}

/**
 * description : 扫描结束后给出结论，让维护者知道这次到底做了什么
 * 自动扫描产出的是草稿，且同名组件按 overwrite 策略处理，因此"生成 0"也要说清原因
 *
 * @param logs 当前日志列表（第一页，最新在前）
 * @param previousLogId 触发前的最大日志主键
 * @return 提示类型与文案
 */
export function scanFeedback(logs: AutoScanLog[], previousLogId: number): ScanFeedback {
  const fresh = logs.find((item) => item.id > previousLogId)
  if (!fresh) {
    return { type: 'warning', message: '扫描结束，但没有产生新的执行记录；请查看后端日志确认仓库是否可访问' }
  }
  if (fresh.status !== 'SUCCESS') {
    return { type: 'warning', message: `扫描失败：${fresh.errorMessage || '请查看执行日志'}` }
  }
  if (fresh.componentCount === 0) {
    return {
      type: 'warning',
      message: `扫描完成：本次没有生成新草稿，跳过 ${fresh.skippedCount} 个非组件文件；同名组件已存在时会按 SKIP 策略跳过`,
    }
  }
  return {
    type: 'success',
    message: `扫描完成：生成 ${fresh.componentCount} 个组件草稿，跳过 ${fresh.skippedCount} 个非组件文件；可在下方「待发布草稿」打开并发布`,
  }
}
