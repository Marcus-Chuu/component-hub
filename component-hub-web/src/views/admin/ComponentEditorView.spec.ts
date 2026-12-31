// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus, { ElMessageBox, ElSelect, ElOption } from 'element-plus'
import ComponentEditorView from './ComponentEditorView.vue'
import { adminApi } from '../../api/admin'
import { authApi } from '../../api/auth'
import { PROFILE_STORAGE_KEY } from '../../api/http'

const push = vi.fn()

vi.mock('vue-router', () => ({
  useRoute: () => ({ params: { id: '1012' } }),
  useRouter: () => ({ push }),
  onBeforeRouteLeave: () => undefined,
}))
vi.mock('../../api/admin', () => ({
  adminApi: {
    systems: vi.fn(), categories: vi.fn(), component: vi.fn(), deleteComponent: vi.fn(),
    createComponent: vi.fn(), updateComponent: vi.fn(), publishComponent: vi.fn(), uploadImage: vi.fn(),
  },
}))
vi.mock('../../api/auth', () => ({ authApi: { departments: vi.fn() } }))

const detail = {
  id: 1012,
  status: 'PUBLISHED',
  versionLock: 3,
  basicInfo: { name: '指标卡片', code: 'MetricCard', componentType: 'BASE', categoryId: 1, systemId: 1, departmentId: 1, maintainerName: 'Admin', versionNo: 'v0.1.1', tags: [], summary: '', usageGuide: '', accessibilityGuide: '', compatibilityGuide: '' },
  props: [], events: [], slots: [], methods: [], cssVariables: [], dependencies: [], examples: [], images: [],
}

async function mountEditor() {
  const pinia = createPinia()
  setActivePinia(pinia)
  const wrapper = mount(ComponentEditorView, { global: { plugins: [pinia, ElementPlus], stubs: { RouterLink: true } } })
  await flushPromises()
  return wrapper
}

describe('component editor delete', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    localStorage.setItem('component-hub-token', 'test-token')
    localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify({ id: 9, employeeNo: 'AD0001', name: 'Admin', departmentId: 1, departmentName: '前端平台部', roles: ['ADMIN'] }))
    vi.mocked(adminApi.systems).mockResolvedValue({ admin: true, items: [{ id: 1, code: 'BASE_COMPONENTS', name: '基础组件库', departmentId: 1, departmentName: '前端平台部' }] } as never)
    vi.mocked(adminApi.categories).mockResolvedValue([{ id: 1, code: 'FORM', name: '表单组件', componentType: 'BASE', departmentId: 1, departmentName: '前端平台部', sortNo: 10, enabled: true, visible: true, iconName: '', remark: '', componentCount: 0, versionLock: 1 }] as never)
    vi.mocked(authApi.departments).mockResolvedValue([{ id: 1, name: '前端平台部' }] as never)
    vi.mocked(adminApi.component).mockResolvedValue(detail as never)
    vi.mocked(adminApi.deleteComponent).mockResolvedValue(undefined as never)
    vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
  })

  it('shows systems belonging to the selected department and clears an incompatible selection', async () => {
    vi.mocked(adminApi.systems).mockResolvedValue({ admin: true, items: [
      { id: 1, code: 'BASE_COMPONENTS', name: '基础组件库', departmentId: 1, departmentName: '前端平台部' },
      { id: 2, code: 'CRM', name: '客户系统', departmentId: 2, departmentName: '应用研发部' },
    ] })
    vi.mocked(authApi.departments).mockResolvedValue([
      { id: 1, code: 'FRONTEND', name: '前端平台部' },
      { id: 2, code: 'DEV', name: '应用研发部' },
    ])
    const wrapper = await mountEditor()
    const labels = wrapper.findAll('.editor-form-grid > label')
    const departmentSelect = labels.find(label => label.text().startsWith('所属部门'))!.findComponent(ElSelect)
    const systemSelect = labels.find(label => label.text().startsWith('所属系统'))!.findComponent(ElSelect)
    expect(systemSelect.props('modelValue')).toBe(1)
    expect(systemSelect.findAllComponents(ElOption).map(option => option.props('value'))).toEqual([1])

    departmentSelect.vm.$emit('update:modelValue', 2)
    departmentSelect.vm.$emit('change', 2)
    await flushPromises()
    expect(systemSelect.props('modelValue')).toBeUndefined()
    expect(systemSelect.findAllComponents(ElOption).map(option => option.props('value'))).toEqual([2])
    wrapper.unmount()
  })

  it('deletes the component after confirmation and leaves the page', async () => {
    const wrapper = await mountEditor()
    const button = wrapper.get('.editor-actions .danger-button')
    expect(button.text()).toContain('删除组件')

    await button.trigger('click')
    await flushPromises()

    // 必须二次确认，且文案里带上组件名
    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(String(vi.mocked(ElMessageBox.confirm).mock.calls[0]![0])).toContain('指标卡片')
    expect(adminApi.deleteComponent).toHaveBeenCalledWith(1012)
    // 已发布组件删除后回到组件文档
    expect(push).toHaveBeenCalledWith({ name: 'components' })
    wrapper.unmount()
  })

  it('keeps the component when the confirmation is cancelled', async () => {
    vi.mocked(ElMessageBox.confirm).mockRejectedValue('cancel' as never)
    const wrapper = await mountEditor()
    await wrapper.get('.editor-actions .danger-button').trigger('click')
    await flushPromises()
    expect(adminApi.deleteComponent).not.toHaveBeenCalled()
    expect(push).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('reports a failed delete without leaving the page', async () => {
    vi.mocked(adminApi.deleteComponent).mockRejectedValue({ response: { data: { message: '没有操作权限' } } } as never)
    const wrapper = await mountEditor()
    await wrapper.get('.editor-actions .danger-button').trigger('click')
    await flushPromises()
    expect(push).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('adds, templates, reorders and removes code examples cleanly', async () => {
    const wrapper = await mountEditor()
    expect(wrapper.find('.example-empty-state').exists()).toBe(true)

    await wrapper.get('.code-editor-panel .panel-title button').trigger('click')
    expect(wrapper.findAll('.example-editor')).toHaveLength(1)
    expect(wrapper.get('.example-index-badge').text()).toBe('示例 01')

    await wrapper.get('.code-editor-bar-actions button').trigger('click')
    expect((wrapper.get('.source-input').element as HTMLTextAreaElement).value).toContain('<MetricCard />')

    await wrapper.get('.code-editor-panel .panel-title button').trigger('click')
    expect(wrapper.findAll('.example-editor')).toHaveLength(2)

    await wrapper.findAll('.example-editor')[1]!.get('button[aria-label="上移示例"]').trigger('click')
    expect(wrapper.findAll('.example-editor-title strong').map((item) => item.text())).toEqual(['示例 2', '示例 1'])

    await wrapper.findAll('.example-editor')[0]!.get('button[aria-label="删除示例"]').trigger('click')
    await wrapper.findAll('.example-editor')[0]!.get('button[aria-label="删除示例"]').trigger('click')
    expect(wrapper.find('.example-empty-state').exists()).toBe(true)
    wrapper.unmount()
  })
})
