<script setup lang="ts">
import { isCancel } from 'axios'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElDialog, ElMessage, ElMessageBox, ElOption, ElSelect } from 'element-plus'
import { IconBuilding, IconPlus, IconRefresh, IconSearch, IconStack2 } from '@tabler/icons-vue'
import { optionApi, type ConfiguredOption, type OptionKind, type OptionPayload, type OptionReferences, type OptionStatus } from '../../api/options'
import { useUserStore } from '../../stores/user'

const user = useUserStore()
const kind = ref<OptionKind>('departments')
const label = computed(() => kind.value === 'departments' ? '部门' : '业务系统')
const rows = ref<ConfiguredOption[]>([])
const departments = ref<ConfiguredOption[]>([])
const loading = ref(false)
const error = ref('')
const keyword = ref('')
const status = ref<OptionStatus | ''>('')
const editor = ref(false)
const target = ref<ConfiguredOption>()
const saving = ref(false)
const busy = ref(false)
const formError = ref('')
const stale = ref(false)
const form = reactive<OptionPayload>({ code: '', name: '', status: 'ENABLED', departmentId: undefined, sortNo: 0 })
const departmentOptions = computed(() => departments.value.filter(d => d.status === 'ENABLED' || d.id === target.value?.departmentId))
const referenceNames: Record<keyof OptionReferences, string> = {
  users: '用户', systems: '系统', categories: '分类', components: '组件',
  repositories: '仓库', tasks: '解析任务', scanLogs: '扫描记录',
}
let loadId = 0

function totalReferences(row: ConfiguredOption) {
  return Object.values(row.references).reduce((total, value) => total + value, 0)
}

function referenceText(row: ConfiguredOption) {
  return Object.entries(row.references)
    .filter(([, count]) => count > 0)
    .map(([name, count]) => `${referenceNames[name as keyof OptionReferences]} ${count}`)
    .join(' · ') || '暂无引用'
}

function message(cause: unknown, fallback: string) {
  return (cause as {response?: {data?: {message?: string}}})?.response?.data?.message || fallback
}

async function load() {
  if (!user.isAdmin) return
  const id = ++loadId
  const currentKind = kind.value
  loading.value = true
  error.value = ''
  try {
    const [items, departmentItems] = await Promise.all([
      optionApi.list(currentKind, { keyword: keyword.value.trim() || undefined, status: status.value || undefined }),
      currentKind === 'systems' ? optionApi.list('departments') : Promise.resolve(undefined),
    ])
    if (id !== loadId) return
    rows.value = items
    if (departmentItems) departments.value = departmentItems
  } catch (cause) {
    if (id === loadId) error.value = message(cause, '基础选项加载失败，请重试')
  } finally {
    if (id === loadId) loading.value = false
  }
}

function selectKind(next: OptionKind) {
  if (kind.value === next || saving.value || busy.value) return
  close()
  kind.value = next
  keyword.value = ''
  status.value = ''
  rows.value = []
  void load()
}

function open(row?: ConfiguredOption) {
  target.value = row
  Object.assign(form, row ? {
    code: row.code, name: row.name, status: row.status, departmentId: row.departmentId, sortNo: row.sortNo,
  } : {
    code: '', name: '', status: 'ENABLED', departmentId: undefined, sortNo: 0,
  })
  formError.value = ''
  stale.value = false
  editor.value = true
}

function close() {
  if (saving.value) return
  editor.value = false
  target.value = undefined
  formError.value = ''
  stale.value = false
}

function payload(): OptionPayload {
  return {
    code: form.code.trim(), name: form.name.trim(), status: form.status,
    ...(kind.value === 'systems' ? { departmentId: form.departmentId, sortNo: form.sortNo } : {}),
  }
}

