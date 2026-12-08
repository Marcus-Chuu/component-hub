import { demoUsers } from '@/mocks/users'
import type { UserInput, UserQuery, UserRecord } from '@/types/user'

// 仿异步接口，不访问网络；页面刷新会重新加载数据，不向 Component Hub 写入数据。
const users = demoUsers.map((user) => ({ ...user }))
const delay = () => new Promise<void>((resolve) => setTimeout(resolve, 180))

export function filterUsers(records: UserRecord[], query: UserQuery): UserRecord[] {
  const keyword = query.keyword.trim().toLocaleLowerCase()
  return records.filter((user) => (!query.status || user.status === query.status)
    && (!keyword || `${user.name} ${user.email} ${user.department}`.toLocaleLowerCase().includes(keyword)))
}

export async function listUsers(query: UserQuery): Promise<UserRecord[]> {
  await delay()
  return filterUsers(users, query).map((user) => ({ ...user }))
}

export async function createUser(input: UserInput): Promise<UserRecord> {
  await delay()
  if (users.some((user) => user.email.toLowerCase() === input.email.toLowerCase())) throw new Error('该邮箱已存在')
  const user = { ...input, id: `DEMO-${crypto.randomUUID()}`, joinedAt: new Date().toISOString().slice(0, 10) }
  users.unshift(user)
  return { ...user }
}
