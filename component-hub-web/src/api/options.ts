import { http, type ApiResponse } from './http'

export type OptionKind = 'departments' | 'systems'
export type OptionStatus = 'ENABLED' | 'DISABLED'
export interface OptionReferences { users: number; systems: number; categories: number; components: number; repositories: number; tasks: number; scanLogs: number }
export interface ConfiguredOption {
  id: number; code: string; name: string; status: OptionStatus; departmentId?: number; departmentName?: string
  sortNo: number; versionLock: number; references: OptionReferences; createdAt: string; updatedAt: string
}
export interface OptionPayload { code: string; name: string; status: OptionStatus; departmentId?: number; sortNo?: number }
export const optionApi = {
  async list(kind: OptionKind, params: {keyword?: string; status?: OptionStatus} = {}) {
    return (await http.get<ApiResponse<ConfiguredOption[]>>(`/admin/options/${kind}`, { params })).data.data
  },
  async create(kind: OptionKind, option: OptionPayload) {
    return (await http.post<ApiResponse<{id: number}>>(`/admin/options/${kind}`, option)).data.data
  },
  async update(kind: OptionKind, id: number, option: OptionPayload, versionLock: number) {
    await http.put(`/admin/options/${kind}/${id}`, { option, versionLock })
  },
  async remove(kind: OptionKind, id: number, versionLock: number) {
    await http.delete(`/admin/options/${kind}/${id}`, { data: { versionLock } })
  },
}