async function save() {
  if (saving.value || stale.value) return
  if (!form.code.trim() || !form.name.trim()) {
    formError.value = '请填写编码和名称'
    return
  }
  if (kind.value === 'systems' && !form.departmentId) {
    formError.value = '请选择所属部门'
    return
  }
  saving.value = true
  formError.value = ''
  try {
    if (target.value) {
      await optionApi.update(kind.value, target.value.id, payload(), target.value.versionLock)
    } else {
      await optionApi.create(kind.value, payload())
    }
    saving.value = false
    close()
    ElMessage.success('基础选项已保存')
    await load()
  } catch (cause) {
    formError.value = message(cause, '保存失败，请重试')
    if ((cause as {response?:{status?:number}})?.response?.status === 409) {
      const code = (cause as {response?:{data?:{code?:string}}})?.response?.data?.code
      stale.value = !!target.value && code !== 'OPTION_CODE_409'
      await load()
    }
  } finally {
    saving.value = false
  }
}

async function toggle(row: ConfiguredOption) {
  const selectedKind = kind.value
  const next = row.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  try {
    await ElMessageBox.confirm(next === 'DISABLED'
      ? `确认停用「${row.name}」？停用后不能新选用${selectedKind === 'departments' ? '该部门及其系统' : '该系统'}，相关自动扫描将跳过。已有账号和历史数据保留。`
      : `确认启用「${row.name}」？`, next === 'DISABLED' ? '停用选项' : '启用选项', {
      type: 'warning', confirmButtonText: '确认', cancelButtonText: '取消',
    })
  } catch {
    return
  }
  busy.value = true
  try {
    await optionApi.update(selectedKind, row.id, {
      code: row.code, name: row.name, status: next,
      ...(selectedKind === 'systems' ? { departmentId: row.departmentId, sortNo: row.sortNo } : {}),
    }, row.versionLock)
    ElMessage.success(next === 'ENABLED' ? '选项已启用' : '选项已停用')
    await load()
  } catch (cause) {
    if (!isCancel(cause)) ElMessage.error(message(cause, '状态更新失败'))
    await load()
  } finally {
    busy.value = false
  }
}

async function remove(row: ConfiguredOption) {
  if (totalReferences(row) > 0) return
  const selectedKind = kind.value
  try {
    await ElMessageBox.confirm(`确认删除「${row.name}」（${row.code}）？删除后不再出现在下拉选项中，原编码将保留且不能重复使用。`, '删除选项', {type:'warning',confirmButtonText:'确认删除',cancelButtonText:'取消'})
  } catch {
    return
  }
  busy.value = true
  try {
    await optionApi.remove(selectedKind, row.id, row.versionLock)
    ElMessage.success('选项已删除')
    await load()
  } catch (cause) {
    if (!isCancel(cause)) ElMessage.error(message(cause, '删除失败'))
    await load()
  } finally {
    busy.value = false
  }
}
onMounted(load)
</script>

