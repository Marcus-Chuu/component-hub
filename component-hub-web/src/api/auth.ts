import { http, type ApiResponse } from './http'

export interface UserProfile {
  id: number
  employeeNo: string
  name: string
  departmentId: number
  departmentName: string
  roles: string[]
  passwordChangeRequired?: boolean
}

export interface LoginResponse {
  accessToken: string
  expiresIn: number
  profile: UserProfile
}

export interface DepartmentItem { id: number; code: string; name: string }

export const authApi = {
  async changePassword(payload: { currentPassword: string; password: string; confirmPassword: string }) {
    await http.post('/auth/password', payload)
  },
  async login(employeeNo: string, password: string) {
    return (await http.post<ApiResponse<LoginResponse>>('/auth/login', { employeeNo, password })).data.data
  },
  async register(payload: { employeeNo: string; name: string; departmentId: number; password: string; confirmPassword: string }) {
    await http.post('/auth/register', payload)
  },
  async profile() {
    return (await http.get<ApiResponse<UserProfile>>('/auth/profile')).data.data
  },
  async departments() {
    return (await http.get<ApiResponse<DepartmentItem[]>>('/public/departments')).data.data
  },
}
