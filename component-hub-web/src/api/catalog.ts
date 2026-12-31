import { http, type ApiResponse } from './http'

export type ComponentType = 'BASE' | 'BUSINESS'

export interface DepartmentItem {
  id: number
  code: string
  name: string
}

export interface SystemItem {
  id: number
  code: string
  name: string
}

export interface CategoryItem {
  id: number
  code: string
  name: string
  componentType: ComponentType
  sortNo: number
}

export interface ComponentSummary {
  id: number
  code: string
  name: string
  componentType: ComponentType
  categoryName: string
  systemName: string
  versionNo: string
  viewCount: number
  updatedAt: string
}

export interface ComponentProp {
  id: number
  name: string
  description: string
  dataType: string
  defaultValue: string
  required: number
  optionalValues: string
  versionNo: string
  sortNo: number
}

export interface ComponentEvent {
  id: number
  name: string
  description: string
  callbackParams: string
  triggerTiming: string
  returnType: string
  versionNo: string
  sortNo: number
}

export interface ComponentSlot { id: number; name: string; description: string; slotProps: string; fallbackContent: string; versionNo: string; sortNo: number }
export interface ComponentMethod { id: number; name: string; description: string; methodParams: string; returnType: string; asyncMethod: number; versionNo: string; sortNo: number }
export interface ComponentCssVariable { id: number; name: string; description: string; defaultValue: string; scopeName: string; versionNo: string; sortNo: number }
export interface ComponentDependency { id: number; packageName: string; versionRange: string; dependencyType: 'RUNTIME' | 'PEER' | 'STYLE'; required: number; description: string; sortNo: number }

export interface ComponentExample {
  id: number
  title: string
  framework: string
  description: string
  sourceCode: string
  sortNo: number
}

export interface ComponentPreview {
  entryFile: string
  files: Record<string, string>
  defaultSlot: string
  warnings: string[]
}

export interface ComponentDetail {
  basicInfo: ComponentSummary & {
    departmentName: string
    maintainerName: string
    status: string
    summary: string
    usageGuide: string
    accessibilityGuide: string
    compatibilityGuide: string
  }
  props: ComponentProp[]
  events: ComponentEvent[]
  slots: ComponentSlot[]
  methods: ComponentMethod[]
  cssVariables: ComponentCssVariable[]
  dependencies: ComponentDependency[]
  examples: ComponentExample[]
  tags: string[]
  images: Array<{ id: number; originalName: string; url: string; imageType: string; sortNo: number }>
  preview?: ComponentPreview
}

export interface PageResponse<T> {
  records: T[]
  pageNo: number
  pageSize: number
  total: number
}

export interface SystemCoverage {
  systemId: number
  systemCode: string
  systemName: string
  componentCount: number
}

export interface HomeOverview {
  componentCount: number
  publishedCount: number
  systemCount: number
  totalViews: number
  coverage: SystemCoverage[]
}

export interface ComponentQuery {
  keyword?: string
  componentType?: ComponentType
  departmentId?: number
  systemId?: number
  categoryId?: number
  pageNo?: number
  pageSize?: number
}

export const catalogApi = {
  async overview() {
    return (await http.get<ApiResponse<HomeOverview>>('/home/overview')).data.data
  },
  async recent(limit = 5) {
    return (await http.get<ApiResponse<ComponentSummary[]>>('/home/recent-components', { params: { limit } })).data.data
  },
  async hot(limit = 5) {
    return (await http.get<ApiResponse<ComponentSummary[]>>('/home/hot-components', { params: { limit } })).data.data
  },
  async departments() {
    return (await http.get<ApiResponse<DepartmentItem[]>>('/public/departments')).data.data
  },
  async systems() {
    return (await http.get<ApiResponse<SystemItem[]>>('/public/systems')).data.data
  },
  async categories() {
    return (await http.get<ApiResponse<CategoryItem[]>>('/public/categories/tree')).data.data
  },
  async components(params: ComponentQuery, signal?: AbortSignal) {
    return (await http.get<ApiResponse<PageResponse<ComponentSummary>>>('/public/components', { params, signal })).data.data
  },
  async detail(code: string, signal?: AbortSignal) {
    return (await http.get<ApiResponse<ComponentDetail>>(`/public/components/${encodeURIComponent(code)}`, { signal })).data.data
  },
  async recordView(id: number) {
    await http.post(`/public/components/${id}/views`)
  },
}
