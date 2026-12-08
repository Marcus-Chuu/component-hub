export type UserStatus = 'active' | 'pending' | 'disabled'
export interface UserRecord {
  id: string
  name: string
  email: string
  department: string
  role: string
  status: UserStatus
  joinedAt: string
}
export interface UserQuery { keyword: string; status: UserStatus | '' }
export type UserInput = Pick<UserRecord, 'name' | 'email' | 'department' | 'role' | 'status'>
