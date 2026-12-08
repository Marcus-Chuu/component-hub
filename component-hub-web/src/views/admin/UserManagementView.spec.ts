// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus, { ElMessageBox, ElSelect } from 'element-plus'
import UserManagementView from './UserManagementView.vue'
import AdminLayout from '../../layouts/AdminLayout.vue'
import { userManagementApi, type ManagedUser } from '../../api/users'
import { authApi } from '../../api/auth'
import { PROFILE_STORAGE_KEY, TOKEN_STORAGE_KEY } from '../../api/http'

const { replace } = vi.hoisted(() => ({ replace: vi.fn() }))
vi.mock('vue-router', () => ({ useRouter: () => ({ replace }) }))
vi.mock('../../api/users', () => ({ userManagementApi: {list:vi.fn(),roles:vi.fn(),create:vi.fn(),update:vi.fn(),changeRoles:vi.fn(),changeStatus:vi.fn(),resetPassword:vi.fn(),cancel:vi.fn()} }))
vi.mock('../../api/auth', () => ({ authApi: { departments: vi.fn() } }))
vi.mock('element-plus', async (original) => ({...await original<typeof import('element-plus')>(), ElMessage:{success:vi.fn(),error:vi.fn()},ElMessageBox:{confirm:vi.fn()} }))

