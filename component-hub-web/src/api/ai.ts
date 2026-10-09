import { http, authToken, type ApiResponse } from './http'
import type { ComponentPreview } from './catalog'

export interface AiDraft {
  name: string; code: string; componentType: string; categoryName?: string; summary: string; usageGuide: string; accessibilityGuide: string; compatibilityGuide: string; tags: string[]
  props: Array<{ name: string; description: string; dataType: string; defaultValue: string; required: boolean; optionalValues: string; versionNo: string; sortNo: number }>
  events: Array<{ name: string; description: string; callbackParams: string; triggerTiming: string; returnType: string; versionNo: string; sortNo: number }>
  slots: Array<{ name: string; description: string; slotProps: string; fallbackContent: string; versionNo: string; sortNo: number }>
  methods: Array<{ name: string; description: string; methodParams: string; returnType: string; asyncMethod: boolean; versionNo: string; sortNo: number }>
  cssVariables: Array<{ name: string; description: string; defaultValue: string; scopeName: string; versionNo: string; sortNo: number }>
  dependencies: Array<{ packageName: string; versionRange: string; dependencyType: 'RUNTIME' | 'PEER' | 'STYLE'; required: boolean; description: string; sortNo: number }>
  examples: Array<{ title: string; framework: string; description: string; sourceCode: string; sortNo: number }>
  preview?: ComponentPreview
}
export interface AiResult { taskId: number; draft: AiDraft; sourceType: string; sourceSummary: string; confidence: number; warnings: string[]; generationMode: string; modelName: string }
export interface AiStatus { id: number; status: string; stage: string; progress: number; errorCode?: string; errorMessage?: string }
export interface AiConfig { models: Array<{ code: string; name: string }>; defaultModel: string }

export const aiApi = {
  async config() { return (await http.get<ApiResponse<AiConfig>>('/admin/ai/tasks/config')).data.data },
  async createRepository(payload: { systemId: number; componentType: string; modelName: string; branch: string; entryPath: string; guidance?: string }) { return (await http.post<ApiResponse<{ taskId: number }>>('/admin/ai/tasks/repository', payload)).data.data },
  async createRepositoryUpload(payload: { systemId: number; componentType: string; modelName: string; branch: string; guidance?: string; file: File }) {
    const form = new FormData()
    form.append('systemId', String(payload.systemId))
    form.append('componentType', payload.componentType)
    form.append('modelName', payload.modelName)
    form.append('branch', payload.branch)
    if (payload.guidance) form.append('guidance', payload.guidance)
    form.append('file', payload.file)
    return (await http.post<ApiResponse<{ taskId: number }>>('/admin/ai/tasks/repository/upload', form, { timeout: 30000 })).data.data
  },
  async createFile(payload: { systemId?: number; componentType: string; modelName: string; guidance?: string; file: File }) {
    const form = new FormData(); if (payload.systemId) form.append('systemId', String(payload.systemId)); form.append('componentType', payload.componentType); form.append('modelName', payload.modelName); if (payload.guidance) form.append('guidance', payload.guidance); form.append('file', payload.file)
    return (await http.post<ApiResponse<{ taskId: number }>>('/admin/ai/tasks/file', form, { timeout: 30000 })).data.data
  },
  async status(id: number) { return (await http.get<ApiResponse<AiStatus>>(`/admin/ai/tasks/${id}`)).data.data },
  async result(id: number) { return (await http.get<ApiResponse<AiResult>>(`/admin/ai/tasks/${id}/result`)).data.data },
  async cancel(id: number) { await http.post(`/admin/ai/tasks/${id}/cancel`) },
  async stream(id: number, onEvent: (event: { type: string; stage: string; progress: number; message: string }) => void) {
    const response = await fetch(`/api/admin/ai/tasks/${id}/events`, { headers: { Authorization: `Bearer ${authToken()}` } })
    if (!response.ok || !response.body) throw new Error('无法连接解析进度流')
    const reader = response.body.getReader(); const decoder = new TextDecoder(); let buffer = ''
    while (true) {
      const { done, value } = await reader.read(); if (done) break
      buffer += decoder.decode(value, { stream: true }).replace(/\r\n?/g, '\n')
      const blocks = buffer.split('\n\n'); buffer = blocks.pop() ?? ''
      for (const block of blocks) {
        const line = block.split('\n').find((item) => item.startsWith('data:'))
        if (!line) continue
        const payload = line.slice(5).trim()
        if (!payload) continue
        try { onEvent(JSON.parse(payload)) } catch { /* 忽略无法解析的事件块 */ }
      }
    }
  },
}
