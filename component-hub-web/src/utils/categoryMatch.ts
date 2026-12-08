import type { CategoryItem } from '../api/admin'

/**
 * description : 把 AI 给出的分类名称匹配成可选分类主键
 * AI 只能从提示词里给出的分类清单中选择，这里再按组件类型、所属部门与启用状态校验一次，匹配不到就不填
 *
 * @param categories 当前用户可见的分类
 * @param componentType 组件类型
 * @param departmentId 所属部门
 * @param categoryName AI 给出的分类名称
 * @returns 分类主键，匹配不到时为 undefined
 */
export function matchCategoryId(categories: CategoryItem[], componentType: string,
                                departmentId: number | undefined, categoryName?: string): number | undefined {
  const target = (categoryName || '').trim().toLowerCase()
  if (!target) return undefined
  const hit = categories.find((item) => item.enabled
    && item.componentType === componentType
    && (departmentId === undefined || item.departmentId === departmentId)
    && (item.name || '').trim().toLowerCase() === target)
  return hit?.id
}
