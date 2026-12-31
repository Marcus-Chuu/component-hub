import { onBeforeUnmount, ref, toValue, type MaybeRefOrGetter } from 'vue'
import { isCancel } from 'axios'
import { ElMessage } from 'element-plus'
import { aiApi, type AiResult, type AiStatus } from '../api/ai'

/** 将后端任务状态转换为页面文案，未知状态仍保留原值用于排查。 */
export const taskLabel = (status: string) => ({ PENDING: '排队中', RUNNING: '执行中', COMPLETED: '已完成', FAILED: '失败', CANCELLED: '已取消', TIMEOUT: '超时' })[status] || status

/** 进度流和轮询使用相同的阶段文案，避免断线切换时显示内部阶段编码。 */
export function stageLabel(stage: string) {
  return ({
    pending: '等待任务领取', starting: '准备执行', 'repository-config': '读取仓库配置',
    'repository-sync': '同步仓库', 'locate-entry': '定位组件入口', 'dependency-analysis': '分析组件依赖',
    'file-upload': '读取文件', 'text-extraction': '抽取源码', 'ai-generation': '生成组件草稿',
    'rule-fallback': '规则兜底解析', 'model-queued': '等待模型配额', 'model-running': '模型正在生成', 'model-streaming': '正在接收模型输出',
    'result-validation': '整理解析结果', completed: '解析完成', interrupted: '执行已中断', failed: '解析失败', cancelled: '已取消',
  })[stage] || stage
}

interface TaskOptions {
  waitBudgetMs: MaybeRefOrGetter<number>
  onCreated: (id: number) => Promise<unknown>
  onSettled: () => unknown
}

/**
 * 管理一次页面内的 AI 任务执行，包括进度、断线轮询、取消和旧请求失效。
 * 文件选择、来源参数、路由及最近任务由页面负责，通过回调连接，不保存到全局状态。
 */
