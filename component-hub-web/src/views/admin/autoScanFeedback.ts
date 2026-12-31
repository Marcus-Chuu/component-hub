import type { AutoScanLog } from '../../api/admin'

export interface ScanFeedback {
  type: 'success' | 'warning'
  message: string
}

/**
 * 汇总手动触发以来各仓库的结果。部分失败的仓库也可能已经保存了草稿。
 */
export function scanFeedback(logs: AutoScanLog[], previousLogId: number, expected?: number): ScanFeedback {
  const fresh = logs.filter(item => item.id > previousLogId)
  if (!fresh.length) {
    return { type: 'warning', message: '本轮没有执行记录，请检查仓库、所属系统和部门是否启用，并查看后端日志。' }
  }
  const failed = fresh.filter(item => item.status === 'FAILED')
  const skipped = fresh.filter(item => item.status === 'SKIPPED').length
  const drafts = fresh.reduce((sum, item) => sum + item.componentCount, 0)
  const files = fresh.reduce((sum, item) => sum + item.skippedCount, 0)
  const missing = expected !== undefined && fresh.length < expected
  const counts = `成功 ${fresh.length - failed.length - skipped} 个，失败 ${failed.length} 个，已跳过 ${skipped} 个`
  const messages = [
    `本轮仓库扫描结果为${counts}。`,
    drafts ? `生成 ${drafts} 个组件草稿，可在「待发布草稿」查看。` : '没有生成新草稿，请查看执行说明。',
  ]
  if (files) messages.push(`跳过 ${files} 个非组件文件。`)
  if (failed.length) {
    const names = failed.slice(0, 3).map(item => item.systemName || `系统 ${item.systemId}`).join('、')
    messages.push(`${names}${failed.length > 3 ? '等' : ''}扫描失败，请查看执行日志。`)
  }
  if (missing) messages.push(`启动时有 ${expected} 个启用仓库，记录不全，请核对服务日志。`)
  return { type: failed.length || missing || !drafts ? 'warning' : 'success', message: messages.join('') }
}
