// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus, { ElMessage } from 'element-plus'
import AutoScanView from './AutoScanView.vue'
import { adminApi } from '../../api/admin'
import { PROFILE_STORAGE_KEY } from '../../api/http'

vi.mock('../../api/admin', () => ({
  adminApi: {
    autoScanSetting: vi.fn(), updateAutoScanSetting: vi.fn(), runAutoScan: vi.fn(), autoScanLogs: vi.fn(),
    components: vi.fn(), updateAutoScanOverwrite: vi.fn(),
  },
}))

const setting = {
  enabled: true, running: false, cron: '0 0 3 * * *', overwrite: 'SKIP',
  maxComponents: 20, maxScanResults: 200, model: 'deepseek-flash', repositories: 2,
}

const log = {
  id: 1000, systemId: 2, systemName: '基础组件库', commitId: 'abcdef1234567890', status: 'SUCCESS',
  componentCount: 3, skippedCount: 12, createdAt: '2026-10-08 03:00:00',
}

function signIn(roles: string[]) {
  localStorage.setItem('component-hub-token', 'test-token')
  localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify({ id: 9, employeeNo: 'AD0001', name: '管理员', departmentId: 1, departmentName: '研发部', roles }))
}

async function mountView() {
  const pinia = createPinia()
  setActivePinia(pinia)
  const wrapper = mount(AutoScanView, {
    global: {
      plugins: [pinia, ElementPlus],
      stubs: { RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' } },
    },
  })
  await flushPromises()
  return wrapper
}

describe('auto scan admin view', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    localStorage.clear()
    signIn(['ADMIN'])
    vi.mocked(adminApi.autoScanSetting).mockResolvedValue(setting)
    vi.mocked(adminApi.autoScanLogs).mockResolvedValue({ records: [log], pageNo: 1, pageSize: 10, total: 1 })
    vi.mocked(adminApi.components).mockResolvedValue([
      { id: 1009, code: 'AuditSummary', name: '审核进度摘要', componentType: 'BASE', systemName: '基础组件库', departmentName: '研发部', status: 'DRAFT', versionLock: 1, updatedAt: '' },
      { id: 1012, code: 'MetricCard', name: '指标卡片', componentType: 'BASE', categoryName: '数据展示', systemName: '基础组件库', departmentName: '研发部', versionNo: 'v1.0.0', status: 'DRAFT', versionLock: 1, updatedAt: '' },
    ])
    vi.mocked(adminApi.updateAutoScanSetting).mockResolvedValue({ ...setting, enabled: false })
    vi.mocked(adminApi.runAutoScan).mockResolvedValue({ started: true, message: '已开始扫描，可在下方执行日志查看结果' })
  })

  it('renders the switch state, run config and execution logs', async () => {
    const wrapper = await mountView()
    expect(wrapper.get('.scan-switch h2').text()).toBe('定时扫描已启用')
    // 调度周期与上限来自后端配置，页面只做展示
    expect(wrapper.text()).toContain('0 0 3 * * *')
    expect(wrapper.text()).toContain('20 个组件 / 200 个候选文件')
    const row = wrapper.findAll('.scan-row')[1]!
    expect(row.text()).toContain('基础组件库')
    expect(row.text()).toContain('abcdef1')
    expect(row.get('.scan-status').text()).toBe('成功')
    // 被判定为非组件而跳过的文件数要能看见
    expect(row.text()).toContain('12')
    wrapper.unmount()
  })

  it('turns the scheduled scan off through the switch', async () => {
    const wrapper = await mountView()
    await wrapper.get('.scan-switch .el-switch').trigger('click')
    await flushPromises()
    expect(adminApi.updateAutoScanSetting).toHaveBeenCalledWith(false)
    expect(wrapper.get('.scan-switch h2').text()).toBe('定时扫描已停用')
    wrapper.unmount()
  })

  it('triggers a scan on demand and reports a conflict', async () => {
    const wrapper = await mountView()
    await wrapper.get('.admin-page-head .primary-button').trigger('click')
    await flushPromises()
    expect(adminApi.runAutoScan).toHaveBeenCalledTimes(1)
    wrapper.unmount()

    vi.mocked(adminApi.runAutoScan).mockResolvedValue({ started: false, message: '已有扫描任务在执行中，请稍后查看执行日志' })
    const again = await mountView()
    await again.get('.admin-page-head .primary-button').trigger('click')
    await flushPromises()
    expect(again.text()).toContain('自动扫描')
    again.unmount()
  })

  it('saves both overwrite choices independently of the timer', async () => {
    vi.mocked(adminApi.updateAutoScanOverwrite).mockImplementation(async overwrite => ({ ...setting, overwrite }))
    const wrapper = await mountView()
    const control = wrapper.get('.scan-overwrite .el-switch')
    await control.trigger('click')
    await flushPromises()
    expect(adminApi.updateAutoScanOverwrite).toHaveBeenCalledWith('OVERWRITE')
    expect(control.classes()).toContain('is-checked')
    await control.trigger('click')
    await flushPromises()
    expect(adminApi.updateAutoScanOverwrite).toHaveBeenLastCalledWith('SKIP')
    expect(control.classes()).not.toContain('is-checked')
    expect(adminApi.updateAutoScanSetting).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('keeps the saved policy and explains a failed update', async () => {
    vi.mocked(adminApi.updateAutoScanOverwrite).mockRejectedValueOnce({ response: { data: { message: '策略保存异常' } } })
    const wrapper = await mountView()
    await wrapper.get('.scan-overwrite .el-switch').trigger('click')
    await flushPromises()
    expect(wrapper.get('.scan-overwrite [role=alert]').text()).toBe('策略保存异常')
    expect(wrapper.get('.scan-overwrite .el-switch').classes()).not.toContain('is-checked')
    wrapper.unmount()
  })

  it('identifies an unchanged repository and locks policy while scanning', async () => {
    vi.mocked(adminApi.autoScanSetting).mockResolvedValueOnce({ ...setting, running: true })
    vi.mocked(adminApi.autoScanLogs).mockResolvedValueOnce({
      records: [{ ...log, status: 'SKIPPED', errorMessage: '无新提交' }], pageNo: 1, pageSize: 10, total: 1,
    })
    const wrapper = await mountView()
    expect(wrapper.get('.scan-overwrite .el-switch').classes()).toContain('is-disabled')
    expect(wrapper.get('.scan-status').text()).toBe('已跳过')
    expect(wrapper.get('.scan-error').text()).toBe('无新提交')
    wrapper.unmount()
  })

  it('collects results across pages even if the user started from history', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const warning = vi.spyOn(ElMessage, 'warning')
    const wrapper = await mountView()
    try {
      vi.mocked(adminApi.autoScanLogs).mockImplementation(async (pageNo, size) => {
        const records = size !== 100 ? [log] : pageNo === 1 ? [{ ...log, id: 1002 }]
          : [{ ...log, id: 1001, status: 'FAILED', systemName: '系统甲', componentCount: 0 }]
        return { records, pageNo, pageSize: 1, total: 2 }
      })
      await wrapper.get('.primary-button').trigger('click')
      await flushPromises()
      expect(adminApi.autoScanLogs).toHaveBeenCalledWith(1, 1)
      await vi.advanceTimersByTimeAsync(5000)
      await flushPromises()
      expect(adminApi.autoScanLogs).toHaveBeenCalledWith(2, 100)
      expect(warning).toHaveBeenCalledWith(expect.stringContaining('系统甲扫描失败'))
    } finally {
      wrapper.unmount()
      warning.mockRestore()
      vi.useRealTimers()
    }
  })

  it('lists draft components with a link into the editor', async () => {
    const wrapper = await mountView()
    expect(adminApi.components).toHaveBeenCalledWith({ status: 'DRAFT' })
    const rows = wrapper.findAll('.scan-draft-row')
    expect(rows).toHaveLength(3)
    const first = rows[1]!
    expect(first.text()).toContain('审核进度摘要')
    expect(first.text()).toContain('AuditSummary')
    // 缺分类与版本号的草稿要标出来，因为发布前必填
    expect(first.text()).toContain('未分类（发布前必填）')
    expect(first.text()).toContain('未填写')
    expect(first.get('a').attributes('href')).toBe('/admin/components/1009/edit')
    expect(rows[2]!.text()).toContain('数据展示')
    wrapper.unmount()
  })

  it('points out that auto scan output is a draft', async () => {
    const wrapper = await mountView()
    const hint = wrapper.get('.scan-help-info')
    expect(hint.text()).toContain('草稿')
    expect(hint.text()).toContain('待发布草稿')
    expect(hint.text()).toContain('分类')
    wrapper.unmount()
  })

  it('keeps maintainers read-only', async () => {
    localStorage.clear()
    signIn(['MAINTAINER'])
    const wrapper = await mountView()
    expect(wrapper.get('.admin-page-head .primary-button').attributes('disabled')).toBeDefined()
    expect(wrapper.get('.scan-switch .el-switch').classes()).toContain('is-disabled')
    expect(wrapper.get('.scan-overwrite .el-switch').classes()).toContain('is-disabled')
    expect(wrapper.get('.scan-help-warn').text()).toContain('管理员')
    wrapper.unmount()
  })
})
