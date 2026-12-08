import { describe, expect, it } from 'vitest'
import { createUser, filterUsers, listUsers } from './users'
import { demoUsers } from '@/mocks/users'
import { formatDate, formatNumber } from '@/utils/format'

describe('模拟业务接口', () => {
  it('姓名、邮箱、部门匹配和状态筛选组合生效', () => {
    expect(filterUsers(demoUsers, { keyword: '前端', status: 'active' })).toHaveLength(2)
    expect(filterUsers(demoUsers, { keyword: ' CHENCHEN@ ', status: '' })[0]?.id).toBe('DEMO-001')
    expect(filterUsers(demoUsers, { keyword: '不存在', status: '' })).toHaveLength(0)
  })
  it('异步查询返回副本，不泄漏可变数据', async () => {
    const result = await listUsers({ keyword: '陈晨', status: '' })
    result[0]!.name = '不应修改原始数据'
    expect((await listUsers({ keyword: '陈晨', status: '' }))[0]?.name).toBe('陈晨')
  })
  it('新增成员可查询，重复邮箱被拒绝', async () => {
    const input = { name: '新增测试', email: 'created@example.com', department: '前端平台部', role: '普通成员', status: 'pending' as const }
    const user = await createUser(input)
    expect(user.id).toMatch(/^DEMO-/)
    expect(await listUsers({ keyword: input.email, status: '' })).toHaveLength(1)
    await expect(createUser({ ...input, email: 'CREATED@example.com' })).rejects.toThrow('该邮箱已存在')
  })
  it('格式化数据和无效日期', () => {
    expect(formatNumber(12800)).toBe('12,800')
    expect(formatDate('invalid')).toBe('—')
    expect(formatDate('2026-09-01')).toContain('2026')
  })
})
