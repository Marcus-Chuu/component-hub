<script setup lang="ts">
import { isCancel } from 'axios'
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElDialog, ElMessage, ElMessageBox, ElOption, ElPagination, ElSelect } from 'element-plus'
import { IconPlus, IconRefresh, IconSearch } from '@tabler/icons-vue'
import { authApi, type DepartmentItem } from '../../api/auth'
import { userManagementApi, type ManagedUser, type RoleOption, type UserRole, type UserStatus } from '../../api/users'
import { useUserStore } from '../../stores/user'

const user = useUserStore()
const router = useRouter()
const rows = ref<ManagedUser[]>([])
const departments = ref<DepartmentItem[]>([])
const roles = ref<RoleOption[]>([])
const loading = ref(false)
const saving = ref(false)
const busyId = ref<number>()
const loadError = ref('')
const optionsError = ref('')
const total = ref(0)
const pageNo = ref(1)
const pageSize = ref(20)
const filters = reactive({ keyword: '', status: '' as UserStatus | '', role: '' as UserRole | '', departmentId: undefined as number | undefined })
const editor = ref<'create' | 'profile' | 'roles' | 'password'>()
const target = ref<ManagedUser>()
const form = reactive({ employeeNo: '', name: '', departmentId: undefined as number | undefined, roles: [] as UserRole[], password: '', confirmPassword: '' })
const formError = ref('')
const statusLabels: Record<UserStatus, string> = { ENABLED: '已启用', DISABLED: '已停用', CANCELLED: '已注销' }
const roleLabels: Record<UserRole, string> = { ADMIN: '管理员', MAINTAINER: '维护者', USER: '普通用户' }
const titles = { create: '新增用户', profile: '编辑用户', roles: '配置角色', password: '重置密码' }
let requestId = 0

function message(error: unknown, fallback: string) {
  return (error as {response?:{data?:{message?:string}}})?.response?.data?.message || fallback
}

async function load() {
  if (!user.isAdmin) return
  const id = ++requestId
  loading.value = true
  loadError.value = ''
  try {
    const result = await userManagementApi.list({ keyword: filters.keyword.trim() || undefined, status: filters.status || undefined,
      role: filters.role || undefined, departmentId: filters.departmentId, pageNo: pageNo.value, pageSize: pageSize.value })
    if (id !== requestId) return
    rows.value = result.records
    total.value = result.total
    if (!rows.value.length && pageNo.value > 1 && total.value > 0) {
      pageNo.value = Math.ceil(total.value / pageSize.value)
      await load()
    }
  } catch (error) { if (id === requestId) loadError.value = message(error, '用户列表加载失败，请重试') }
  finally { if (id === requestId) loading.value = false }
}

async function loadOptions() {
  optionsError.value = ''
  try { [departments.value, roles.value] = await Promise.all([authApi.departments(), userManagementApi.roles()]) }
  catch (error) { optionsError.value = message(error, '部门或角色选项加载失败，请重试') }
}

function search() { pageNo.value = 1; void load() }
function resetSearch() { Object.assign(filters, {keyword:'',status:'',role:'',departmentId:undefined}); search() }
function open(mode: NonNullable<typeof editor.value>, row?: ManagedUser) {
  target.value = row ? { ...row, roles: [...row.roles] } : undefined
  Object.assign(form, { employeeNo: row?.employeeNo || '', name: row?.name || '', departmentId: row?.departmentId,
    roles: row ? [...row.roles] : ['USER'], password: '', confirmPassword: '' })
  formError.value = ''
  editor.value = mode
}
function closeEditor() {
  if (saving.value) return
  editor.value = undefined
  form.password = ''; form.confirmPassword = ''; target.value = undefined
}
function validate() {
  if (editor.value === 'create' || editor.value === 'profile') {
    if ((editor.value === 'create' && !form.employeeNo.trim()) || !form.name.trim() || !form.departmentId) return '请填写工号、姓名并选择所属部门'
    if (!departments.value.some(d => d.id === form.departmentId)) return '请选择有效的启用部门'
  }
  if (editor.value === 'create' || editor.value === 'roles') {
    if (!form.roles.length) return '请至少选择一个角色'
    if (target.value?.id === user.profile?.id && !form.roles.includes('ADMIN')) return '不能移除当前账号的管理员角色'
  }
  if (editor.value === 'create' || editor.value === 'password') {
    if (!form.password.trim() || form.password.length < 8 || form.password.length > 64 || new TextEncoder().encode(form.password).length > 72) return '密码需为 8～64 个字符且 UTF-8 不超过 72 字节'
    if (form.password !== form.confirmPassword) return '两次输入的密码不一致'
  }
  return ''
}

