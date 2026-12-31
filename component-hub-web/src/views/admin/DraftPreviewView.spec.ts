// @vitest-environment jsdom
import { describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import DraftPreviewView from './DraftPreviewView.vue'
import { adminApi } from '../../api/admin'

vi.mock('vue-router', () => ({ useRoute: () => ({ params: { id: '1004' } }), useRouter: () => ({ push: vi.fn() }) }))
vi.mock('../../api/admin', () => ({ adminApi: { component: vi.fn() } }))

describe('draft preview documentation', () => {
  it('renders all three guides as structured Markdown', async () => {
    vi.mocked(adminApi.component).mockResolvedValue({
      basicInfo: {
        name: '按钮', code: 'Button', summary: '组件简介', versionNo: '1.0',
        usageGuide: '1. 安装 2. 引入 3. 使用',
        accessibilityGuide: '1、键盘操作\n2、焦点管理\n3、读屏支持',
        compatibilityGuide: '**Vue 3**\n\n- Chrome\n- Firefox',
      },
      props: [], events: [], slots: [], methods: [], cssVariables: [], dependencies: [], examples: [],
    } as never)
    const wrapper = mount(DraftPreviewView, { global: { stubs: { RouterLink: true } } })
    await flushPromises()
    const guides = wrapper.findAll('.markdown-content')
    expect(adminApi.component).toHaveBeenCalledWith(1004)
    expect(guides).toHaveLength(3)
    const blocks = wrapper.findAll('.documentation-block')
    expect(blocks).toHaveLength(3)
    expect(blocks.map((block) => block.get('h3').text())).toEqual(['使用说明', '无障碍说明', '兼容性说明'])
    expect(guides[0]!.findAll('ol > li')).toHaveLength(3)
    expect(guides[1]!.findAll('ol > li')).toHaveLength(3)
    expect(guides[2]!.findAll('ul > li')).toHaveLength(2)
    expect(guides[2]!.get('strong').text()).toBe('Vue 3')
    wrapper.unmount()
  })
})
