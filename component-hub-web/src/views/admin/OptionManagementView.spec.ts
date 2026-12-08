// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus, { ElMessageBox, ElSelect } from 'element-plus'
import OptionManagementView from './OptionManagementView.vue'
import { optionApi, type ConfiguredOption, type OptionReferences } from '../../api/options'
import { TOKEN_STORAGE_KEY, PROFILE_STORAGE_KEY } from '../../api/http'

vi.mock('../../api/options',()=>({optionApi:{list:vi.fn(),create:vi.fn(),update:vi.fn(),remove:vi.fn()}}))
vi.mock('element-plus',async original=>({...await original<typeof import('element-plus')>(),ElMessage:{success:vi.fn(),error:vi.fn()},ElMessageBox:{confirm:vi.fn()}}))
const empty: OptionReferences={users:0,systems:0,categories:0,components:0,repositories:0,tasks:0,scanLogs:0}
const department: ConfiguredOption={id:1,code:'DEV',name:'研发部',status:'ENABLED',sortNo:0,versionLock:3,references:{...empty,users:2},createdAt:'',updatedAt:''}
const unused: ConfiguredOption={...department,id:3,code:'TEST',name:'空闲部门',references:{...empty}}
const system: ConfiguredOption={...department,id:2,code:'CRM',name:'客户系统',departmentId:1,departmentName:'研发部',sortNo:10,references:{...empty,repositories:1}}
function signIn(roles:string[]){localStorage.setItem(TOKEN_STORAGE_KEY,'test');localStorage.setItem(PROFILE_STORAGE_KEY,JSON.stringify({id:9,name:'管理员',employeeNo:'ADMIN',departmentId:1,departmentName:'研发部',roles}))}
async function mountPage(){const pinia=createPinia();setActivePinia(pinia);const wrapper=mount(OptionManagementView,{global:{plugins:[pinia,ElementPlus],stubs:{ElDialog:{props:['modelValue','title'],template:'<section v-if="modelValue" role="dialog"><h2>{{ title }}</h2><slot/></section>'}}}});await flushPromises();return wrapper}
async function action(wrapper:Awaited<ReturnType<typeof mountPage>>,id:number,name:string){await wrapper.get(`[data-option-id="${id}"]`).findAll('button').find(button=>button.text()===name)!.trigger('click');await flushPromises()}
describe('base option management',()=>{
  beforeEach(()=>{
    vi.clearAllMocks();localStorage.clear();signIn(['ADMIN'])
    vi.mocked(optionApi.list).mockImplementation(async kind=>kind==='departments'?[department,unused]:[system])
    vi.mocked(ElMessageBox.confirm).mockResolvedValue('confirm' as Awaited<ReturnType<typeof ElMessageBox.confirm>>)
  })
  it('lists departments with references and sends literal search filters',async()=>{
    const wrapper=await mountPage();expect(wrapper.text()).toContain('研发部');expect(wrapper.text()).toContain('用户 2')
    await wrapper.get('input[name="keyword"]').setValue('DEV');await wrapper.get('.options-filters').trigger('submit');await flushPromises()
    expect(optionApi.list).toHaveBeenLastCalledWith('departments',{keyword:'DEV',status:undefined});wrapper.unmount()
  })
  it('creates a department and edits its name and code',async()=>{
    const wrapper=await mountPage();await wrapper.get('.admin-page-head button').trigger('click')
    await wrapper.get('input[name="code"]').setValue('OPS');await wrapper.get('input[name="name"]').setValue('运维部')
    await wrapper.get('.options-form').trigger('submit');await flushPromises()
    expect(optionApi.create).toHaveBeenCalledWith('departments',{code:'OPS',name:'运维部',status:'ENABLED'})
    await action(wrapper,1,'编辑')
    await wrapper.get('input[name="code"]').setValue('DEV_NEW')
    await wrapper.get('input[name="name"]').setValue('应用研发部');await wrapper.get('.options-form').trigger('submit');await flushPromises()
    expect(optionApi.update).toHaveBeenCalledWith('departments',1,{code:'DEV_NEW',name:'应用研发部',status:'ENABLED'},3);wrapper.unmount()
  })
  it('creates a system with department and sort order',async()=>{
    const wrapper=await mountPage();await wrapper.findAll('[role="tab"]')[1]!.trigger('click');await flushPromises()
    expect(wrapper.text()).toContain('客户系统');await wrapper.get('.admin-page-head button').trigger('click')
    await wrapper.get('input[name="code"]').setValue('ERP');await wrapper.get('input[name="name"]').setValue('资源系统')
    wrapper.get('.options-form').findAllComponents(ElSelect)[0]!.vm.$emit('update:modelValue',1)
    await wrapper.get('input[name="sortNo"]').setValue('20');await wrapper.get('.options-form').trigger('submit');await flushPromises()
    expect(optionApi.create).toHaveBeenCalledWith('systems',{code:'ERP',name:'资源系统',status:'ENABLED',departmentId:1,sortNo:20});wrapper.unmount()
  })
  it('blocks deletion of referenced options and confirms disabling',async()=>{
    const wrapper=await mountPage();const remove=wrapper.get('[data-option-id="1"]').findAll('button').find(b=>b.text()==='删除')!
    expect(remove.attributes('disabled')).toBeDefined();await remove.trigger('click');expect(optionApi.remove).not.toHaveBeenCalled()
    await action(wrapper,1,'停用');expect(optionApi.update).toHaveBeenCalledWith('departments',1,{code:'DEV',name:'研发部',status:'DISABLED'},3)
    expect(ElMessageBox.confirm).toHaveBeenCalledWith(expect.stringContaining('历史数据保留'),expect.anything(),expect.anything())
    wrapper.unmount()
  })
  it('only deletes an unused option after confirmation using its version',async()=>{
    const wrapper=await mountPage();vi.mocked(ElMessageBox.confirm).mockRejectedValueOnce('cancel')
    await action(wrapper,3,'删除');expect(optionApi.remove).not.toHaveBeenCalled()
    await action(wrapper,3,'删除');expect(optionApi.remove).toHaveBeenCalledWith('departments',3,3);wrapper.unmount()
  })
  it('prevents moving a referenced system and handles stale edits',async()=>{
    const wrapper=await mountPage();await wrapper.findAll('[role="tab"]')[1]!.trigger('click');await flushPromises();await action(wrapper,2,'编辑')
    expect(wrapper.get('.options-form').findAllComponents(ElSelect)[0]!.props('disabled')).toBe(true)
    vi.mocked(optionApi.update).mockRejectedValueOnce({response:{status:409,data:{message:'选项已变更，请刷新后重试'}}})
    await wrapper.get('.options-form').trigger('submit');await flushPromises()
    expect(wrapper.get('[role="dialog"]').text()).toContain('重新编辑');expect(wrapper.get('.options-form button[type="submit"]').attributes('disabled')).toBeDefined()
    wrapper.unmount()
  })
  it('never fetches configuration for maintainers',async()=>{
    signIn(['MAINTAINER']);const wrapper=await mountPage();expect(wrapper.text()).toContain('仅管理员');expect(optionApi.list).not.toHaveBeenCalled();wrapper.unmount()
  })
  it('discards a delayed response from the previous tab',async()=>{
    const wrapper=await mountPage();let resolveOld!:(rows:ConfiguredOption[])=>void
    vi.mocked(optionApi.list).mockImplementation((kind,params)=>kind==='departments'&&params?.keyword==='delayed'?new Promise(resolve=>{resolveOld=resolve}):Promise.resolve(kind==='departments'?[department]:[system]))
    await wrapper.get('input[name="keyword"]').setValue('delayed');await wrapper.get('.options-filters').trigger('submit')
    await wrapper.findAll('[role="tab"]')[1]!.trigger('click');await flushPromises();resolveOld([unused]);await flushPromises()
    expect(wrapper.get('.options-table').text()).toContain('客户系统');expect(wrapper.get('.options-table').text()).not.toContain('空闲部门');wrapper.unmount()
  })
})