async function changedSelf(id: number | undefined) {
  if (id !== user.profile?.id) return false
  user.logout()
  ElMessage.success('账号信息已更新，请重新登录')
  await router.replace('/login')
  return true
}

async function save() {
  if (saving.value || !editor.value) return
  formError.value = validate()
  if (formError.value) return
  saving.value = true
  const mode = editor.value
  const row = target.value
  try {
    if (mode === 'create') await userManagementApi.create({ employeeNo: form.employeeNo.trim(), name: form.name.trim(),
      departmentId: form.departmentId!, roles: [...form.roles], password: form.password, confirmPassword: form.confirmPassword })
    else if (row && mode === 'profile') await userManagementApi.update(row.id, { name: form.name.trim(), departmentId: form.departmentId!, versionLock: row.versionLock })
    else if (row && mode === 'roles') await userManagementApi.changeRoles(row.id, [...form.roles], row.versionLock)
    else if (row && mode === 'password') await userManagementApi.resetPassword(row.id, form.password, form.confirmPassword, row.versionLock)
    saving.value = false
    closeEditor()
    if (await changedSelf(row?.id)) return
    ElMessage.success(mode === 'password' ? '密码已重置，该账号下次登录需修改初始密码' : '用户信息已保存')
    await load()
  } catch (error) {
    formError.value = message(error, '保存失败，请重试')
    if ((error as {response?:{status?:number}})?.response?.status === 409) await load()
  } finally { saving.value = false }
}

async function changeStatus(row: ManagedUser) {
  const next = row.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  try {
    await ElMessageBox.confirm(next === 'DISABLED' ? `停用 ${row.name}（${row.employeeNo}）后，该账号将立即无法访问系统。确认停用？` : `确认启用 ${row.name}（${row.employeeNo}）？`,
      next === 'DISABLED' ? '停用账号' : '启用账号', {type:'warning',confirmButtonText:'确认',cancelButtonText:'取消'})
  } catch { return }
  busyId.value = row.id
  try {
    await userManagementApi.changeStatus(row.id, next, row.versionLock)
    ElMessage.success(next === 'ENABLED' ? '账号已启用' : '账号已停用')
    await load()
  } catch (error) { if (!isCancel(error)) ElMessage.error(message(error, '账号状态更新失败')); await load() }
  finally { busyId.value = undefined }
}

async function cancelAccount(row: ManagedUser) {
  try {
    await ElMessageBox.confirm(`确认注销 ${row.name}（${row.employeeNo}）？该账号将无法登录，也不能通过本页面恢复；历史组件和操作记录会保留，工号不能重新注册。临时限制访问请使用“停用”。`,
      '注销账号', {type:'warning',confirmButtonText:'确认注销',cancelButtonText:'取消'})
  } catch { return }
  busyId.value = row.id
  try { await userManagementApi.cancel(row.id, row.versionLock); ElMessage.success('账号已注销'); await load() }
  catch (error) { if (!isCancel(error)) ElMessage.error(message(error, '注销失败')); await load() }
  finally { busyId.value = undefined }
}

function date(value: string) { return value ? value.replace('T', ' ').slice(0, 19) : '—' }
onMounted(async () => { if (user.isAdmin) await Promise.all([loadOptions(), load()]) })
</script>

