// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElMessage, ElOption, ElSelect } from 'element-plus'
import RepositoryManagementView from './RepositoryManagementView.vue'
import { adminApi, type AdminSystemItem, type RepositoryItem } from '../../api/admin'

vi.mock('../../api/admin', () => ({ adminApi: {
  repositories: vi.fn(), systems: vi.fn(), createRepository: vi.fn(), updateRepository: vi.fn(), checkRepository: vi.fn(),
} }))

const system: AdminSystemItem = { id: 1, code: 'BASE', name: '基础组件库', departmentId: 1, departmentName: '研发部' }
const otherSystem: AdminSystemItem = { ...system, id: 2, code: 'CRM', name: '客户系统' }
const repository: RepositoryItem = { id: 10, systemId: 1, systemCode: 'BASE', systemName: '基础组件库', departmentId: 1,
  repoUrl: 'https://git.example/team/components.git', defaultBranch: 'main', pathAliases: '@=src', enabled: true,
  remark: '', versionLock: 3, username: 'reader', hasAccessToken: true }

function mountPage() {
  return mount(RepositoryManagementView, { global: { plugins: [ElementPlus], stubs: {
    ElDialog: { props: ['modelValue', 'title'], template: '<section v-if="modelValue" role="dialog"><h2>{{ title }}</h2><slot/><footer><slot name="footer"/></footer></section>' },
    RouterLink: { props: ['to'], template: '<a :href="to"><slot/></a>' },
  } } })
}

async function openCreate(wrapper: ReturnType<typeof mountPage>) {
  await wrapper.get('.repo-add-button').trigger('click')
  await flushPromises()
}

function dialog(wrapper: ReturnType<typeof mountPage>) { return wrapper.get('[role="dialog"]') }

