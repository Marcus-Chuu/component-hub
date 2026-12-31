// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElMessage, ElMessageBox } from 'element-plus'
import ComponentListView from './ComponentListView.vue'
import { adminApi } from '../../api/admin'

const push = vi.fn()
vi.mock('vue-router', () => ({ useRouter: () => ({ push }) }))
vi.mock('../../api/admin', () => ({
  adminApi: {
    components: vi.fn(),
    deleteComponent: vi.fn(),
  },
}))

const records = [
  {
    id: 101,
    code: 'HubButton',
    name: '企业按钮',
    componentType: 'BASE',
    categoryName: '通用操作',
    systemName: '基础组件库',
    versionNo: 'v1.2.0',
    status: 'PUBLISHED',
    versionLock: 2,
    updatedAt: '2026-12-08T10:20:00',
  },
  {
    id: 102,
    code: 'OrderCard',
    name: '订单摘要卡',
    componentType: 'BUSINESS',
    categoryName: '',
    systemName: '订单中心',
    versionNo: '',
    status: 'DRAFT',
    versionLock: 1,
    updatedAt: '2026-12-09T14:00:00',
  },
]

function mountList() {
  return mount(ComponentListView, {
    global: {
      plugins: [ElementPlus],
      stubs: { RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' } },
    },
  })
}

describe('ComponentListView', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(adminApi.components).mockResolvedValue(records as never)
    vi.mocked(adminApi.deleteComponent).mockResolvedValue(undefined as never)
    vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
    vi.spyOn(ElMessage, 'success').mockImplementation(() => undefined as never)
  })

  it('lists published and draft components with status and quick actions', async () => {
    const wrapper = mountList()
    await flushPromises()

    expect(adminApi.components).toHaveBeenCalledWith({ keyword: undefined, status: undefined })
    expect(wrapper.text()).toContain('企业按钮')
    expect(wrapper.text()).toContain('HubButton')
    expect(wrapper.text()).toContain('已发布')
    expect(wrapper.text()).toContain('草稿')
    expect(wrapper.text()).toContain('未分类')

    const publishedRow = wrapper.get('[data-component-id="101"]')
    expect(publishedRow.find('a[href="/components/HubButton"]').exists()).toBe(true)

    const draftRow = wrapper.get('[data-component-id="102"]')
    expect(draftRow.find('a').exists()).toBe(false)
    wrapper.unmount()
  })

  it('filters components by keyword and deletes after confirmation', async () => {
    const wrapper = mountList()
    await flushPromises()

    await wrapper.get('input[name="keyword"]').setValue('Order')
    await wrapper.get('.admin-filter-bar').trigger('submit')
    await flushPromises()
    expect(adminApi.components).toHaveBeenLastCalledWith({ keyword: 'Order', status: undefined })

    await wrapper.get('[data-component-id="102"] button.danger').trigger('click')
    await flushPromises()
    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(adminApi.deleteComponent).toHaveBeenCalledWith(102)
    expect(ElMessage.success).toHaveBeenCalledWith('组件已删除')
    wrapper.unmount()
  })
})
