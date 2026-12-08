import { describe, expect, it } from 'vitest'
import { matchCategoryId } from './categoryMatch'
import type { CategoryItem } from '../api/admin'

const category = (id: number, name: string, componentType: string, departmentId: number, enabled = true): CategoryItem => ({
  id, code: `C${id}`, name, componentType, departmentId, departmentName: '前端平台部',
  sortNo: 10, enabled, visible: true, iconName: '', remark: '', componentCount: 0, versionLock: 1,
})

const categories = [
  category(1, '表单组件', 'BASE', 1),
  category(2, '数据展示', 'BASE', 1),
  category(3, '业务模块', 'BUSINESS', 1),
  category(4, '数据展示', 'BASE', 2),
  category(5, '已停用分类', 'BASE', 1, false),
]

describe('categoryMatch', () => {
  it('matches an enabled category of the same type and department', () => {
    expect(matchCategoryId(categories, 'BASE', 1, '数据展示')).toBe(2)
    expect(matchCategoryId(categories, 'BUSINESS', 1, '业务模块')).toBe(3)
    // 与模型输出的空白和大小写差异无关
    expect(matchCategoryId(categories, 'BASE', 1, ' 表单组件 ')).toBe(1)
  })

  it('keeps the department scope so同名分类不会串部门', () => {
    expect(matchCategoryId(categories, 'BASE', 2, '数据展示')).toBe(4)
    expect(matchCategoryId(categories, 'BASE', 3, '数据展示')).toBeUndefined()
  })

  it('ignores disabled categories, wrong types and unknown names', () => {
    expect(matchCategoryId(categories, 'BASE', 1, '已停用分类')).toBeUndefined()
    expect(matchCategoryId(categories, 'BASE', 1, '业务模块')).toBeUndefined()
    expect(matchCategoryId(categories, 'BASE', 1, '不存在的分类')).toBeUndefined()
    expect(matchCategoryId(categories, 'BASE', 1, '')).toBeUndefined()
    expect(matchCategoryId(categories, 'BASE', 1, undefined)).toBeUndefined()
  })
})
