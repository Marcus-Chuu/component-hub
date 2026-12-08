import type { UserRecord } from '@/types/user'

/** 虚构用户；邮箱使用保留的 example.com 域名。 */
export const demoUsers: UserRecord[] = [
  { id: 'DEMO-001', name: '陈晨', email: 'chenchen@example.com', department: '前端平台部', role: '维护者', status: 'active', joinedAt: '2026-09-01' },
  { id: 'DEMO-002', name: '林悦', email: 'linyue@example.com', department: '数据平台部', role: '普通成员', status: 'active', joinedAt: '2026-09-03' },
  { id: 'DEMO-003', name: '周宁', email: 'zhouning@example.com', department: '业务平台部', role: '管理员', status: 'pending', joinedAt: '2026-09-07' },
  { id: 'DEMO-004', name: '许岚', email: 'xulan@example.com', department: '前端平台部', role: '普通成员', status: 'disabled', joinedAt: '2026-09-08' },
  { id: 'DEMO-005', name: '陆泽', email: 'luze@example.com', department: '数据平台部', role: '维护者', status: 'active', joinedAt: '2026-09-11' },
  { id: 'DEMO-006', name: '方可', email: 'fangke@example.com', department: '业务平台部', role: '普通成员', status: 'pending', joinedAt: '2026-09-14' },
  { id: 'DEMO-007', name: '苏禾', email: 'suhe@example.com', department: '前端平台部', role: '普通成员', status: 'active', joinedAt: '2026-09-18' },
  { id: 'DEMO-008', name: '顾言', email: 'guyan@example.com', department: '数据平台部', role: '维护者', status: 'active', joinedAt: '2026-09-20' },
]
