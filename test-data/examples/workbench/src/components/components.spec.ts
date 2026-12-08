import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import HubButton from './HubButton/index.vue'
import StatusTag from './StatusTag/index.vue'
import MetricCard from './MetricCard/index.vue'
import FilterBar from './FilterBar/index.vue'
import UserTable from './UserTable/index.vue'
import UserForm from './UserForm/index.vue'
import DashboardPanel from './DashboardPanel/index.vue'
import AuditSummary from './AuditSummary/index.vue'
import { demoUsers } from '@/mocks/users'

const wrappers: VueWrapper[] = []
function keep<T extends VueWrapper>(wrapper: T): T { wrappers.push(wrapper); return wrapper }
afterEach(() => { wrappers.splice(0).forEach((wrapper) => wrapper.unmount()) })

describe('可运行组件示例', () => {
  it('按钮支持默认属性、点击事件和插槽', async () => {
    const wrapper = keep(mount(HubButton, { slots: { default: '确认操作' } }))
    expect(wrapper.text()).toBe('确认操作')
    await wrapper.get('button').trigger('click')
    expect(wrapper.emitted('click')).toHaveLength(1)
  })
  it('禁用及加载状态不触发按钮事件', async () => {
    const wrapper = keep(mount(HubButton, { props: { loading: true } }))
    expect(wrapper.get('button').attributes('disabled')).toBeDefined()
    expect(wrapper.get('button').attributes('aria-busy')).toBe('true')
    await wrapper.get('button').trigger('click')
    expect(wrapper.emitted('click')).toBeUndefined()
    await wrapper.setProps({ loading: false, disabled: true })
    expect(wrapper.get('button').attributes('disabled')).toBeDefined()
  })
  it('状态徽标按枚举值显示', async () => {
    const wrapper = keep(mount(StatusTag))
    expect(wrapper.text()).toBe('已启用')
    await wrapper.setProps({ status: 'pending' })
    expect(wrapper.text()).toBe('待审核')
    await wrapper.setProps({ status: 'disabled' })
    expect(wrapper.text()).toBe('已停用')
  })
  it('指标卡片支持 JSON、别名、类型、样式及事件', async () => {
    const wrapper = keep(mount(MetricCard, { props: { title: '请求量', value: 12800, change: -3 } }))
    expect(wrapper.get('strong').text()).toBe('12,800')
    expect(wrapper.text()).toContain('较上月下降')
    await wrapper.get('button').trigger('click')
    expect(wrapper.emitted('detail')).toEqual([['请求量']])
  })
  it('筛选器提交及重置正确发出 v-model 与查询事件', async () => {
    const wrapper = keep(mount(FilterBar))
    await wrapper.get('input').setValue('陈晨')
    await wrapper.get('form').trigger('submit')
    expect(wrapper.emitted('search')?.[0]).toEqual([{ keyword: '陈晨', status: '' }])
    await wrapper.findAll('button').find((button) => button.text() === '重置')!.trigger('click')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([{ keyword: '', status: '' }])
    expect(wrapper.emitted('reset')).toHaveLength(1)
  })
  it('成员表格分页并触发行操作', async () => {
    const wrapper = keep(mount(UserTable, { props: { rows: demoUsers, pageSize: 2 } }))
    await flushPromises()
    expect(wrapper.findAll('.el-table__body tbody tr')).toHaveLength(2)
    expect(wrapper.text()).toContain('陈晨')
    await wrapper.get('.btn-next').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('周宁')
    await wrapper.findAll('.el-table__body button')[0]!.trigger('click')
    expect(wrapper.emitted('edit')?.[0]?.[0]).toEqual(demoUsers[2])
    await wrapper.setProps({ rows: [demoUsers[0]!] })
    expect(wrapper.text()).toContain('陈晨')
  })
  it('空数据表格显示空态', () => {
    const wrapper = keep(mount(UserTable, { props: { rows: [] } }))
    expect(wrapper.text()).toContain('暂无匹配成员')
  })
  it('表单校验通过后提交结构化数据并支持重置方法', async () => {
    const wrapper = keep(mount(UserForm, { props: { initialValue: { name: '测试成员', email: 'new@example.com' } } }))
    await flushPromises()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.emitted('submit')?.[0]?.[0]).toMatchObject({ name: '测试成员', email: 'new@example.com', status: 'pending' })
    await wrapper.findAll('input')[0]!.setValue('修改姓名')
    ;(wrapper.vm as unknown as { reset(): void }).reset()
    await flushPromises()
    expect((wrapper.findAll('input')[0]!.element as HTMLInputElement).value).toBe('测试成员')
  })
  it('无效表单阻止提交并显示校验提示', async () => {
    const wrapper = keep(mount(UserForm))
    await flushPromises()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.emitted('submit')).toBeUndefined()
    await vi.waitFor(() => expect(wrapper.text()).toContain('请输入姓名'))
  })
  it('业务面板首次打开就显示指标和成员，不依赖外部接口', async () => {
    const wrapper = keep(mount(DashboardPanel))
    await flushPromises()
    expect(wrapper.findAll('.metric-card')).toHaveLength(3)
    expect(wrapper.text()).toContain('成员运营概览')
    expect(wrapper.text()).toContain('陈晨')
  })
  it('企业工具包正确计算审核进度及零分母', async () => {
    const wrapper = keep(mount(AuditSummary))
    expect(wrapper.text()).toContain('75%')
    await wrapper.setProps({ approved: 0, total: 0 })
    expect(wrapper.text()).toContain('0%')
  })
})