export function useAiTask(options: TaskOptions) {
  const running = ref(false)
  const taskId = ref<number>()
  const progress = ref(0)
  const stage = ref('等待开始')
  const phase = ref('')
  function updateProgress(code: string, percent: number | null, message?: string) {
    phase.value = code
    if (typeof percent === 'number' && Number.isFinite(percent)) progress.value = Math.max(0, Math.min(100, percent))
    stage.value = message && message !== code ? message : stageLabel(code)
    appendLog(stage.value)
  }
  const result = ref<AiResult | null>(null)
  const error = ref('')
  const logs = ref<string[]>([])
  let sequence = 0
  let streamAbort: AbortController | undefined
  const cancelledRuns = new Set<number>()

  /** 验证终态，服务端报告失败时保留可展示的错误信息。 */
  function completed(state: AiStatus) {
    if (['FAILED', 'CANCELLED', 'TIMEOUT'].includes(state.status))
      throw new Error(state.errorMessage || state.errorCode || '解析任务失败')
    return state.status === 'COMPLETED'
  }

  /** 防止重复日志或长任务无限增长占用页面内存。 */
  function appendLog(message: string) {
    if (!message || logs.value.at(-1) === message) return
    logs.value.push(message)
    if (logs.value.length > 200) logs.value.shift()
  }

  /** 只重试幂等读取，模型生成和任务创建始终由服务端控制，避免重复计费和入队。 */
  async function readStatus(id: number, current: () => boolean) {
    for (let attempt = 0; ; attempt++) {
      try { return await aiApi.status(id) }
      catch (error) {
        const code = (error as { response?: { status?: number } })?.response?.status
        if (isCancel(error) || !current() || attempt >= 3 || (code && ![408, 429, 502, 503, 504].includes(code))) throw error
        appendLog('暂时无法读取进度，正在重试（' + (attempt + 1) + '/3）')
        await new Promise(resolve => setTimeout(resolve, 1000 * 2 ** attempt))
        if (!current()) throw error
      }
    }
  }

  /** 进度流结束或断开后查询持久化状态，使用后端配置的等待窗口。 */
  async function poll(id: number, current: () => boolean) {
    const deadline = Date.now() + toValue(options.waitBudgetMs)
    while (Date.now() < deadline) {
      if (!current()) return
      const state = await readStatus(id, current)
      if (!current()) return
      updateProgress(state.stage, state.progress)
      if (completed(state)) return
      await new Promise(resolve => setTimeout(resolve, 2500))
    }
    throw new Error('解析超时，请稍后在任务记录中查看')
  }

  /** 接收流式进度，心跳不覆盖业务阶段，迟到事件不更新新任务。 */
  async function follow(id: number, current: () => boolean, signal: AbortSignal) {
    // 网关可能保留一条既无心跳也不关闭的连接。只断开进度流，后台任务继续执行。
    const stream = new AbortController()
    const disconnect = () => stream.abort()
    signal.addEventListener('abort', disconnect, { once: true })
    let idle = window.setTimeout(disconnect, 45000)
    try {
      await aiApi.stream(id, event => {
        window.clearTimeout(idle)
        if (stream.signal.aborted) return
        idle = window.setTimeout(disconnect, 45000)
        if (!current() || event.type === 'heartbeat') return
        updateProgress(event.stage, event.progress, event.type === 'task-status' ? undefined : event.message)
      }, stream.signal)
    } catch {
      if (!current()) return
      appendLog('进度连接中断，正在查询任务状态，请继续等待')
      return poll(id, current)
    } finally {
      window.clearTimeout(idle)
      signal.removeEventListener('abort', disconnect)
      disconnect()
    }
    if (current() && !completed(await readStatus(id, current))) await poll(id, current)
  }

  /** 创建或接续任务。创建请求尚未返回时的取消，会在任务 ID 返回后补发取消。 */
  async function run(create: (current: () => boolean) => Promise<{ taskId: number }>) {
    const run = ++sequence
    const current = () => run === sequence
    streamAbort?.abort()
    const controller = new AbortController()
    streamAbort = controller
    error.value = ''; result.value = null; taskId.value = undefined; logs.value = []
    running.value = true; updateProgress('pending', 0, '创建解析任务')
    try {
      const created = await create(current)
      if (!current()) {
        if (cancelledRuns.delete(run)) {
          try { await aiApi.cancel(created.taskId) }
          catch (cause) { if (!isCancel(cause)) ElMessage.error('任务已创建但取消失败，请在任务记录中查看状态') }
        }
        return
      }
      taskId.value = created.taskId
      await options.onCreated(created.taskId)
      if (!current()) return
      await follow(created.taskId, current, controller.signal)
      if (!current()) return
      const value = await aiApi.result(created.taskId)
      if (!current()) return
      result.value = value; updateProgress('completed', 100)
      ElMessage.success(value.generationMode === 'RULE_FALLBACK' ? '规则兜底解析完成，请重点人工检查' : 'AI 解析完成')
    } catch (cause: unknown) {
      if (!current() || isCancel(cause)) return
      const failure = cause as { response?: { data?: { code?: string; message?: string } }; message?: string }
      const message = failure?.response?.data?.message || failure?.message || '解析失败'
      const code = failure?.response?.data?.code
      error.value = code ? `[${code}] ${message}` : message
      if (!taskId.value) ElMessage.error(error.value)
    } finally {
      cancelledRuns.delete(run)
      if (current()) { running.value = false; options.onSettled() }
    }
  }

  /** 只在取消成功后切换页面状态，服务端已完成时保留后续完成结果。 */
  async function cancel() {
    try {
      if (taskId.value) await aiApi.cancel(taskId.value)
      else cancelledRuns.add(sequence)
      sequence++; streamAbort?.abort(); running.value = false; stage.value = '已取消'
    } catch (cause: unknown) {
      if (!isCancel(cause)) ElMessage.error((cause as { response?: { data?: { message?: string } } })?.response?.data?.message || '取消失败，请重试')
    }
  }

  onBeforeUnmount(() => { sequence++; streamAbort?.abort() })
  return { running, taskId, progress, stage, phase, result, error, logs, run, cancel }
}