const account: ManagedUser = {id:2,employeeNo:'E002',name:'张三',departmentId:10,departmentName:'研发部',roles:['USER'],status:'ENABLED',createdAt:'2026-11-05T09:00:00',updatedAt:'2026-11-05T09:00:00',versionLock:3}
function signIn(roles: string[], id=1) {
  localStorage.setItem(TOKEN_STORAGE_KEY,'test-token')
  localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify({id,employeeNo:'ADMIN',name:'管理员',departmentId:10,departmentName:'研发部',roles}))
}
async function mountPage() {
  const pinia=createPinia();setActivePinia(pinia)
  const wrapper=mount(UserManagementView,{global:{plugins:[pinia,ElementPlus],stubs:{ElDialog:{props:['modelValue','title'],template:'<section v-if="modelValue" role="dialog"><h2>{{ title }}</h2><slot /></section>'}}}})
  await flushPromises()
  return wrapper
}
async function action(wrapper: Awaited<ReturnType<typeof mountPage>>, text: string) {
  await wrapper.get('[data-user-id="2"]').findAll('button').find(button=>button.text()===text)!.trigger('click')
  await flushPromises()
}
describe('user management',()=>{
  beforeEach(()=>{
    vi.clearAllMocks();localStorage.clear();signIn(['ADMIN'])
    vi.mocked(authApi.departments).mockResolvedValue([{id:10,code:'DEV',name:'研发部'}])
    vi.mocked(userManagementApi.roles).mockResolvedValue([{code:'ADMIN',name:'管理员'},{code:'MAINTAINER',name:'维护者'},{code:'USER',name:'普通用户'}])
    vi.mocked(userManagementApi.list).mockResolvedValue({records:[{...account}],total:1,pageNo:1,pageSize:20})
    vi.mocked(ElMessageBox.confirm).mockResolvedValue('confirm' as Awaited<ReturnType<typeof ElMessageBox.confirm>>)
  })
  it('lists user details and sends search filters',async()=>{
    const wrapper=await mountPage()
    expect(wrapper.text()).toContain('张三');expect(wrapper.text()).toContain('研发部');expect(wrapper.text()).toContain('已启用')
    expect(wrapper.text()).not.toContain('passwordHash')
    await wrapper.get('input[name="keyword"]').setValue('E002')
    await wrapper.get('.users-filters').trigger('submit')
    await flushPromises()
    expect(userManagementApi.list).toHaveBeenLastCalledWith(expect.objectContaining({keyword:'E002',pageNo:1,pageSize:20}))
    wrapper.unmount()
  })
  it('creates a user with explicit roles, department and confirmed password',async()=>{
    const wrapper=await mountPage()
    await wrapper.get('.admin-page-head button').trigger('click')
    await wrapper.get('input[name="employeeNo"]').setValue('E003')
    await wrapper.get('input[name="name"]').setValue('李四')
    wrapper.findAllComponents(ElSelect).at(-1)!.vm.$emit('update:modelValue',10)
    await wrapper.get('input[name="password"]').setValue('Password123')
    await wrapper.get('input[name="confirmPassword"]').setValue('Password123')
    await wrapper.get('.users-form').trigger('submit')
    await flushPromises()
    expect(userManagementApi.create).toHaveBeenCalledWith({employeeNo:'E003',name:'李四',departmentId:10,roles:['USER'],password:'Password123',confirmPassword:'Password123'})
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false)
    wrapper.unmount()
  })
  it('checks password confirmation and resets using the displayed account version',async()=>{
    const wrapper=await mountPage()
    await action(wrapper,'重置密码')
    expect(wrapper.get('input[name="password"]').attributes('type')).toBe('password')
    await wrapper.get('input[name="password"]').setValue('NewPassword123')
    await wrapper.get('input[name="confirmPassword"]').setValue('Different123')
    await wrapper.get('.users-form').trigger('submit');await flushPromises()
    expect(wrapper.get('[role="dialog"]').text()).toContain('不一致')
    expect(userManagementApi.resetPassword).not.toHaveBeenCalled()
    await wrapper.get('input[name="confirmPassword"]').setValue('NewPassword123')
    await wrapper.get('.users-form').trigger('submit');await flushPromises()
    expect(userManagementApi.resetPassword).toHaveBeenCalledWith(2,'NewPassword123','NewPassword123',3)
    wrapper.unmount()
  })
  it('updates roles and profile with optimistic concurrency versions',async()=>{
    const wrapper=await mountPage()
    await action(wrapper,'配置角色')
    await wrapper.get('input[type="checkbox"][value="MAINTAINER"]').setValue(true)
    await wrapper.get('.users-form').trigger('submit');await flushPromises()
    expect(userManagementApi.changeRoles).toHaveBeenCalledWith(2,['USER','MAINTAINER'],3)
    await action(wrapper,'编辑资料')
    expect(wrapper.get('input[name="employeeNo"]').attributes('disabled')).toBeDefined()
    await wrapper.get('input[name="name"]').setValue('张三修改')
    await wrapper.get('.users-form').trigger('submit');await flushPromises()
    expect(userManagementApi.update).toHaveBeenCalledWith(2,{name:'张三修改',departmentId:10,versionLock:3})
    wrapper.unmount()
  })
  it('requires confirmation to disable or cancel, and preserves cancelled users as read-only',async()=>{
    const wrapper=await mountPage()
    vi.mocked(ElMessageBox.confirm).mockRejectedValueOnce('cancel')
    await action(wrapper,'注销账号')
    expect(userManagementApi.cancel).not.toHaveBeenCalled()
    await action(wrapper,'停用')
    expect(userManagementApi.changeStatus).toHaveBeenCalledWith(2,'DISABLED',3)
    await action(wrapper,'注销账号')
    expect(userManagementApi.cancel).toHaveBeenCalledWith(2,3)
    expect(ElMessageBox.confirm).toHaveBeenLastCalledWith(expect.stringContaining('历史组件'), '注销账号', expect.any(Object))
    wrapper.unmount()
    vi.mocked(userManagementApi.list).mockResolvedValue({records:[{...account,status:'CANCELLED'}],total:1,pageNo:1,pageSize:20})
    const cancelled=await mountPage()
    expect(cancelled.get('[data-user-id="2"]').text()).toContain('已注销')
    expect(cancelled.get('[data-user-id="2"]').findAll('button').every(button=>button.attributes('disabled')!==undefined)).toBe(true)
    cancelled.unmount()
  })
  it('protects the current account and logs out after resetting its password',async()=>{
    signIn(['ADMIN'],2)
    const wrapper=await mountPage()
    for (const name of ['停用','注销账号']) expect(wrapper.get('[data-user-id="2"]').findAll('button').find(b=>b.text()===name)!.attributes('disabled')).toBeDefined()
    await action(wrapper,'重置密码')
    await wrapper.get('input[name="password"]').setValue('NewPassword123')
    await wrapper.get('input[name="confirmPassword"]').setValue('NewPassword123')
    await wrapper.get('.users-form').trigger('submit');await flushPromises()
    expect(localStorage.getItem(TOKEN_STORAGE_KEY)).toBeNull()
    expect(replace).toHaveBeenCalledWith({path:'/',query:{auth:'login'}})
    wrapper.unmount()
  })
  it('does not fetch users or show the management menu to maintainers',async()=>{
    signIn(['MAINTAINER'])
    const wrapper=await mountPage()
    expect(wrapper.text()).toContain('仅管理员')
    expect(userManagementApi.list).not.toHaveBeenCalled()
    wrapper.unmount()
    const pinia=createPinia();setActivePinia(pinia)
    const layout=mount(AdminLayout,{global:{plugins:[pinia],mocks:{$route:{path:'/admin/categories'}},stubs:{RouterView:true,RouterLink:{props:['to'],template:'<a :href="to"><slot/></a>'}}}})
    expect(layout.text()).not.toContain('用户管理')
    layout.unmount()
  })
  it('shows server failures and refreshes stale versions without discarding the edit',async()=>{
    const wrapper=await mountPage()
    await action(wrapper,'配置角色')
    vi.mocked(userManagementApi.changeRoles).mockRejectedValueOnce({response:{status:409,data:{message:'用户信息已变更，请刷新后重试'}}})
    await wrapper.get('.users-form').trigger('submit');await flushPromises()
    expect(wrapper.get('[role="dialog"]').text()).toContain('刷新后重试')
    expect(userManagementApi.list).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })
})
