// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import ComponentDocsView from './ComponentDocsView.vue'
import { catalogApi } from '../../api/catalog'

vi.mock('vue-router', () => ({
  useRoute: () => ({ params: {}, query: {} }),
  useRouter: () => ({ replace: vi.fn() }),
}))
vi.mock('../../api/catalog', () => ({
  catalogApi: {
    systems: vi.fn(), categories: vi.fn(), components: vi.fn(),
    detail: vi.fn(), recordView: vi.fn(),
  },
}))

const summary = (id: number, code: string, name: string, componentType: 'BASE' | 'BUSINESS', categoryName: string) => ({
  id, code, name, componentType, categoryName, systemName: '基础组件库', versionNo: 'v1', viewCount: 0, updatedAt: '',
})

async function mountView() {
  const wrapper = mount(ComponentDocsView, { global: { plugins: [ElementPlus] } })
  await flushPromises()
  return wrapper
}

describe('component docs rail glyphs', () => {
  beforeEach(() => {
    vi.clearAllMocks()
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
})
