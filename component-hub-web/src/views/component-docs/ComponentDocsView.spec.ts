// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'
import ComponentDocsView from './ComponentDocsView.vue'
import { catalogApi } from '../../api/catalog'
import { TOKEN_STORAGE_KEY, PROFILE_STORAGE_KEY } from '../../api/http'

const route = vi.hoisted(() => ({ params: {} as Record<string, string>, query: {} as Record<string, string> }))
vi.mock('vue-router', () => ({
  useRoute: () => route,
  useRouter: () => ({ replace: vi.fn() }),
}))
vi.mock('../../api/catalog', () => ({
  catalogApi: {
    departments: vi.fn(), systems: vi.fn(), categories: vi.fn(), components: vi.fn(),
    detail: vi.fn(), recordView: vi.fn(),
  },
}))

const summary = (id: number, code: string, name: string, componentType: 'BASE' | 'BUSINESS', categoryName: string) => ({
  id, code, name, componentType, categoryName, systemName: '基础组件库', versionNo: 'v1', viewCount: 0, updatedAt: '',
})

async function mountView() {
  const wrapper = mount(ComponentDocsView, { global: { stubs: { RouterLink: true }, plugins: [ElementPlus, createPinia()] } })
  await flushPromises()
  return wrapper
}

describe('component docs rail glyphs', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    localStorage.clear()
    setActivePinia(undefined as never)
    route.params = {}
    route.query = {}
    vi.mocked(catalogApi.departments).mockResolvedValue([
      { id: 10, code: 'DEPT_A', name: '数字金融部' },
      { id: 20, code: 'DEPT_B', name: '平台架构部' },
    ] as never)
    vi.mocked(catalogApi.systems).mockResolvedValue([] as never)
    vi.mocked(catalogApi.categories).mockResolvedValue([] as never)
    vi.mocked(catalogApi.components).mockResolvedValue({
      records: [
        summary(1007, 'HubButton2', '按钮', 'BASE', '表单组件'),
        summary(1008, 'StatusTag', '状态标签', 'BASE', '表单组件'),
        summary(1009, 'MetricPanel', '指标卡', 'BUSINESS', '数据展示'),
      ],
      total: 3,
    } as never)
    vi.mocked(catalogApi.detail).mockImplementation(async (code: string) => ({
      basicInfo: {
        code,
        name: code === 'HubButton2' ? '按钮' : code,
        componentType: code === 'MetricPanel' ? 'BUSINESS' : 'BASE',
        categoryName: '表单组件',
      },
      props: [], events: [], slots: [], methods: [], cssVariables: [], dependencies: [], examples: [],
    }) as never)
    vi.mocked(catalogApi.recordView).mockResolvedValue(undefined as never)
  })

  it('gives every component its own glyph instead of one shared placeholder', async () => {
    const wrapper = await mountView()
    const rows = wrapper.findAll('.rail-group button')
    expect(rows).toHaveLength(3)

    // 编码或名称命中关键字时用语义图标（按钮、标签）
    expect(rows[0]!.get('.rail-icon').find('svg').exists()).toBe(true)
    expect(rows[1]!.get('.rail-icon').find('svg').exists()).toBe(true)
    // 命中不到时退回首字徽标，而不是整列都是同一个占位图标
    expect(rows[2]!.get('.rail-icon .glyph-letter').text()).toBe('指')
    expect(rows[2]!.get('.rail-icon').find('svg').exists()).toBe(false)
  })

  it('opens a direct link even when the component is outside the first list page', async () => {
    route.params = { code: 'Page101' }
    const wrapper = await mountView()
    expect(catalogApi.detail).toHaveBeenCalledWith('Page101', expect.any(AbortSignal))
    expect(catalogApi.detail).not.toHaveBeenCalledWith('HubButton2', expect.any(AbortSignal))
    expect(wrapper.get('.title-copy').text()).toContain('Page101')
    wrapper.unmount()
  })

  it('does not replace a missing direct link with the first component', async () => {
    route.params = { code: 'Missing' }
    vi.mocked(catalogApi.detail).mockRejectedValueOnce(new Error('404'))
    const wrapper = await mountView()
    expect(wrapper.text()).toContain('组件无法打开')
    expect(wrapper.find('.title-copy').exists()).toBe(false)
    wrapper.unmount()
  })

  it('toggles either rail or both without reloading details and remembers the desktop layout', async () => {
    const pinia = createPinia()
    const view = mount(ComponentDocsView, { global: { stubs: { RouterLink: true }, plugins: [ElementPlus, pinia] } })
    await flushPromises()
    const layout = () => view.get('.docs-workbench').attributes('data-layout')
    expect(layout()).toBe('both')
    expect(view.find('.library-controls').exists()).toBe(false)
    await view.get('.category-head [title="收起分类栏"]').trigger('click')
    expect(layout()).toBe('list')
    await view.get('.rail-head [title="收起列表栏"]').trigger('click')
    expect(layout()).toBe('detail')
    const category = view.get('.library-controls [title="展开分类栏"]')
    expect(category.attributes('aria-expanded')).toBe('false')
    await category.trigger('click')
    expect(layout()).toBe('categories')
    await view.get('[title="展开列表栏"]').trigger('click')
    expect(layout()).toBe('both')
    await view.get('.title-actions [title="仅看详情"]').trigger('click')
    await view.get('[title="展开两栏"]').trigger('click')
    expect(layout()).toBe('both')
    await view.get('.title-actions [title="仅看详情"]').trigger('click')
    expect(layout()).toBe('detail')
    expect(catalogApi.detail).toHaveBeenCalledTimes(1)
    view.unmount()
    const restored = await mountView()
    expect(restored.get('.docs-workbench').attributes('data-layout')).toBe('detail')
    restored.unmount()
  })

  it('opens favorites and recent entries from one compact rail without reloading the component', async () => {
    const view = await mountView()
    await view.get('[aria-label="收藏组件"]').trigger('click')
    await view.get('.title-actions [title="仅看详情"]').trigger('click')
    expect(view.findAll('.library-controls button')).toHaveLength(4)
    await view.get('.library-controls [title="我的收藏"]').trigger('click')
    expect(view.get('.docs-workbench').attributes('data-layout')).toBe('categories')
    expect(view.get('[data-shelf="favorites"]').attributes('aria-expanded')).toBe('true')
    expect(view.get('.shelf').text()).toContain('按钮')
    await view.get('.library-controls [title="最近浏览"]').trigger('click')
    expect(view.get('[data-shelf="recent"]').attributes('aria-expanded')).toBe('true')
    expect(view.get('.shelf').text()).toContain('按钮')
    expect(catalogApi.detail).toHaveBeenCalledTimes(1)
    view.unmount()
  })

  it('keeps the selected revision across filters and refreshes it after an update', async () => {
    const first = summary(1007, 'HubButton2', '按钮', 'BASE', '表单组件')
    const selected = { ...summary(1008, 'StatusTag', '状态标签', 'BASE', '表单组件'), updatedAt: '2026-12-01' }
    route.params = { code: selected.code }
    const list = vi.mocked(catalogApi.components)
    list.mockResolvedValue({ records: [first, selected], total: 2 } as never)
    vi.mocked(catalogApi.detail).mockResolvedValueOnce({
      basicInfo: selected, props: [], events: [], slots: [], methods: [], cssVariables: [], dependencies: [], examples: [],
    } as never)
    const wrapper = await mountView()
    await wrapper.get('.clear-filter').trigger('click')
    await flushPromises()
    expect(catalogApi.detail).toHaveBeenCalledTimes(1)
    expect(wrapper.get('.title-copy').text()).toContain('状态标签')

    list.mockResolvedValueOnce({ records: [{ ...selected, updatedAt: '2026-12-02' }], total: 1 } as never)
    await wrapper.get('.clear-filter').trigger('click')
    await flushPromises()
    expect(catalogApi.detail).toHaveBeenCalledTimes(2)
    expect(catalogApi.detail).toHaveBeenLastCalledWith('StatusTag', expect.any(AbortSignal))
    wrapper.unmount()
  })

  it('cancels superseded filters and ignores late results', async () => {
    const list = vi.mocked(catalogApi.components)
    let finish!: () => void
    list.mockImplementationOnce(() => new Promise(resolve => {
      finish = () => resolve({ records: [], total: 0 } as never)
    }))
    const wrapper = await mountView()
    const signal = list.mock.lastCall?.[1]
    await wrapper.get('.clear-filter').trigger('click')
    await flushPromises()
    expect(signal?.aborted).toBe(true)
    finish()
    await flushPromises()
    expect(wrapper.findAll('.rail-group button')).toHaveLength(3)
    expect(wrapper.get('.title-copy').text()).toContain('按钮')
    wrapper.unmount()
  })

  it('stops a stale detail loading indicator when filtering yields no records', async () => {
    vi.mocked(catalogApi.detail).mockImplementationOnce(() => new Promise(() => {}))
    const wrapper = await mountView()
    expect(wrapper.find('.document-skeleton').exists()).toBe(true)
    vi.mocked(catalogApi.components).mockResolvedValueOnce({ records: [], total: 0 } as never)
    await wrapper.get('.filter-search input').setValue('没有匹配的组件')
    await wrapper.get('.filter-search').trigger('submit'); await flushPromises()
    expect(wrapper.find('.document-skeleton').exists()).toBe(false)
    expect(wrapper.text()).toContain('请选择一个组件')
    wrapper.unmount()
  })

  it('ignores an older detail response after another component is selected', async () => {
    const wrapper = await mountView()
    let resolveOld!: (value: any) => void
    vi.mocked(catalogApi.detail).mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
    await wrapper.findAll('.rail-group button')[1]!.trigger('click')
    await wrapper.findAll('.rail-group button')[2]!.trigger('click'); await flushPromises()
    resolveOld({ basicInfo: { code: 'StatusTag' } }); await flushPromises()
    expect(wrapper.get('.title-copy').text()).toContain('MetricPanel')
    wrapper.unmount()
  })

  it('colors the glyph by component type and reuses it on the detail title', async () => {
    const wrapper = await mountView()
    const icons = wrapper.findAll('.rail-icon')
    expect(icons[0]!.classes()).toContain('glyph-base')
    expect(icons[1]!.classes()).toContain('glyph-base')
    expect(icons[2]!.classes()).toContain('glyph-business')
    // 详情页标题沿用所选组件的类型色（首个组件被自动选中）
    expect(wrapper.get('.title-icon').classes()).toContain('glyph-base')
    wrapper.unmount()

    // 切到业务组件后标题图标变成业务色
    const business = await mountView()
    await business.findAll('.rail-group button')[2]!.trigger('click')
    await flushPromises()
    expect(business.get('.title-icon').classes()).toContain('glyph-business')
    business.unmount()
  })

  it('labels each rail entry for hover and assistive technology', async () => {
    const wrapper = await mountView()
    const active = wrapper.get('.rail-group button.active')
    expect(active.attributes('title')).toBe('按钮 · HubButton2 · 表单组件')
    expect(active.attributes('aria-current')).toBe('true')
    expect(wrapper.findAll('.rail-group button')[1]!.attributes('aria-current')).toBeUndefined()
  })

  it('switches example card tabs between preview and source and filters attributes table', async () => {
    vi.mocked(catalogApi.detail).mockResolvedValueOnce({
      basicInfo: {
        code: 'HubButton2',
        name: '按钮',
        componentType: 'BASE',
        categoryName: '表单组件',
        versionNo: 'v1.2.0',
        summary: '用于触发操作的基础按钮',
      },
      props: [
        { id: 1, name: 'label', description: '按钮文案', dataType: 'string', defaultValue: '', required: true, optionalValues: '', versionNo: '1.0.0' },
        { id: 2, name: 'loading', description: '加载态', dataType: 'boolean', defaultValue: 'false', required: false, optionalValues: '', versionNo: '1.0.0' },
      ],
      events: [],
      slots: [],
      methods: [],
      cssVariables: [],
      dependencies: [],
      examples: [
        { id: 10, title: '基础用法', framework: 'Vue', description: '默认按钮', sourceCode: '<HubButton2 label="提交" />', sortNo: 1 },
      ],
    } as never)

    const wrapper = await mountView()
    const tabs = wrapper.findAll('.example-view-tabs button')
    expect(tabs).toHaveLength(2)
    expect(tabs[0]!.classes()).toContain('active')
    expect(wrapper.find('.example-card .code-block').exists()).toBe(false)

    await tabs[1]!.trigger('click')
    expect(tabs[1]!.classes()).toContain('active')
    expect(wrapper.find('.example-card .code-block').exists()).toBe(true)
    expect(wrapper.get('.example-card .code-block').text()).toContain('HubButton2')

    expect(wrapper.findAll('#attributes tbody tr')).toHaveLength(2)
    await wrapper.get('.api-inline-search input').setValue('label')
    expect(wrapper.findAll('#attributes tbody tr')).toHaveLength(1)
    expect(wrapper.get('#attributes tbody').text()).toContain('label')
    wrapper.unmount()
  })

  it('defaults department filter to the logged-in user department and allows clearing to browse all departments', async () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, 'jwt-token')
    localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify({
      id: 1,
      employeeNo: 'E001',
      name: '张伟',
      departmentId: 20,
      departmentName: '平台架构部',
      roles: ['ADMIN'],
    }))
    const pinia = createPinia()
    setActivePinia(pinia)

    const wrapper = mount(ComponentDocsView, { global: { stubs: { RouterLink: true }, plugins: [ElementPlus, pinia] } })
    await flushPromises()
    expect(catalogApi.components).toHaveBeenCalledWith(expect.objectContaining({ departmentId: 20 }), expect.any(AbortSignal))

    await wrapper.get('.clear-filter').trigger('click')
    await flushPromises()
    expect(vi.mocked(catalogApi.components).mock.lastCall?.[0]?.departmentId).toBeUndefined()
    wrapper.unmount()
  })

  it('skips default department filter when entering via global keyword search or direct component link', async () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, 'jwt-token')
    localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify({
      id: 1,
      employeeNo: 'E001',
      name: '张伟',
      departmentId: 20,
      departmentName: '平台架构部',
      roles: ['MAINTAINER'],
    }))
    const pinia = createPinia()
    setActivePinia(pinia)

    route.query = { keyword: 'Button' }
    const fromSearch = mount(ComponentDocsView, { global: { stubs: { RouterLink: true }, plugins: [ElementPlus, pinia] } })
    await flushPromises()
    expect(vi.mocked(catalogApi.components).mock.lastCall?.[0]?.departmentId).toBeUndefined()
    fromSearch.unmount()

    route.query = {}
    route.params = { code: 'OtherDeptBtn' }
    const fromDirect = mount(ComponentDocsView, { global: { stubs: { RouterLink: true }, plugins: [ElementPlus, pinia] } })
    await flushPromises()
    expect(vi.mocked(catalogApi.components).mock.lastCall?.[0]?.departmentId).toBeUndefined()
    fromDirect.unmount()
  })

  it('restores a filtered page from a shared address', async () => {
    route.query = { department: '20', system: '3', category: '7', type: 'BUSINESS', page: '2' }
    const wrapper = await mountView()
    expect(catalogApi.components).toHaveBeenCalledWith(expect.objectContaining({
      departmentId: 20, systemId: 3, categoryId: 7, componentType: 'BUSINESS', pageNo: 2,
    }), expect.any(AbortSignal))
    wrapper.unmount()
  })
})
