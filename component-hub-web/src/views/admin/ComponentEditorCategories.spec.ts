// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus, { ElMessage, ElOption, ElSelect } from 'element-plus'
import ComponentEditorView from './ComponentEditorView.vue'
import { adminApi, type CategoryItem } from '../../api/admin'
import { authApi } from '../../api/auth'
import { PROFILE_STORAGE_KEY } from '../../api/http'
import { useComponentDraftStore } from '../../stores/componentDraft'

const route = vi.hoisted(() => ({ params: { id: '1012' } as Record<string, string> }))
const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({ useRoute: () => route, useRouter: () => ({ push, replace: vi.fn() }), onBeforeRouteLeave: () => undefined }))
vi.mock('../../api/admin', () => ({ adminApi: {
  systems: vi.fn(), categories: vi.fn(), createCategory: vi.fn(), component: vi.fn(), updateComponent: vi.fn(),
  createComponent: vi.fn(), publishComponent: vi.fn(), deleteComponent: vi.fn(), uploadImage: vi.fn(),
} }))
vi.mock('../../api/auth', () => ({ authApi: { departments: vi.fn() } }))

const category: CategoryItem = { id: 1, code: 'FORM', name: '表单组件', componentType: 'BASE', departmentId: 1,
  departmentName: '前端平台部', sortNo: 10, enabled: true, visible: true, iconName: '', remark: '', componentCount: 0, versionLock: 0 }
const otherCategory: CategoryItem = { ...category, id: 2, code: 'CRM_FORM', name: '客户表单', departmentId: 2, departmentName: '业务研发部' }
const detail = { id: 1012, status: 'DRAFT', versionLock: 3,
  basicInfo: { name: '上传组件', code: 'Upload', componentType: 'BASE', categoryId: 1, systemId: 1, departmentId: 1,
    maintainerName: 'chu', versionNo: 'v1.0.0', tags: [], summary: '', usageGuide: '', accessibilityGuide: '', compatibilityGuide: '' },
  props: [], events: [], slots: [], methods: [], cssVariables: [], dependencies: [], examples: [], images: [], imageIds: [],
}

const wrappers: ReturnType<typeof mount>[] = []
async function mountEditor(prepare?: () => void) {
  const pinia = createPinia(); setActivePinia(pinia); prepare?.()
  const wrapper = mount(ComponentEditorView, { global: { plugins: [pinia, ElementPlus], stubs: {
    RouterLink: true,
    ElDialog: { props: ['modelValue', 'title'], template: '<section v-if="modelValue" role="dialog"><h2>{{ title }}</h2><slot/><slot name="footer"/></section>' },
  } } })
  wrappers.push(wrapper); await flushPromises(); return wrapper
}

function select(wrapper: Awaited<ReturnType<typeof mountEditor>>, label: string) {
  return wrapper.findAll('.editor-form-grid > label').find(item => item.text().startsWith(label))!.findComponent(ElSelect)
}
async function click(wrapper: Awaited<ReturnType<typeof mountEditor>>, text: string) {
  await wrapper.findAll('button').find(button => button.text() === text)!.trigger('click'); await flushPromises()
}

