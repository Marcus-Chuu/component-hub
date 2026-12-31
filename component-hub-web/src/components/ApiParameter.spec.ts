// @vitest-environment jsdom
import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ApiParameter from './ApiParameter.vue'

describe('API parameter typography', () => {
  it.each(['item: Object（包含编号）', 'item: Object (包含编号)'])('separates the explanation in %s', value => {
    const cell = mount(ApiParameter, { props: { value } })
    expect(cell.get('code').text()).toBe('item: Object')
    expect(cell.get('.api-parameter-note').text()).toBe('包含编号')
  })

  it.each(['(value: string) => void', 'getUser(姓名)', 'label: "人员（姓名）"', 'arg: { 名称: string }'])('preserves %s verbatim', value => {
    expect(mount(ApiParameter, { props: { value } }).get('code').text()).toBe(value)
  })

  it('uses regular text for a description and a dash for absent parameters', async () => {
    const cell = mount(ApiParameter, { props: { value: '当前选中的人员' } })
    expect(cell.find('code').exists()).toBe(false)
    expect(cell.text()).toBe('当前选中的人员')
    await cell.setProps({ value: '无' })
    expect(cell.text()).toBe('—')
    await cell.setProps({ value: null })
    expect(cell.text()).toBe('—')
  })
})
