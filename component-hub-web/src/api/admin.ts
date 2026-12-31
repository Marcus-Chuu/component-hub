import { http, type ApiResponse } from './http'
import type { ComponentPreview } from './catalog'

export interface PropItem { id?: number; name: string; description: string; dataType: string; defaultValue: string; required: boolean; optionalValues: string; versionNo: string; sortNo: number }
export interface EventItem { id?: number; name: string; description: string; callbackParams: string; triggerTiming: string; returnType: string; versionNo: string; sortNo: number }
export interface SlotItem { id?: number; name: string; description: string; slotProps: string; fallbackContent: string; versionNo: string; sortNo: number }
export interface MethodItem { id?: number; name: string; description: string; methodParams: string; returnType: string; asyncMethod: boolean; versionNo: string; sortNo: number }
export interface CssVariableItem { id?: number; name: string; description: string; defaultValue: string; scopeName: string; versionNo: string; sortNo: number }
export interface DependencyItem { id?: number; packageName: string; versionRange: string; dependencyType: 'RUNTIME' | 'PEER' | 'STYLE'; required: boolean; description: string; sortNo: number }
export interface ExampleItem { id?: number; title: string; framework: string; description: string; sourceCode: string; sortNo: number }
export interface ComponentBasicInfo { name: string; code: string; componentType: string; categoryId?: number; systemId?: number; departmentId?: number; maintainerName: string; versionNo: string; tags: string[]; summary: string; usageGuide: string; accessibilityGuide: string; compatibilityGuide: string }
export interface ComponentDraft { basicInfo: ComponentBasicInfo; props: PropItem[]; events: EventItem[]; slots: SlotItem[]; methods: MethodItem[]; cssVariables: CssVariableItem[]; dependencies: DependencyItem[]; examples: ExampleItem[]; imageIds: number[]; versionLock?: number; preview?: ComponentPreview }
export interface ComponentDetail extends ComponentDraft { id: number; status: string; versionLock: number; images: { id: number; originalName: string; url: string; imageType: string; sortNo: number }[] }
export interface SaveResponse { id: number; code: string; status: string; versionLock: number }

export interface CategoryItem { id: number; code: string; name: string; componentType: string; departmentId: number; departmentName: string; sortNo: number; enabled: boolean; visible: boolean; iconName: string; remark: string; componentCount: number; versionLock: number }
export interface CategoryComponent { id: number; code: string; name: string; versionNo: string; status: string; updatedAt: string }

/** 管理端可见的业务系统：管理员拿到全部，维护者只拿到本部门 */
export interface AdminSystemItem { id: number; code: string; name: string; departmentId: number; departmentName: string }
export interface AdminSystemOptions { admin: boolean; items: AdminSystemItem[] }

export interface RepositoryItem { id: number; systemId: number; systemCode: string; systemName: string; departmentId: number; repoUrl: string; defaultBranch: string; pathAliases: string; enabled: boolean; remark: string; versionLock: number; username: string; hasAccessToken: boolean }
export type RepositoryPayload = Partial<RepositoryItem> & { accessToken?: string }

/** 自动扫描开关与运行配置 */
export interface AutoScanSetting { enabled: boolean; running: boolean; cron: string; overwrite: string; maxComponents: number; maxScanResults: number; model: string; repositories: number }
/** 单条自动扫描日志 */
export interface AutoScanLog { id: number; systemId: number; systemName: string; commitId?: string; status: string; componentCount: number; skippedCount: number; errorMessage?: string; createdAt: string }
/** 后台组件列表项（草稿待发布清单也用这个结构） */
export interface AdminComponentListItem { id: number; code: string; name: string; componentType: string; categoryName?: string; systemName?: string; departmentName?: string; versionNo?: string; status: string; versionLock: number; updatedAt: string }

export const adminApi = {
  async components(params: { keyword?: string; status?: string } = {}) {
    return (await http.get<ApiResponse<AdminComponentListItem[]>>('/admin/components', { params })).data.data
  },
  async component(id: number) { return (await http.get<ApiResponse<ComponentDetail>>(`/admin/components/${id}`)).data.data },
  async deleteComponent(id: number) { await http.delete(`/admin/components/${id}`) },
  async createComponent(payload: ComponentDraft) { return (await http.post<ApiResponse<SaveResponse>>('/admin/components', payload)).data.data },
  async updateComponent(id: number, payload: ComponentDraft) { return (await http.put<ApiResponse<SaveResponse>>(`/admin/components/${id}`, payload)).data.data },
  async publishComponent(id: number, versionLock: number) { return (await http.post<ApiResponse<SaveResponse>>(`/admin/components/${id}/publish`, { versionLock })).data.data },
  async uploadImage(file: File) {
    const form = new FormData(); form.append('file', file)
    return (await http.post<ApiResponse<{ id: number; originalName: string; url: string }>>('/admin/files/images', form)).data.data
  },
  async categories(keyword?: string) { return (await http.get<ApiResponse<CategoryItem[]>>('/admin/categories/tree', { params: { keyword } })).data.data },
  async categoryComponents(id: number, keyword?: string) { return (await http.get<ApiResponse<CategoryComponent[]>>(`/admin/categories/${id}/components`, { params: { keyword } })).data.data },
  async createCategory(payload: Omit<CategoryItem, 'id' | 'departmentName' | 'componentCount' | 'versionLock'> & { versionLock?: number }) { return (await http.post<ApiResponse<CategoryItem>>('/admin/categories', payload)).data.data },
  async updateCategory(id: number, payload: Partial<CategoryItem>) { return (await http.put<ApiResponse<CategoryItem>>(`/admin/categories/${id}`, payload)).data.data },
  async deleteCategory(id: number) { await http.delete(`/admin/categories/${id}`) },
  async systems() { return (await http.get<ApiResponse<AdminSystemOptions>>('/admin/systems')).data.data },
  async repositories() { return (await http.get<ApiResponse<RepositoryItem[]>>('/admin/system-repositories')).data.data },
  async repositoryBySystem(systemId: number) { return (await http.get<ApiResponse<RepositoryItem>>(`/admin/system-repositories/system/${systemId}`)).data.data },
  async createRepository(payload: RepositoryPayload) { return (await http.post<ApiResponse<RepositoryItem>>('/admin/system-repositories', payload)).data.data },
  async updateRepository(id: number, payload: RepositoryPayload) { return (await http.put<ApiResponse<RepositoryItem>>(`/admin/system-repositories/${id}`, payload)).data.data },
  async checkRepository(id: number) { return (await http.post<ApiResponse<{ available: boolean; message: string; branch: string }>>(`/admin/system-repositories/${id}/check`)).data.data },
  async autoScanSetting() { return (await http.get<ApiResponse<AutoScanSetting>>('/admin/ai/auto-draft')).data.data },
  async updateAutoScanSetting(enabled: boolean) { return (await http.put<ApiResponse<AutoScanSetting>>('/admin/ai/auto-draft', { enabled })).data.data },
  async updateAutoScanOverwrite(overwrite: 'SKIP' | 'OVERWRITE') {
    return (await http.put<ApiResponse<AutoScanSetting>>('/admin/ai/auto-draft/overwrite', { overwrite })).data.data
  },
  async runAutoScan() { return (await http.post<ApiResponse<{ started: boolean; message: string }>>('/admin/ai/auto-draft/run')).data.data },
  async autoScanLogs(pageNo: number, pageSize: number) {
    const page = await http.get<ApiResponse<{ records: AutoScanLog[]; pageNo: number; pageSize: number; total: number }>>('/admin/ai/auto-draft/logs', { params: { pageNo, pageSize } })
    return page.data.data
  },
}
