// @vitest-environment jsdom
import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import MarkdownContent from './MarkdownContent.vue'

describe('Markdown documentation', () => {
  it('renders headings, emphasis, ordered lists and code blocks', () => {
    const wrapper = mount(MarkdownContent, { props: { source: [
      '## 接入步骤', '', '1. **安装**组件', '2. 引入 `Button`', '3. 使用组件', '',
      '```vue', '<Button />', '```',
    ].join('\n') } })
    expect(wrapper.get('h2').text()).toBe('接入步骤')
    expect(wrapper.findAll('ol > li')).toHaveLength(3)
    expect(wrapper.get('strong').text()).toBe('安装')
    expect(wrapper.get('pre code').text()).toBe('<Button />')
  })

  it('turns inline consecutive numbered points into separate list items', () => {
    const wrapper = mount(MarkdownContent, { props: { source: '操作步骤：1. 安装组件 2. 引入组件 3. 绑定事件' } })
    expect(wrapper.findAll('ol > li').map((item) => item.text())).toEqual(['安装组件', '引入组件', '绑定事件'])
    expect(wrapper.get('p').text()).toBe('操作步骤：')
  })

  it('normalizes Chinese numbered points and keeps line breaks in plain text', () => {
    const wrapper = mount(MarkdownContent, { props: { source: '1、键盘操作；2、焦点管理；3、读屏支持' } })
    expect(wrapper.findAll('ol > li').map((item) => item.text())).toEqual(['键盘操作', '焦点管理', '读屏支持'])
    const plain = mount(MarkdownContent, { props: { source: '支持 Chrome\n支持 Firefox' } })
    expect(plain.findAll('br')).toHaveLength(1)
  })

  it('does not split version numbers, inline code or fenced code', () => {
    const wrapper = mount(MarkdownContent, { props: { source: [
      '支持 Vue 3.5 和 Element Plus 2.10', '', '`1. 保持 2. 原样`', '',
      '```txt', '1. 保持 2. 原样 3. 不拆分', '```',
    ].join('\n') } })
    expect(wrapper.find('ol').exists()).toBe(false)
    expect(wrapper.text()).toContain('Vue 3.5')
    expect(wrapper.get('pre code').text()).toContain('1. 保持 2. 原样 3. 不拆分')
  })

  it('escapes raw HTML and rejects executable link protocols', () => {
    const wrapper = mount(MarkdownContent, { props: { source: [
      '<script>alert(1)</script>', '<img src=x onerror="alert(1)">',
      '[点击](javascript:alert(1))', '[文档](https://example.com/docs)',
    ].join('\n') } })
    expect(wrapper.find('script').exists()).toBe(false)
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.find('a[href^="javascript:"]').exists()).toBe(false)
    expect(wrapper.get('a').attributes('href')).toBe('https://example.com/docs')
  })

  it('renders tables and a custom fallback for blank documentation', () => {
    const table = mount(MarkdownContent, { props: { source: '| 环境 | 支持 |\n| --- | --- |\n| Chrome | 是 |' } })
    expect(table.findAll('tbody tr')).toHaveLength(1)
    const empty = mount(MarkdownContent, { props: { source: '  ', emptyText: '暂无兼容性说明' } })
    expect(empty.text()).toBe('暂无兼容性说明')
  })
})