<template>
  <div class="admin-page options-page">
    <header class="admin-page-head"><div><div class="breadcrumb"><span>后台管理</span> / <b>基础选项管理</b></div><h1>基础选项管理</h1><p>维护各页面下拉框使用的部门与业务系统。</p></div><button v-if="user.isAdmin" class="primary-button" :disabled="loading || busy" @click="open()"><IconPlus :size="18" />新增{{ label }}</button></header>
    <p v-if="!user.isAdmin" role="alert">仅管理员可以配置基础选项。</p>
    <template v-else>
      <nav class="options-tabs" role="tablist" aria-label="基础选项类型"><button role="tab" :aria-selected="kind === 'departments'" :class="{active:kind === 'departments'}" :disabled="saving || busy" @click="selectKind('departments')"><IconBuilding :size="18" />部门</button><button role="tab" :aria-selected="kind === 'systems'" :class="{active:kind === 'systems'}" :disabled="saving || busy" @click="selectKind('systems')"><IconStack2 :size="18" />业务系统</button></nav>
      <form class="options-filters editor-panel" @submit.prevent="load"><label>名称 / 编码<input v-model="keyword" name="keyword" maxlength="128" :placeholder="`搜索${label}名称或编码`" /></label><label>状态<el-select v-model="status" clearable placeholder="全部状态"><el-option label="已启用" value="ENABLED"/><el-option label="已停用" value="DISABLED"/></el-select></label><button type="submit" class="primary-button" :disabled="loading"><IconSearch :size="16" />查询</button><button type="button" class="secondary-button" :disabled="loading" @click="keyword='';status='';load()">重置</button></form>
      <section class="editor-panel options-results" :aria-label="`${label}列表`" :aria-busy="loading">
        <div class="options-list-head"><b>{{ label }}配置 · {{ rows.length }} 项</b><button class="secondary-button" :disabled="loading || busy" @click="load"><IconRefresh :size="16" />刷新</button></div>
        <p v-if="error" class="options-error" role="alert">{{ error }}</p>
        <div class="options-table-scroll"><table class="options-table"><thead><tr><th>名称 / 编码</th><th v-if="kind === 'systems'">所属部门</th><th v-if="kind === 'systems'">排序</th><th>状态</th><th>引用情况</th><th>操作</th></tr></thead><tbody>
          <tr v-for="row in rows" :key="row.id" :data-option-id="row.id"><td><strong>{{ row.name }}</strong><small>{{ row.code }} · ID {{ row.id }}</small></td><td v-if="kind === 'systems'">{{ row.departmentName || '—' }}</td><td v-if="kind === 'systems'">{{ row.sortNo }}</td><td><span class="options-status" :class="row.status.toLowerCase()">{{ row.status === 'ENABLED' ? '已启用' : '已停用' }}</span></td><td class="options-references">{{ referenceText(row) }}</td><td><div class="options-actions"><button :disabled="busy || loading" @click="open(row)">编辑</button><button :disabled="busy || loading" @click="toggle(row)">{{ row.status === 'ENABLED' ? '停用' : '启用' }}</button><button class="options-danger" :disabled="busy || loading || totalReferences(row) > 0" :title="totalReferences(row) ? '已有关联数据，请停用或先迁移引用' : '删除选项'" @click="remove(row)">删除</button></div></td></tr>
          <tr v-if="!rows.length"><td :colspan="kind === 'systems' ? 6 : 4" class="options-empty">{{ loading ? '正在加载…' : error ? '加载失败，请重试' : `暂无${label}配置` }}</td></tr>
        </tbody></table></div>
      </section>
      <p class="options-help">保存后重新打开相关页面，即可获取最新选项。停用部门会隐藏该部门及其系统选项，并跳过相关后续自动扫描。有关联数据的选项可停用，删除前需要迁移关联数据。分类选项请在“分类管理”维护。</p>
      <el-dialog :model-value="editor" :title="`${target ? '编辑' : '新增'}${label}`" width="520px" :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" :before-close="close" @closed="close">
        <form class="options-form" @submit.prevent="save">
          <label>编码<input v-model="form.code" name="code" maxlength="64" required placeholder="唯一编码，如 DEV / CRM" /><small>编码用于区分配置项，请使用唯一值。</small></label>
          <label>名称<input v-model="form.name" name="name" maxlength="128" required /></label>
          <template v-if="kind === 'systems'"><label>所属部门<el-select v-model="form.departmentId" :disabled="!!target && totalReferences(target) > 0" placeholder="请选择启用部门"><el-option v-for="department in departmentOptions" :key="department.id" :label="department.name + (department.status === 'DISABLED' ? '（已停用）' : '')" :value="department.id" :disabled="department.status !== 'ENABLED'" /></el-select><small v-if="target && totalReferences(target)">系统已有关联数据，所属部门不可直接变更。</small><small v-if="!departments.some(d => d.status === 'ENABLED')">暂无启用部门，请先在部门页签新增或启用部门。</small></label><label>排序值<input v-model.number="form.sortNo" name="sortNo" type="number" min="-2147483648" max="2147483647" step="1" required /></label></template>
          <label>状态<el-select v-model="form.status"><el-option label="已启用" value="ENABLED" /><el-option label="已停用" value="DISABLED" /></el-select></label>
          <p v-if="formError" class="options-error" role="alert">{{ formError }}<span v-if="stale">请关闭编辑框，在最新列表中重新编辑。</span></p>
          <div class="options-dialog-actions"><button type="button" class="secondary-button" :disabled="saving" @click="close">取消</button><button class="primary-button" type="submit" :disabled="saving || stale">{{ saving ? '正在保存…' : '保存' }}</button></div>
        </form>
      </el-dialog>
    </template>
  </div>
</template>