<template>
  <div class="admin-page users-page">
    <header class="admin-page-head"><div><div class="breadcrumb"><span>后台管理</span> / <b>用户管理</b></div><h1>用户管理</h1><p>查看全部账号，维护用户资料、角色与登录权限。</p></div><button v-if="user.isAdmin" class="primary-button" :disabled="!!optionsError || !roles.length" @click="open('create')"><IconPlus :size="18" />新增用户</button></header>
    <p v-if="!user.isAdmin" role="alert">仅管理员可以查看和管理用户。</p>
    <template v-else>
      <div v-if="optionsError" class="users-error" role="alert">{{ optionsError }}<button class="secondary-button" @click="loadOptions">重试</button></div>
      <form class="users-filters editor-panel" @submit.prevent="search">
        <label class="users-keyword">工号 / 姓名<input v-model="filters.keyword" name="keyword" maxlength="128" placeholder="搜索工号或姓名" /></label>
        <label>所属部门<el-select v-model="filters.departmentId" clearable placeholder="全部部门"><el-option v-for="item in departments" :key="item.id" :label="item.name" :value="item.id" /></el-select></label>
        <label>角色<el-select v-model="filters.role" clearable placeholder="全部角色"><el-option v-for="item in roles" :key="item.code" :label="roleLabels[item.code]" :value="item.code" /></el-select></label>
        <label>账号状态<el-select v-model="filters.status" clearable placeholder="全部状态"><el-option v-for="(label, value) in statusLabels" :key="value" :label="label" :value="value" /></el-select></label>
        <button class="primary-button" type="submit" :disabled="loading"><IconSearch :size="16" />查询</button><button class="secondary-button" type="button" @click="resetSearch">重置</button>
      </form>
      <section class="editor-panel users-results" aria-label="用户列表" :aria-busy="loading">
        <div class="users-list-head"><span>共 {{ total }} 个账号（含已注销账号）</span><button class="secondary-button" :disabled="loading" @click="load"><IconRefresh :size="16" />刷新</button></div>
        <div v-if="loadError" class="users-error" role="alert">{{ loadError }}</div>
        <div class="users-table-scroll"><table class="users-table"><thead><tr><th>ID / 工号</th><th>姓名</th><th>所属部门</th><th>角色</th><th>状态</th><th>创建 / 更新时间</th><th>操作</th></tr></thead><tbody>
          <tr v-for="row in rows" :key="row.id" :data-user-id="row.id">
            <td><strong>{{ row.employeeNo }}</strong><small>ID {{ row.id }}</small></td><td>{{ row.name }}<small v-if="row.id === user.profile?.id">当前账号</small></td><td>{{ row.departmentName || '—' }}</td>
            <td><span v-for="role in row.roles" :key="role" class="users-role">{{ roleLabels[role] || role }}</span><span v-if="!row.roles.length">未配置</span></td>
            <td><span class="users-status" :class="row.status.toLowerCase()">{{ statusLabels[row.status] }}</span></td>
            <td><span>{{ date(row.createdAt) }}</span><small>{{ date(row.updatedAt) }}</small></td>
            <td><div class="users-actions">
              <button :disabled="row.status === 'CANCELLED' || busyId !== undefined || !!optionsError" @click="open('profile', row)">编辑资料</button>
              <button :disabled="row.status === 'CANCELLED' || busyId !== undefined || !roles.length" @click="open('roles', row)">配置角色</button>
              <button :disabled="row.status === 'CANCELLED' || busyId !== undefined" @click="open('password', row)">重置密码</button>
              <button :disabled="row.status === 'CANCELLED' || busyId !== undefined || row.id === user.profile?.id" @click="changeStatus(row)">{{ row.status === 'DISABLED' ? '启用' : '停用' }}</button>
              <button class="users-danger" :disabled="row.status === 'CANCELLED' || busyId !== undefined || row.id === user.profile?.id" @click="cancelAccount(row)">注销账号</button>
            </div></td>
          </tr>
          <tr v-if="!rows.length"><td colspan="7" class="users-empty">{{ loading ? '正在加载用户…' : loadError ? '请重试加载' : '暂无符合条件的用户' }}</td></tr>
        </tbody></table></div>
        <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" :page-sizes="[10,20,50,100]" layout="total, sizes, prev, pager, next" :disabled="loading" @current-change="load" @size-change="search" />
      </section>
      <p class="users-note">密码只支持设置或重置。修改账号信息后，该账号需要重新登录；系统会阻止停用、注销当前账号或移除最后一名启用管理员。</p>
      <el-dialog :model-value="!!editor" :title="editor ? titles[editor] : ''" width="520px" :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" :before-close="closeEditor" @closed="closeEditor">
        <form class="users-form" @submit.prevent="save">
          <p v-if="target" class="users-target">{{ target.name }} · {{ target.employeeNo }}</p>
          <template v-if="editor === 'create' || editor === 'profile'">
            <label>工号<input v-model="form.employeeNo" name="employeeNo" maxlength="64" :disabled="editor === 'profile'" autocomplete="off" required /></label>
            <label>姓名<input v-model="form.name" name="name" maxlength="128" required /></label>
            <label>所属部门<el-select v-model="form.departmentId" placeholder="请选择部门"><el-option v-for="item in departments" :key="item.id" :label="item.name" :value="item.id" /></el-select></label>
          </template>
          <fieldset v-if="editor === 'create' || editor === 'roles'"><legend>用户角色（至少选择一项）</legend><label v-for="role in roles" :key="role.code" class="users-checkbox"><input v-model="form.roles" type="checkbox" :value="role.code" :disabled="target?.id === user.profile?.id && role.code === 'ADMIN'" />{{ roleLabels[role.code] }}<small>{{ role.code }}</small></label></fieldset>
          <template v-if="editor === 'create' || editor === 'password'">
            <p class="users-password-hint">{{ editor === 'create' ? '设置初始密码' : '重置后旧密码和现有登录凭证立即失效' }}，用户下次登录需修改初始密码。密码为 8～64 个字符，UTF-8 最多 72 字节。</p>
            <label>新密码<input v-model="form.password" name="password" type="password" minlength="8" maxlength="64" autocomplete="new-password" required /></label>
            <label>确认密码<input v-model="form.confirmPassword" name="confirmPassword" type="password" maxlength="64" autocomplete="new-password" required /></label>
          </template>
          <p v-if="formError" class="users-error" role="alert">{{ formError }}</p>
          <div class="users-dialog-actions"><button class="secondary-button" type="button" :disabled="saving" @click="closeEditor">取消</button><button class="primary-button" type="submit" :disabled="saving">{{ saving ? '正在保存…' : '保存' }}</button></div>
        </form>
      </el-dialog>
    </template>
  </div>
