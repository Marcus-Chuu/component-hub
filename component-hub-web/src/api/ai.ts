import { http, authToken, expireSession, type ApiResponse } from './http'
import type { ComponentDraft, ComponentBasicInfo } from './admin'
import type { DocumentSections } from '../utils/componentDocument'

/** AI 返回的文本和文档区块与编辑表单使用相同类型，避免两个接口的字段定义漂移。 */
export interface AiDraft extends Pick<ComponentBasicInfo,
  'name' | 'code' | 'componentType' | 'summary' | 'usageGuide' | 'accessibilityGuide' | 'compatibilityGuide' | 'tags'>,
  DocumentSections, Pick<ComponentDraft, 'preview'> {
  categoryName?: string
}
export interface AiResult { taskId: number; draft: AiDraft; sourceType: string; sourceSummary: string; confidence: number; warnings: string[]; generationMode: string; modelName: string }
export interface AiStatus { id: number; status: string; stage: string; progress: number; errorCode?: string; errorMessage?: string; systemId?: number; componentType?: string; entryPath?: string; sourceType?: string; modelName?: string; createdAt?: string }
export interface AiConfig { models: Array<{ code: string; name: string }>; defaultModel: string; maxWaitSeconds?: number }

export const aiApi = {
  async recent() { return (await http.get<ApiResponse<AiStatus[]>>('/admin/ai/tasks')).data.data },
  async retry(id: number) { return (await http.post<ApiResponse<{ taskId: number }>>(`/admin/ai/tasks/${id}/retry`)).data.data },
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
  async stream(id: number, onEvent: (event: { type: string; stage: string; progress: number | null; message: string }) => void, signal?: AbortSignal) {
    const token = authToken()
    if (!token) throw new Error('当前没有登录会话')
    const response = await fetch(`/api/admin/ai/tasks/${id}/events`, { headers: { Authorization: `Bearer ${token}` }, signal })
    if (response.status === 401) expireSession(token)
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