async function save(wrapper: ReturnType<typeof mountPage>) {
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('repository system options and request errors', () => {
  const wrappers: ReturnType<typeof mountPage>[] = []
  function page() { const wrapper = mountPage(); wrappers.push(wrapper); return wrapper }
  beforeEach(() => {
    vi.resetAllMocks()
    vi.mocked(adminApi.repositories).mockResolvedValue([repository])
    vi.mocked(adminApi.systems).mockResolvedValue({ admin: true, items: [system, otherSystem] })
    vi.spyOn(ElMessage, 'error').mockImplementation(() => undefined as never)
    vi.spyOn(ElMessage, 'success').mockImplementation(() => undefined as never)
  })
  afterEach(() => { wrappers.splice(0).forEach(wrapper => wrapper.unmount()); vi.restoreAllMocks() })

  it('shows named unconfigured systems and clears the previous editing selection for a new repository', async () => {
    const wrapper = page(); await flushPromises()
    await wrapper.get('.repo-row:not(.header) > button').trigger('click'); await flushPromises()
    expect(dialog(wrapper).findComponent(ElSelect).props('modelValue')).toBe(1)
    await dialog(wrapper).findAll('button').find(button => button.text() === '取消')!.trigger('click')
    await openCreate(wrapper)
    expect(dialog(wrapper).findComponent(ElSelect).props('modelValue')).toBe(2)
    expect(wrapper.findAllComponents(ElOption).map(option => [option.props('label'), option.props('value')]))
      .toEqual([['客户系统', 2]])
  })

  it('preserves successful system options when the repository request fails and supports retry', async () => {
    vi.mocked(adminApi.repositories).mockRejectedValueOnce({ response: { data: { message: '仓库列表查询失败' } } })
    const wrapper = page(); await flushPromises()
    expect(wrapper.text()).toContain('仓库列表查询失败')
    expect(wrapper.text()).not.toContain('尚未配置系统仓库')
    expect(ElMessage.error).toHaveBeenCalledWith('仓库列表查询失败')
    await openCreate(wrapper)
    expect(wrapper.findAllComponents(ElOption).map(option => option.props('label'))).toEqual(['基础组件库', '客户系统'])
    expect(dialog(wrapper).get('button[type="submit"]').attributes('disabled')).toBeDefined()
    await dialog(wrapper).findAll('button').find(button => button.text() === '重新加载')!.trigger('click'); await flushPromises()
    expect(dialog(wrapper).text()).not.toContain('仓库列表查询失败')
    expect(dialog(wrapper).findComponent(ElSelect).props('modelValue')).toBe(2)
    expect(dialog(wrapper).get('button[type="submit"]').attributes('disabled')).toBeUndefined()
  })

  it('keeps repository rows when system loading fails and shows the actual error', async () => {
    vi.mocked(adminApi.systems).mockRejectedValue({ response: { data: { message: '系统查询失败，请检查数据库' } } })
    const wrapper = page(); await flushPromises()
    expect(wrapper.get('.repo-row:not(.header)').text()).toContain('基础组件库')
    expect(wrapper.get('[role="alert"]').text()).toContain('系统查询失败，请检查数据库')
    expect(ElMessage.error).toHaveBeenCalledWith('系统查询失败，请检查数据库')
  })

  it('explains missing systems and links administrators to configuration without inserting test options', async () => {
    vi.mocked(adminApi.systems).mockResolvedValue({ admin: true, items: [] })
    vi.mocked(adminApi.repositories).mockResolvedValue([])
    const wrapper = page(); await flushPromises(); await openCreate(wrapper)
    expect(dialog(wrapper).text()).toContain('新增并启用业务系统及所属部门')
    expect(dialog(wrapper).get('a').attributes('href')).toBe('/admin/options')
    expect(dialog(wrapper).findAllComponents(ElOption)).toHaveLength(0)
    expect(dialog(wrapper).get('button[type="submit"]').attributes('disabled')).toBeDefined()
  })

  it('directs maintainers with no systems to their administrator', async () => {
    vi.mocked(adminApi.systems).mockResolvedValue({ admin: false, items: [] })
    const wrapper = page(); await flushPromises(); await openCreate(wrapper)
    expect(dialog(wrapper).text()).toContain('请联系管理员')
    expect(dialog(wrapper).find('a').exists()).toBe(false)
  })

  it('explains when all systems already have repositories and prevents a duplicate create', async () => {
    vi.mocked(adminApi.systems).mockResolvedValue({ admin: true, items: [system] })
    const wrapper = page(); await flushPromises(); await openCreate(wrapper)
    expect(dialog(wrapper).text()).toContain('可维护的系统均已配置仓库')
    expect(dialog(wrapper).get('button[type="submit"]').attributes('disabled')).toBeDefined()
    await save(wrapper)
    expect(adminApi.createRepository).not.toHaveBeenCalled()
  })

  it('retains a readable system label when editing a repository whose system has been disabled', async () => {
    vi.mocked(adminApi.systems).mockResolvedValue({ admin: true, items: [otherSystem] })
    const wrapper = page(); await flushPromises()
    await wrapper.get('.repo-row:not(.header) > button').trigger('click'); await flushPromises()
    expect(wrapper.findAllComponents(ElOption).map(option => option.props('label'))).toEqual(['基础组件库'])
    expect(dialog(wrapper).findComponent(ElSelect).props('disabled')).toBe(true)
  })

  it('rejects a malformed options response with visible feedback instead of a rendering exception', async () => {
    vi.mocked(adminApi.systems).mockResolvedValue({ admin: true } as never)
    const wrapper = page(); await flushPromises(); await openCreate(wrapper)
    expect(dialog(wrapper).text()).toContain('所属系统返回数据异常')
  })

  it('validates the required repository fields before sending a request', async () => {
    const wrapper = page(); await flushPromises(); await openCreate(wrapper); await save(wrapper)
    expect(dialog(wrapper).get('[role="alert"]').text()).toContain('请填写 Git 仓库地址')
    await dialog(wrapper).get('input[name="repoUrl"]').setValue('https://git.example/team/crm.git')
    await dialog(wrapper).get('input[name="defaultBranch"]').setValue(' '); await save(wrapper)
    expect(dialog(wrapper).get('[role="alert"]').text()).toContain('请填写默认分支')
    expect(adminApi.createRepository).not.toHaveBeenCalled()
  })

  it.each([
    [{ response: { data: { message: '该系统已经配置仓库' } } }, '该系统已经配置仓库'],
    [{ code: 'ERR_NETWORK' }, '无法连接后端服务'],
    [{ code: 'ECONNABORTED' }, '请求超时'],
  ])('keeps the editor open and shows save errors: %j', async (failure, text) => {
    vi.mocked(adminApi.createRepository).mockRejectedValue(failure)
    const wrapper = page(); await flushPromises(); await openCreate(wrapper)
    await dialog(wrapper).get('input[name="repoUrl"]').setValue('https://git.example/team/crm.git'); await save(wrapper)
    expect(dialog(wrapper).get('[role="alert"]').text()).toContain(text)
    expect(ElMessage.error).toHaveBeenCalledWith(expect.stringContaining(text))
  })

  it('never validates an unsaved token against the previous configuration', async () => {
    const wrapper = page(); await flushPromises()
    await wrapper.get('.repo-row:not(.header) > button').trigger('click'); await flushPromises()
    const button = dialog(wrapper).findAll('button').find(item => item.text() === '检测连接')!
    const token = dialog(wrapper).get('input[type="password"]')
    await token.setValue('new-token')
    expect(button.attributes('disabled')).toBeDefined()
    expect(dialog(wrapper).text()).toContain('请先保存配置')
    await button.trigger('click')
    expect(adminApi.checkRepository).not.toHaveBeenCalled()
    await token.setValue('')
    expect(button.attributes('disabled')).toBeUndefined()
  })

  it('catches connection check failures and allows another check', async () => {
    vi.mocked(adminApi.checkRepository).mockRejectedValueOnce({ response: { data: { message: 'Git 认证失败' } } })
      .mockResolvedValue({ available: false, message: '默认分支不存在', branch: 'main' })
    const wrapper = page(); await flushPromises()
    await wrapper.get('.repo-row:not(.header) > button').trigger('click'); await flushPromises()
    const button = dialog(wrapper).findAll('button').find(item => item.text() === '检测连接')!
    await button.trigger('click'); await flushPromises()
    expect(dialog(wrapper).get('[role="alert"]').text()).toContain('Git 认证失败')
    expect(ElMessage.error).toHaveBeenCalledWith('Git 认证失败')
    expect(button.attributes('disabled')).toBeUndefined()
    await button.trigger('click'); await flushPromises()
    expect(dialog(wrapper).get('[role="alert"]').text()).toContain('默认分支不存在')
  })

  it('prevents duplicate submissions and reports a refresh failure separately from a successful save', async () => {
    let resolveSave!: (item: RepositoryItem) => void
    vi.mocked(adminApi.createRepository).mockImplementation(() => new Promise(resolve => { resolveSave = resolve }))
    const wrapper = page(); await flushPromises(); await openCreate(wrapper)
    await dialog(wrapper).get('input[name="repoUrl"]').setValue('  https://git.example/team/crm.git  ')
    await wrapper.get('form').trigger('submit'); await wrapper.get('form').trigger('submit')
    expect(adminApi.createRepository).toHaveBeenCalledTimes(1)
    expect(adminApi.createRepository).toHaveBeenCalledWith(expect.objectContaining({ systemId: 2, repoUrl: 'https://git.example/team/crm.git' }))
    vi.mocked(adminApi.repositories).mockRejectedValueOnce(new Error('保存后列表刷新失败'))
    resolveSave({ ...repository, id: 11, systemId: 2 }); await flushPromises()
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false)
    expect(ElMessage.success).toHaveBeenCalledWith('仓库配置已创建')
    expect(wrapper.get('[role="alert"]').text()).toContain('保存后列表刷新失败')
  })
})
