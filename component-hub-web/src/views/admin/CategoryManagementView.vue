<script setup lang="ts">
import { isCancel } from 'axios'
import { computed, getCurrentInstance, onMounted, reactive, ref } from 'vue'
import { IconBox, IconChevronDown, IconChevronRight, IconFolder, IconFolderOpen, IconInfoCircle, IconPlus, IconSearch, IconTrash } from '@tabler/icons-vue'
import { ElMessage, ElMessageBox, ElOption, ElSelect, ElSkeleton, ElSwitch } from 'element-plus'
import { adminApi, type CategoryComponent, type CategoryItem } from '../../api/admin'
import { authApi, type DepartmentItem } from '../../api/auth'
import { useUserStore } from '../../stores/user'

const loadError = ref('')
let selection = 0
const instance = getCurrentInstance()
const user = useUserStore(); const loading = ref(false); const keyword = ref(''); const categories = ref<CategoryItem[]>([]); const selectedId = ref<number>(); const components = ref<CategoryComponent[]>([]); const departments = ref<DepartmentItem[]>([]); const creating = ref(false); const activeSection = ref<'info' | 'components'>('info'); const deleting = ref(false)
const isAdmin = computed(() => Boolean(user.profile?.roles.includes('ADMIN')))
const currentDepartmentName = computed(() => departments.value.find((item) => item.id === form.departmentId)?.name || user.profile?.departmentName || '—')
const selected = computed(() => categories.value.find((item) => item.id === selectedId.value))
const form = reactive({ name: '', code: '', componentType: 'BASE', departmentId: user.profile?.departmentId || 1, sortNo: 10, enabled: true, visible: true, iconName: 'folder', remark: '', versionLock: undefined as number | undefined })
const base = computed(() => categories.value.filter((item) => item.componentType === 'BASE')); const business = computed(() => categories.value.filter((item) => item.componentType === 'BUSINESS'))

async function load(selectFirst = false) {
  loading.value = true
  loadError.value = ''
  try {
    if (!departments.value.length) departments.value = await authApi.departments()
    categories.value = await adminApi.categories(keyword.value || undefined)
    if (!categories.value.length) resetDetail()
    else if (selectFirst || !categories.value.some(item => item.id === selectedId.value)) await select(categories.value[0])
  } catch { loadError.value = '分类加载失败，请重试' }
  finally { loading.value = false }
}

async function select(item: CategoryItem) {
  const request = ++selection
  creating.value = false
  selectedId.value = item.id
  Object.assign(form, item)
  components.value = []
  loadError.value = ''
  try {
    const records = await adminApi.categoryComponents(item.id)
    if (request === selection && selectedId.value === item.id) components.value = records
  } catch {
    if (request === selection && selectedId.value === item.id) loadError.value = '关联组件加载失败，请重试'
  }
}
function resetDetail() { selectedId.value = undefined; components.value = []; Object.assign(form, { name: '', code: '', componentType: 'BASE', departmentId: user.profile?.departmentId || 1, sortNo: 10, enabled: true, visible: true, iconName: 'folder', remark: '', versionLock: undefined }) }
function startCreate() { creating.value = true; activeSection.value = 'info'; resetDetail() }
async function save() {
  try {
    const payload = { ...form }
    const result = selectedId.value ? await adminApi.updateCategory(selectedId.value, payload) : await adminApi.createCategory(payload)
    ElMessage.success(selectedId.value ? '分类修改已保存' : '分类已创建'); await load(); await select(result)
  } catch (error: any) { if (!isCancel(error)) ElMessage.error(error.response?.data?.message || '保存失败') }
}
async function remove() {
  const item = selected.value
  if (!item || !selectedId.value) return
  if (item.componentCount > 0) {
    ElMessage.warning(`该分类下还有 ${item.componentCount} 个组件，请先转移或删除组件`)
    return
  }
  try {
    await ElMessageBox.confirm(`删除后该分类不会再出现在文档导航中，确认删除「${item.name}」？`, '删除分类', {
      type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消',
    })
  } catch { return }
  deleting.value = true
  try {
    await adminApi.deleteCategory(item.id)
    ElMessage.success('分类已删除')
    selectedId.value = undefined
    await load(true)
  } catch (error: any) {
    if (!isCancel(error)) ElMessage.error(error.response?.data?.message || '删除失败')
  } finally { deleting.value = false }
}
function createComponentInCategory() {
  void instance?.proxy?.$router?.push({
    path: '/admin/components/create',
    query: {
      componentType: form.componentType,
      ...(selectedId.value ? { categoryId: String(selectedId.value) } : {}),
    },
  })
}
onMounted(() => load(true))
</script>