<style scoped>
.options-tabs {
  display:flex;
  gap:8px;
  border-bottom:1px solid var(--line);
  margin-bottom:18px;
}
.options-tabs button {
  display:flex;
  align-items:center;
  gap:8px;
  padding:10px 18px;
  border:0;
  border-bottom:2px solid transparent;
  background:transparent;
  color:var(--text-muted);
  cursor:pointer;
  font:inherit;
  font-weight:500;
}
.options-tabs button.active {
  color:var(--color-primary);
  border-bottom-color:var(--color-primary);
  font-weight:600;
}
.options-filters {
  padding:18px 20px;
  display:flex;
  align-items:end;
  gap:14px;
  margin-bottom:16px;
  flex-wrap:wrap;
}
.options-filters label,.options-form>label {
  display:grid;
  gap:7px;
  color:var(--text-main);
  font-size:var(--size-body);
  font-weight:600;
}
.options-filters label:first-child {
  min-width:230px;
  flex:1;
}
.options-filters .el-select {
  min-width:150px;
}
.options-filters input,.options-form input {
  box-sizing:border-box;
  width:100%;
  height:36px;
  padding:0 10px;
  border:1px solid var(--line-strong);
  border-radius:var(--radius-sm);
  font:inherit;
  font-weight:400;
}
.options-form input:disabled {
  background:var(--surface-subtle);
  color:var(--text-muted);
}
.options-results {
  padding:18px 20px;
}
.options-list-head {
  display:flex;
  align-items:center;
  justify-content:space-between;
  margin-bottom:14px;
  font-size:14px;
  color:var(--text-strong);
}
.options-table-scroll {
  overflow:auto;
}
.options-table {
  width:100%;
  min-width:700px;
  border-collapse:collapse;
  text-align:left;
  font-size:var(--size-body);line-height:var(--leading-table);
}
.options-table th {
  background:var(--surface-subtle);
  font-weight:600;
  font-size: var(--size-caption);
  color:var(--text-muted);
  white-space:nowrap;
}
.options-table td,.options-table th {
  padding:13px 12px;
  border-bottom:1px solid var(--line);
}
.options-table tr:hover td {
  background:var(--surface-subtle);
}
.options-table small {
  display:block;
  color:var(--text-subtle);
  font-size: var(--size-caption);
  margin-top:4px;
}
.options-status {
  padding:3px 8px;
  border-radius:4px;
  font-size: var(--size-caption);
  font-weight:500;
  white-space:nowrap;
}
.options-status.enabled {
  color:var(--color-success);
  background:var(--color-success-soft);
}
.options-status.disabled {
  color:var(--color-warning);
  background:var(--color-warning-soft);
}
.options-references {
  max-width:300px;
  color:var(--text-muted);
  line-height:1.7;
}
.options-actions {
  display:flex;
  gap:14px;
}
.options-actions button {
  padding:0;
  border:0;
  background:transparent;
  font:inherit;
  font-weight:500;
  color:var(--color-primary);
  cursor:pointer;
  white-space:nowrap;
}
.options-actions .options-danger {
  color:var(--color-danger);
}
.options-actions button:disabled {
  color:#b0b6c1;
  cursor:not-allowed;
}
.options-table .options-empty {
  text-align:center;
  color:var(--text-subtle);
  padding:48px;
}
.options-help {
  margin-top:14px;
  font-size: var(--size-caption);
  color:var(--text-muted);
  line-height:1.8;
}
.options-form {
  display:grid;
  gap:16px;
}
.options-form small {
  color:var(--text-subtle);
  font-size: var(--size-caption);
  font-weight:400;
  line-height:1.6;
}
.options-error {
  color:var(--color-danger);
  background:var(--color-danger-soft);
  border:1px solid var(--color-danger-border);
  padding:12px;
  border-radius:var(--radius-sm);
  font-size: var(--size-caption);
  line-height:1.8;
}
.options-error span {
  display:block;
}
.options-dialog-actions {
  display:flex;
  justify-content:flex-end;
  gap:10px;
  margin-top:8px;
}
@media(max-width:700px) {
  .options-results,.options-filters {
    padding:14px;
  }
  .options-filters label:first-child {
    min-width:100%;
  }
}
</style>
