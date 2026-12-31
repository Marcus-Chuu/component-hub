// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import HomeView from './HomeView.vue'
import { catalogApi } from '../../api/catalog'
import { useUserStore } from '../../stores/user'

vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))
vi.mock('../../api/catalog', () => ({ catalogApi: { overview: vi.fn(), recent: vi.fn(), hot: vi.fn() } }))

function mountHome(roles?: string[]) {
  const pinia = createPinia()
  setActivePinia(pinia)
  if (roles) {
    const user = useUserStore(pinia)
    user.token = 'test-token'
    user.profile = { id: 1, employeeNo: 'U001', name: '测试用户', departmentId: 1, departmentName: '研发部', roles }
  }
  return mount(HomeView, {
    global: {
      plugins: [pinia],
      stubs: { RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' } },
    },
  })
}

describe('home independent loading', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(catalogApi.overview).mockResolvedValue({
      componentCount: 12,
      publishedCount: 10,
      systemCount: 2,
      totalViews: 345,
      coverage: [],
    })
    vi.mocked(catalogApi.recent).mockResolvedValue([{ id: 1, code: 'Upload', name: '文件上传', updatedAt: '', viewCount: 1 }] as never)
    vi.mocked(catalogApi.hot).mockResolvedValue([])
  })

  it('keeps recent updates visible when hot components fail and renders all four KPIs', async () => {
    vi.mocked(catalogApi.hot).mockRejectedValueOnce(new Error('unavailable'))
    const wrapper = mountHome()
    await flushPromises()
    expect(wrapper.text()).toContain('文件上传')
    expect(wrapper.text()).toContain('热门组件加载失败')
    expect(wrapper.findAll('.asset-metrics strong').map((item) => item.text())).toEqual(['12', '10', '2', '345'])
    wrapper.unmount()
  })

  it('does not present a failed overview as zero assets and supports retry', async () => {
    vi.mocked(catalogApi.overview).mockRejectedValueOnce(new Error('unavailable'))
    const wrapper = mountHome()
    await flushPromises()
    expect(wrapper.findAll('.asset-metrics strong').map((item) => item.text())).toEqual(['—', '—', '—', '—'])
    await wrapper.get('.coverage-list button').trigger('click')
    await flushPromises()
    expect(wrapper.text()).not.toContain('概览暂未获取')
    expect(wrapper.findAll('.asset-metrics strong')[0]!.text()).toBe('12')
    wrapper.unmount()
  })

  it('tailors quick actions for maintainers vs regular developers', async () => {
    const guest = mountHome()
    await flushPromises()
    expect(guest.text()).toContain('使用与接入指南')
    expect(guest.text()).not.toContain('AI 组件解析')
    guest.unmount()

    const maintainer = mountHome(['MAINTAINER'])
    await flushPromises()
    expect(maintainer.text()).toContain('AI 组件解析')
    expect(maintainer.text()).toContain('组件资产管理')
    maintainer.unmount()
  })
})