<template>
  <div class="category-page admin-page">
    <header class="admin-page-head"><div><div class="breadcrumb"><span>后台管理</span> / <b>分类管理</b></div><h1>分类管理</h1><p>维护前台文档导航所需的分类名称、层级、排序和可见性。</p></div><button class="primary-button" @click="startCreate"><IconPlus :size="18" />新增分类</button></header>
    <div v-if="loadError" class="admin-error" role="alert">{{ loadError }} <button @click="load(true)">重试</button></div>
    <div class="category-layout">
      <aside class="category-tree editor-panel">
        <label class="category-search"><IconSearch :size="18" /><input v-model="keyword" placeholder="搜索分类名称" @keyup.enter="load()" /></label>
        <el-skeleton v-if="loading" :rows="4" animated />
        <p v-else-if="!categories.length && !loadError" class="doc-empty">暂无符合条件的分类</p>
        <section><h2><IconChevronDown :size="16" />基础组件</h2><button v-for="item in base" :key="item.id" :class="{ active: selectedId === item.id }" @click="select(item)"><IconFolderOpen v-if="selectedId === item.id" :size="18" /><IconFolder v-else :size="18" /><span>{{ item.name }}</span><b>{{ item.componentCount }}</b></button></section>
        <section><h2><IconChevronDown :size="16" />业务组件</h2><button v-for="item in business" :key="item.id" :class="{ active: selectedId === item.id }" @click="select(item)"><IconFolderOpen v-if="selectedId === item.id" :size="18" /><IconFolder v-else :size="18" /><span>{{ item.name }}</span><b>{{ item.componentCount }}</b></button></section>
      </aside>

      <section class="category-detail editor-panel">
        <aside class="category-section-nav" aria-label="分类详情导航">
          <div><strong>分类详情</strong><span>维护当前分类配置</span></div>
          <button :class="{ active: activeSection === 'info' }" type="button" @click="activeSection = 'info'"><IconInfoCircle :size="18" /><span>分类信息<small>名称、归属与状态</small></span></button>
          <button :class="{ active: activeSection === 'components' }" type="button" :disabled="creating" @click="activeSection = 'components'"><IconBox :size="18" /><span>分类下组件<small>查看关联组件资产</small></span><b>{{ components.length }}</b></button>
        </aside>

        <div class="category-section-content">
          <template v-if="activeSection === 'info'">
            <div class="category-section-head"><div><h2>分类信息</h2><p>维护分类名称、所属类型、排序和展示状态。</p></div><span v-if="!creating && selected" class="category-scope">本部门可见范围：{{ selected.departmentName }}</span></div>
            <div class="category-form">
              <label>分类名称<input v-model="form.name" /></label><label>分类编码<input v-model="form.code" /></label>
              <label>上级分类<el-select v-model="form.componentType"><el-option label="基础组件" value="BASE" /><el-option label="业务组件" value="BUSINESS" /></el-select></label><label>排序值<input v-model.number="form.sortNo" type="number" /></label>
              <label v-if="isAdmin">所属部门<el-select v-model="form.departmentId"><el-option v-for="item in departments" :key="item.id" :label="item.name" :value="item.id" /></el-select></label>
              <label v-else>所属部门<div class="readonly-field">{{ currentDepartmentName }}<small>维护者只能管理本部门分类</small></div></label>
              <label>状态<div class="switch-field"><el-switch v-model="form.enabled" /><span>{{ form.enabled ? '已启用' : '已停用' }}</span></div></label><label>前台展示<div class="switch-field"><el-switch v-model="form.visible" /><span>{{ form.visible ? '展示' : '隐藏' }}</span></div></label>
              <label class="wide">备注<textarea v-model="form.remark" rows="4" placeholder="补充分类用途和维护说明" /></label>
            </div>
            <div class="category-actions">
              <button class="danger-button" :disabled="creating || !selectedId || deleting || (selected?.componentCount || 0) > 0" :title="!creating && selected && selected.componentCount > 0 ? `该分类下还有 ${selected.componentCount} 个组件` : '删除分类'" @click="remove"><IconTrash :size="16" />删除分类</button>
              <span class="category-actions-gap" />
              <button class="secondary-button" @click="selectedId ? select(categories.find(i=>i.id===selectedId)!) : startCreate()">取消</button><button class="primary-button" @click="save">{{ creating ? '创建分类' : '保存修改' }}</button>
            </div>
          </template>

          <div v-else class="category-components">
            <div class="panel-title"><div><h2>分类下组件</h2><p>当前分类关联的组件资产</p></div><button type="button" class="secondary-button" @click="createComponentInCategory"><IconPlus :size="17" />添加组件</button></div>
            <div class="component-list"><button v-for="item in components" :key="item.id" @click="$router.push(`/admin/components/${item.id}/edit`)"><strong>{{ item.name }}</strong><span>{{ item.versionNo || '—' }}</span><i :class="item.status.toLowerCase()">{{ item.status === 'PUBLISHED' ? '已发布' : '草稿' }}</i><IconChevronRight :size="17" /></button><p v-if="!components.length">当前分类暂无组件</p></div>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>
