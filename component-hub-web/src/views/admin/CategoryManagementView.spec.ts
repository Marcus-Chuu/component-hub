// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus, { ElMessage, ElMessageBox } from 'element-plus'
import CategoryManagementView from './CategoryManagementView.vue'
import { adminApi } from '../../api/admin'
import { authApi } from '../../api/auth'
import { useUserStore } from '../../stores/user'

vi.mock('../../api/admin', () => ({
  adminApi: {
    categories: vi.fn(),
    categoryComponents: vi.fn(),
    createCategory: vi.fn(),
    updateCategory: vi.fn(),
    deleteCategory: vi.fn(),
    systems: vi.fn(),
  },
}))

vi.mock('../../api/auth', () => ({
  authApi: { departments: vi.fn() },
  // 视图只用到 departments，这里补齐类型占位
  default: {},
}))

const categories = [
  { id: 1, code: 'DATA', name: '数据展示', componentType: 'BASE', departmentId: 2, departmentName: '研发一部', sortNo: 10, enabled: true, visible: true, iconName: 'folder', remark: '', componentCount: 3, versionLock: 1 },
  { id: 2, code: 'CHART', name: '图表', componentType: 'BASE', departmentId: 2, departmentName: '研发一部', sortNo: 20, enabled: true, visible: true, iconName: 'folder', remark: '', componentCount: 0, versionLock: 1 },
  { id: 3, code: 'ORDER', name: '订单卡片', componentType: 'BUSINESS', departmentId: 2, departmentName: '研发一部', sortNo: 30, enabled: true, visible: true, iconName: 'folder', remark: '', componentCount: 1, versionLock: 1 },
]

function mountView(roles: string[] = ['MAINTAINER'], departmentId = 2) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const user = useUserStore(pinia)
  user.profile = {
    id: 7, employeeNo: 'FE1001', name: '维护者', departmentId, departmentName: '研发一部', roles,
  }
  return mount(CategoryManagementView, { global: { plugins: [pinia, ElementPlus] } })
}

describe('CategoryManagementView', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(adminApi.categories).mockResolvedValue(categories as never)
    vi.mocked(adminApi.categoryComponents).mockResolvedValue([])
    vi.mocked(adminApi.deleteCategory).mockResolvedValue(undefined as never)
    vi.mocked(authApi.departments).mockResolvedValue([
      { id: 2, name: '研发一部' },
      { id: 3, name: '研发二部' },
    ] as never)
  })

  it('renders the tree and blocks deleting a category that still has components', async () => {
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('数据展示')
    expect(wrapper.text()).toContain('订单卡片')
    // 默认选中第一个分类（3 个组件）：删除按钮禁用且点击不会发起请求
    const removeButton = wrapper.find('.category-actions .danger-button')
    expect(removeButton.attributes('disabled')).toBeDefined()
    expect(removeButton.attributes('title')).toContain('3 个组件')

    await removeButton.trigger('click')
    await flushPromises()
    expect(adminApi.deleteCategory).not.toHaveBeenCalled()
  })

  it('deletes an empty category after confirmation and reloads the tree', async () => {
    const confirm = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
    const success = vi.spyOn(ElMessage, 'success').mockImplementation(() => undefined as never)
    const wrapper = mountView()
    await flushPromises()

    // 选中没有组件的分类
    const chart = wrapper.findAll('.category-tree section button').find((item) => item.text().includes('图表'))
    expect(chart).toBeTruthy()
    await chart!.trigger('click')
    await flushPromises()

    const removeButton = wrapper.find('.category-actions .danger-button')
    expect(removeButton.attributes('disabled')).toBeUndefined()
    await removeButton.trigger('click')
    await flushPromises()

    expect(confirm).toHaveBeenCalled()
    expect(adminApi.deleteCategory).toHaveBeenCalledWith(2)
    expect(success).toHaveBeenCalledWith('分类已删除')
    // 删除后重新拉取分类树
    expect(vi.mocked(adminApi.categories).mock.calls.length).toBeGreaterThan(1)
  })

  it('keeps the department fixed for maintainers and selectable for admins', async () => {
    const maintainer = mountView(['MAINTAINER'])
    await flushPromises()
    expect(maintainer.find('.category-form .readonly-field').text()).toContain('研发一部')
    expect(maintainer.find('.category-form .readonly-field').text()).toContain('只能管理本部门分类')

    const admin = mountView(['ADMIN'], 3)
    await flushPromises()
    expect(admin.find('.category-form .readonly-field').exists()).toBe(false)
    expect(admin.text()).toContain('所属部门')
  })
})