describe('component editor categories', () => {
  beforeEach(() => {
    vi.resetAllMocks(); localStorage.clear(); route.params = { id: '1012' }
    localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify({ id: 9, employeeNo: 'TEST009', name: '测试维护者', departmentId: 1, departmentName: '前端平台部', roles: ['ADMIN'] }))
    vi.mocked(adminApi.systems).mockResolvedValue({ admin: true, items: [
      { id: 1, code: 'BASE', name: '组件系统', departmentId: 1, departmentName: '前端平台部' },
      { id: 2, code: 'CRM', name: '客户系统', departmentId: 2, departmentName: '业务研发部' },
    ] })
    vi.mocked(adminApi.categories).mockResolvedValue([category, otherCategory])
    vi.mocked(authApi.departments).mockResolvedValue([{ id: 1, code: 'FE', name: '前端平台部' }, { id: 2, code: 'BIZ', name: '业务研发部' }])
    vi.mocked(adminApi.component).mockResolvedValue(structuredClone(detail))
    vi.spyOn(ElMessage, 'error').mockImplementation(() => undefined as never)
    vi.spyOn(ElMessage, 'success').mockImplementation(() => undefined as never)
    vi.spyOn(ElMessage, 'warning').mockImplementation(() => undefined as never)
  })
  afterEach(() => { wrappers.splice(0).forEach(wrapper => wrapper.unmount()); vi.useRealTimers(); vi.restoreAllMocks() })

  it('filters by department, type and enabled state and clears incompatible selections on type change', async () => {
    vi.mocked(adminApi.categories).mockResolvedValue([category, otherCategory,
      { ...category, id: 3, code: 'BIZ', name: '业务表单', componentType: 'BUSINESS' },
      { ...category, id: 4, code: 'OFF', name: '已停用', enabled: false },
    ])
    const wrapper = await mountEditor()
    expect(select(wrapper, '组件分类').findAllComponents(ElOption).map(item => item.props('label'))).toEqual(['表单组件'])
    select(wrapper, '组件类型').vm.$emit('update:modelValue', 'BUSINESS')
    select(wrapper, '组件类型').vm.$emit('change', 'BUSINESS'); await flushPromises()
    expect(select(wrapper, '组件分类').props('modelValue')).toBeUndefined()
    expect(select(wrapper, '组件分类').findAllComponents(ElOption).map(item => item.props('label'))).toEqual(['业务表单'])
  })

  it('uses the imported system department rather than the administrator department to match AI categories', async () => {
    route.params = {}
    const wrapper = await mountEditor(() => useComponentDraftStore().useAiDraft({ name: '客户上传', code: 'CrmUpload', componentType: 'BASE',
      categoryName: '客户表单', summary: '', usageGuide: '', tags: [], props: [], events: [], examples: [] } as never, 2))
    expect(select(wrapper, '所属部门').props('modelValue')).toBe(2)
    expect(select(wrapper, '组件分类').props('modelValue')).toBe(2)
    expect(select(wrapper, '组件分类').findAllComponents(ElOption).map(item => item.props('label'))).toEqual(['客户表单'])
  })

  it('preserves the component when category loading fails and retries without resetting edits', async () => {
    vi.mocked(adminApi.categories).mockRejectedValueOnce({ response: { data: { message: '分类查询失败' } } })
    const wrapper = await mountEditor()
    expect(wrapper.get('[role="alert"]').text()).toContain('分类查询失败')
    expect((wrapper.get('input[placeholder="例如：Button 按钮"]').element as HTMLInputElement).value).toBe('上传组件')
    await wrapper.get('input[placeholder="例如：Button 按钮"]').setValue('保留的组件名称')
    await click(wrapper, '重新加载选项')
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect((wrapper.get('input[placeholder="例如：Button 按钮"]').element as HTMLInputElement).value).toBe('保留的组件名称')
    expect(select(wrapper, '组件分类').props('modelValue')).toBe(1)
  })

  it('corrects the imported department after a system retry without discarding the edited draft', async () => {
    route.params = {}
    vi.mocked(adminApi.systems).mockRejectedValueOnce(new Error('系统查询超时'))
    const wrapper = await mountEditor(() => useComponentDraftStore().useAiDraft({ name: '客户上传', code: 'CrmUpload', componentType: 'BASE',
      categoryName: '客户表单', summary: '', usageGuide: '', tags: [], props: [], events: [], examples: [] } as never, 2))
    await wrapper.get('input[placeholder="例如：Button 按钮"]').setValue('用户继续编辑的名称')
    await click(wrapper, '重新加载选项')
    expect(select(wrapper, '所属部门').props('modelValue')).toBe(2)
    expect(select(wrapper, '组件分类').findAllComponents(ElOption).map(item => item.props('label'))).toEqual(['客户表单'])
    expect((wrapper.get('input[placeholder="例如：Button 按钮"]').element as HTMLInputElement).value).toBe('用户继续编辑的名称')
  })

  it('loads categories even if the independent system request fails', async () => {
    vi.mocked(adminApi.systems).mockRejectedValue(new Error('系统服务不可用'))
    const wrapper = await mountEditor()
    expect(select(wrapper, '组件分类').findAllComponents(ElOption).map(item => item.props('label'))).toEqual(['表单组件'])
    expect(wrapper.get('[role="alert"]').text()).toContain('系统服务不可用')
  })

  it('creates and selects a missing category in the editor, then saves and publishes the component', async () => {
    vi.mocked(adminApi.categories).mockResolvedValue([])
    vi.mocked(adminApi.createCategory).mockResolvedValue({ ...category, id: 7 })
    vi.mocked(adminApi.updateComponent).mockResolvedValue({ id: 1012, code: 'Upload', status: 'DRAFT', versionLock: 4 })
    vi.mocked(adminApi.publishComponent).mockResolvedValue({ id: 1012, code: 'Upload', status: 'PUBLISHED', versionLock: 5 })
    const wrapper = await mountEditor()
    expect(wrapper.text()).toContain('可直接新增分类后发布')
    await click(wrapper, '新增分类')
    await wrapper.get('input[name="categoryName"]').setValue('表单组件')
    await wrapper.get('input[name="categoryCode"]').setValue('FORM')
    await wrapper.get('#editor-category-form').trigger('submit'); await flushPromises()
    expect(adminApi.createCategory).toHaveBeenCalledWith(expect.objectContaining({ departmentId: 1, componentType: 'BASE', enabled: true }))
    expect(select(wrapper, '组件分类').props('modelValue')).toBe(7)
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false)
    vi.useFakeTimers()
    await click(wrapper, '发布组件')
    expect(adminApi.updateComponent).toHaveBeenCalledWith(1012, expect.objectContaining({ basicInfo: expect.objectContaining({ name: '上传组件', categoryId: 7 }) }))
    expect(adminApi.publishComponent).toHaveBeenCalledWith(1012, 4)
    await vi.advanceTimersByTimeAsync(500); await flushPromises()
    expect(push).toHaveBeenCalledWith({ name: 'components', params: { code: 'Upload' } })
  })

  it('shows category creation errors and keeps the category form and component draft', async () => {
    vi.mocked(adminApi.createCategory).mockRejectedValue({ response: { data: { message: '该类型下的分类编码已经存在' } } })
    const wrapper = await mountEditor(); await click(wrapper, '新增分类')
    await wrapper.get('input[name="categoryName"]').setValue('新分类'); await wrapper.get('input[name="categoryCode"]').setValue('FORM')
    await wrapper.get('#editor-category-form').trigger('submit'); await flushPromises()
    expect(wrapper.get('[role="dialog"] [role="alert"]').text()).toContain('分类编码已经存在')
    expect((wrapper.get('input[name="categoryName"]').element as HTMLInputElement).value).toBe('新分类')
    expect((wrapper.get('input[placeholder="例如：Button 按钮"]').element as HTMLInputElement).value).toBe('上传组件')
  })

  it('clears a stale cross-department category and blocks publication until a valid one is selected', async () => {
    vi.mocked(adminApi.component).mockResolvedValue({ ...structuredClone(detail), basicInfo: { ...detail.basicInfo, categoryId: 2 } })
    const wrapper = await mountEditor(); await click(wrapper, '发布组件')
    expect(select(wrapper, '组件分类').props('modelValue')).toBeUndefined()
    expect(ElMessage.warning).toHaveBeenCalledWith('请先选择组件分类')
    expect(adminApi.publishComponent).not.toHaveBeenCalled()
  })

  it('shows a component load error and blocks saving instead of treating an existing component as new', async () => {
    vi.mocked(adminApi.component).mockRejectedValue(new Error('组件详情加载失败'))
    const wrapper = await mountEditor()
    expect(wrapper.get('[role="alert"]').text()).toContain('组件详情加载失败')
    expect(wrapper.findAll('.editor-actions button').find(button => button.text() === '发布组件')!.attributes('disabled')).toBeDefined()
    expect(adminApi.createComponent).not.toHaveBeenCalled()
  })
})
