import { http, type ApiResponse } from './http'

export type UserRole = 'ADMIN' | 'MAINTAINER' | 'USER'
export type UserStatus = 'ENABLED' | 'DISABLED' | 'CANCELLED'
export interface ManagedUser {
  id: number; employeeNo: string; name: string; departmentId: number; departmentName: string
  status: UserStatus; roles: UserRole[]; createdAt: string; updatedAt: string; versionLock: number
}
export interface RoleOption { code: UserRole; name: string }
export interface UserQuery { keyword?: string; status?: UserStatus; role?: UserRole; departmentId?: number; pageNo: number; pageSize: number }
export interface CreateUser { employeeNo: string; name: string; departmentId: number; password: string; confirmPassword: string; roles: UserRole[] }

export const userManagementApi = {
  async list(params: UserQuery) { return (await http.get<ApiResponse<{ records: ManagedUser[]; total: number; pageNo: number; pageSize: number }>>('/admin/users', { params })).data.data },
  async roles() { return (await http.get<ApiResponse<RoleOption[]>>('/admin/users/roles')).data.data },
  async create(payload: CreateUser) { return (await http.post<ApiResponse<{ id: number }>>('/admin/users', payload)).data.data },
  async update(id: number, payload: {name: string; departmentId: number; versionLock: number}) { await http.put(`/admin/users/${id}`, payload) },
  async changeRoles(id: number, roles: UserRole[], versionLock: number) { await http.put(`/admin/users/${id}/roles`, { roles, versionLock }) },
  async changeStatus(id: number, status: 'ENABLED' | 'DISABLED', versionLock: number) { await http.put(`/admin/users/${id}/status`, { status, versionLock }) },
  async resetPassword(id: number, password: string, confirmPassword: string, versionLock: number) { await http.put(`/admin/users/${id}/password`, { password, confirmPassword, versionLock }) },
  async cancel(id: number, versionLock: number) { await http.post(`/admin/users/${id}/cancel`, { versionLock }) },
}