</template>

<style scoped>
.users-filters{display:flex;gap:14px;align-items:end;flex-wrap:wrap;padding:18px 20px;margin-bottom:16px}.users-filters label{display:grid;gap:7px;min-width:145px;flex:1;font-size:var(--size-body);font-weight:600;color:var(--text-main)}.users-filters .users-keyword{flex:1.5;min-width:190px}.users-filters input,.users-form input:not([type=checkbox]){height:36px;border:1px solid var(--line-strong);border-radius:var(--radius-sm);padding:0 10px;width:100%;box-sizing:border-box;font:inherit;font-weight:400}.users-results{padding:18px 20px}.users-list-head{display:flex;align-items:center;justify-content:space-between;color:var(--text-muted);margin-bottom:14px;font-size: var(--size-caption)}.users-table-scroll{overflow:auto}.users-table{width:100%;border-collapse:collapse;text-align:left;font-size:var(--size-body);line-height:var(--leading-table);min-width:980px}.users-table th{background:var(--surface-subtle);color:var(--text-muted);font-weight:600;font-size: var(--size-caption);white-space:nowrap}.users-table td,.users-table th{padding:13px 12px;border-bottom:1px solid var(--line)}.users-table tr:hover td{background:var(--surface-subtle)}.users-table small{display:block;color:var(--text-subtle);margin-top:4px;font-size: var(--size-caption)}.users-role{display:inline-block;border:1px solid var(--line);background:var(--surface-subtle);border-radius:4px;padding:2px 7px;margin:2px 4px 2px 0;font-size: var(--size-caption);white-space:nowrap}.users-status{border-radius:4px;padding:3px 8px;font-size: var(--size-caption);font-weight:500;white-space:nowrap;background:#f2f4f7;color:var(--text-muted)}.users-status.enabled{color:var(--color-success);background:var(--color-success-soft)}.users-status.disabled{color:var(--color-warning);background:var(--color-warning-soft)}.users-actions{display:flex;gap:12px;flex-wrap:wrap;max-width:250px}.users-actions button{padding:0;border:0;background:transparent;color:var(--color-primary);cursor:pointer;font:inherit;font-weight:500;white-space:nowrap}.users-actions .users-danger{color:var(--color-danger)}.users-actions button:disabled{color:#b0b6c1;cursor:not-allowed}.users-table .users-empty{text-align:center;padding:48px;color:var(--text-subtle)}.el-pagination{margin-top:18px;justify-content:flex-end}.users-note,.users-password-hint{color:var(--text-muted);font-size: var(--size-caption);line-height:1.7;margin-top:14px}.users-error{color:var(--color-danger);background:var(--color-danger-soft);border:1px solid var(--color-danger-border);padding:12px;border-radius:var(--radius-sm);font-size: var(--size-caption);line-height:1.7}.users-error button{margin-left:12px}.users-form{display:grid;gap:16px}.users-form>label{display:grid;gap:7px;color:var(--text-main);font-size:var(--size-body);font-weight:600}.users-form fieldset{border:1px solid var(--line);border-radius:var(--radius-sm);padding:14px;display:grid;gap:10px}.users-form legend{padding:0 6px;color:var(--text-muted);font-size: var(--size-caption);font-weight:600}.users-checkbox{display:flex;align-items:center;gap:8px;font-weight:400}.users-checkbox small{color:var(--text-subtle);margin-left:auto}.users-target{background:var(--surface-subtle);margin:0;padding:10px 12px;border-radius:var(--radius-sm);font-weight:600}.users-dialog-actions{display:flex;justify-content:flex-end;gap:10px;margin-top:8px}.users-form input:disabled{background:var(--surface-subtle);color:var(--text-muted)}@media(max-width:700px){.users-filters{padding:14px}.users-results{padding:12px}.el-pagination{overflow:auto;justify-content:flex-start}.users-filters label{min-width:40%}}
</style>
