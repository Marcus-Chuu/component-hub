<script setup lang="ts">
import { isCancel } from 'axios'
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { replaceDocumentSections } from '../../utils/componentDocument'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import {
  IconAdjustments,
  IconArrowDown,
  IconArrowUp,
  IconBolt,
  IconCheck,
  IconChevronDown,
  IconChevronUp,
  IconCode,
  IconCopy,
  IconEye,
  IconFileCode,
  IconLayoutGrid,
  IconPackages,
  IconPalette,
  IconPhoto,
  IconPlus,
  IconTrash,
  IconUpload,
} from '@tabler/icons-vue'
import { ElDialog, ElMessage, ElMessageBox, ElOption, ElSelect, ElSwitch } from 'element-plus'
import ExampleStaticPreview from '../../components/ExampleStaticPreview.vue'
import { adminApi, type AdminSystemItem, type CategoryItem, type ComponentDraft } from '../../api/admin'
import { authApi, type DepartmentItem } from '../../api/auth'
import { useComponentDraftStore } from '../../stores/componentDraft'
import { useUserStore } from '../../stores/user'
import { matchCategoryId } from '../../utils/categoryMatch'
import { copyText } from '../../utils/clipboard'

const route = useRoute(); const router = useRouter(); const user = useUserStore(); const draftStore = useComponentDraftStore()
const saving = ref(false); const saved = ref(true); const componentId = ref<number | null>(null); const status = ref('DRAFT')
const removing = ref(false)
const loading = ref(true)
const optionsLoading = ref(false)
const loadError = ref('')
const optionErrors = reactive({ systems: '', categories: '', departments: '' })
const categoryDialogOpen = ref(false)
const creatingCategory = ref(false)
const categoryError = ref('')
const categoryForm = reactive({ name: '', code: '', departmentId: undefined as number | undefined, componentType: 'BASE' })
const systems = ref<AdminSystemItem[]>([]); const categories = ref<CategoryItem[]>([]); const departments = ref<DepartmentItem[]>([])
const images = ref<Array<{ id: number; originalName: string; url: string }>>([])
const activeApiSection = ref<'attributes' | 'events' | 'slots' | 'methods' | 'cssVariables' | 'dependencies'>('attributes')

const form = reactive<ComponentDraft>({
  basicInfo: { name: '', code: '', componentType: 'BASE', categoryId: undefined, systemId: draftStore.aiSystemId, departmentId: user.profile?.departmentId, maintainerName: user.profile?.name || '', versionNo: '', tags: [], summary: '', usageGuide: '', accessibilityGuide: '', compatibilityGuide: '' },
  props: [], events: [], slots: [], methods: [], cssVariables: [], dependencies: [],
  examples: [{ title: '基础用法', framework: 'Vue', description: '', sourceCode: '<template>\n  <div></div>\n</template>', sortNo: 1 }], imageIds: [], versionLock: undefined, preview: undefined,
})
const tagsText = computed({ get: () => form.basicInfo.tags.join('，'), set: (value: string) => { form.basicInfo.tags = value.split(/[,，]/).map((item) => item.trim()).filter(Boolean); markDirty() } })
const completion = computed(() => { const fields = [form.basicInfo.name, form.basicInfo.code, form.basicInfo.categoryId, form.basicInfo.systemId, form.basicInfo.departmentId, form.basicInfo.versionNo, form.basicInfo.maintainerName, form.basicInfo.summary, form.basicInfo.usageGuide]; return Math.round(fields.filter(Boolean).length / fields.length * 100) })
const availableCategories = computed(() => categories.value.filter((item) => item.componentType === form.basicInfo.componentType && item.departmentId === form.basicInfo.departmentId && item.enabled))
const availableSystems = computed(() => systems.value.filter((item) => item.departmentId === form.basicInfo.departmentId))
const categoryHint = computed(() => {
  if (optionErrors.categories) return optionErrors.categories
  if (!form.basicInfo.departmentId) return '请先选择所属部门，再选择组件分类。'
  if (!availableCategories.value.length) return `当前部门暂无启用的${form.basicInfo.componentType === 'BASE' ? '基础' : '业务'}组件分类，可直接新增分类后发布。`
  return ''
})
const categoryDepartmentName = computed(() => departments.value.find(item => item.id === categoryForm.departmentId)?.name || '')

function errorMessage(error: unknown, fallback: string) {
  return (error as { response?: { data?: { message?: string } }; message?: string })?.response?.data?.message
    || (error as Error)?.message || fallback
}

function reconcileCategory() {
  if (!optionErrors.categories && form.basicInfo.categoryId && !availableCategories.value.some(item => item.id === form.basicInfo.categoryId)) {
    form.basicInfo.categoryId = undefined
    markDirty()
  }
}

async function loadOptions() {
  if (optionsLoading.value) return
  optionsLoading.value = true
  async function fetchOption<T>(key: keyof typeof optionErrors, request: () => Promise<T>, assign: (data: T) => void, fallback: string) {
    optionErrors[key] = ''
    try { assign(await request()) }
    catch (error) { optionErrors[key] = errorMessage(error, fallback) }
  }
  try {
    await Promise.all([
      fetchOption('systems', () => adminApi.systems(), data => {
        if (!Array.isArray(data?.items)) throw new Error('所属系统返回数据异常，请重新加载')
        systems.value = data.items
      }, '所属系统加载失败，请重试'),
      fetchOption('categories', () => adminApi.categories(), data => {
        if (!Array.isArray(data)) throw new Error('组件分类返回数据异常，请重新加载')
        categories.value = data
      }, '组件分类加载失败，请重试'),
      fetchOption('departments', () => authApi.departments(), data => {
        if (!Array.isArray(data)) throw new Error('所属部门返回数据异常，请重新加载')
        departments.value = data
      }, '所属部门加载失败，请重试'),
    ])
    if (!route.params.id && form.basicInfo.systemId) {
      const system = systems.value.find(item => item.id === form.basicInfo.systemId)
      if (system && system.departmentId !== form.basicInfo.departmentId) {
        form.basicInfo.departmentId = system.departmentId
        markDirty()
      }
    }
    reconcileCategory()
  } finally { optionsLoading.value = false }
}

function openCategoryDialog() {
  if (!form.basicInfo.departmentId) { ElMessage.warning('请先选择所属部门'); return }
  Object.assign(categoryForm, { name: '', code: '', departmentId: form.basicInfo.departmentId, componentType: form.basicInfo.componentType })
  categoryError.value = ''; categoryDialogOpen.value = true
}

async function createCategory() {
  if (creatingCategory.value) return
  categoryError.value = ''
  if (!categoryForm.name.trim() || !categoryForm.code.trim()) { categoryError.value = '请填写分类名称和分类编码'; return }
  if (!categoryForm.departmentId) { categoryError.value = '请先选择所属部门'; return }
  creatingCategory.value = true
  try {
    const item = await adminApi.createCategory({ name: categoryForm.name.trim(), code: categoryForm.code.trim(),
      componentType: categoryForm.componentType, departmentId: categoryForm.departmentId,
      sortNo: 10, enabled: true, visible: true, iconName: 'folder', remark: '' })
    categories.value = [...categories.value.filter(existing => existing.id !== item.id), item]
    if (item.departmentId === form.basicInfo.departmentId && item.componentType === form.basicInfo.componentType) {
      form.basicInfo.categoryId = item.id
      markDirty()
    }
    categoryDialogOpen.value = false
    ElMessage.success('分类已创建并选中')
  } catch (error) {
    categoryError.value = errorMessage(error, '分类创建失败，请重试')
  } finally { creatingCategory.value = false }
}
function changeDepartment() {
  form.basicInfo.categoryId = undefined
  if (!availableSystems.value.some(item => item.id === form.basicInfo.systemId)) form.basicInfo.systemId = undefined
  markDirty()
}

function markDirty() { saved.value = false }
function addProp() { form.props.push({ name: '', description: '', dataType: 'string', defaultValue: '', required: false, optionalValues: '', versionNo: '1.0.0', sortNo: form.props.length + 1 }); markDirty() }
function addEvent() { form.events.push({ name: '', description: '', callbackParams: '', triggerTiming: '', returnType: 'void', versionNo: '1.0.0', sortNo: form.events.length + 1 }); markDirty() }
function addSlot() { form.slots.push({ name: 'default', description: '', slotProps: '', fallbackContent: '', versionNo: '1.0.0', sortNo: form.slots.length + 1 }); markDirty() }
function addMethod() { form.methods.push({ name: '', description: '', methodParams: '', returnType: 'void', asyncMethod: false, versionNo: '1.0.0', sortNo: form.methods.length + 1 }); markDirty() }
function addCssVariable() { form.cssVariables.push({ name: '--component-', description: '', defaultValue: '', scopeName: ':root', versionNo: '1.0.0', sortNo: form.cssVariables.length + 1 }); markDirty() }
function addDependency() { form.dependencies.push({ packageName: '', versionRange: '', dependencyType: 'RUNTIME', required: true, description: '', sortNo: form.dependencies.length + 1 }); markDirty() }
function addExample() {
  form.examples.push({
    title: `示例 ${form.examples.length + 1}`,
    framework: 'Vue',
    description: '',
    sourceCode: '<template>\n  <div></div>\n</template>',
    sortNo: form.examples.length + 1,
  })
  markDirty()
}
function removeRow<T>(list: T[], index: number) { list.splice(index, 1); markDirty() }

const collapsedExamples = ref<Record<number, boolean>>({})
const exampleMode = ref<Record<number, 'code' | 'preview'>>({})
const copiedExampleIdx = ref<number | null>(null)
const gutterRefs = ref<Record<number, HTMLElement | null>>({})

function setGutterRef(index: number, el: unknown) {
  gutterRefs.value[index] = el instanceof HTMLElement ? el : null
}

function syncScroll(index: number, event: Event) {
  const target = event.target as HTMLTextAreaElement
  const gutter = gutterRefs.value[index]
  if (gutter) gutter.scrollTop = target.scrollTop
}

function exampleLineCount(source: string) {
  if (!source) return 1
  return source.split('\n').length
}

function moveExample(index: number, delta: -1 | 1) {
  const targetIndex = index + delta
  if (targetIndex < 0 || targetIndex >= form.examples.length) return
  const list = [...form.examples]
  const [moved] = list.splice(index, 1)
  if (!moved) return
  list.splice(targetIndex, 0, moved)
  list.forEach((item, idx) => { item.sortNo = idx + 1 })
  form.examples = list
  markDirty()
}

function removeExample(index: number) {
  form.examples.splice(index, 1)
  form.examples.forEach((item, idx) => { item.sortNo = idx + 1 })
  delete collapsedExamples.value[index]
  delete exampleMode.value[index]
  markDirty()
}

function toggleExampleCollapse(index: number) {
  collapsedExamples.value[index] = !collapsedExamples.value[index]
}

function toggleExampleMode(index: number) {
  exampleMode.value[index] = exampleMode.value[index] === 'preview' ? 'code' : 'preview'
}

function insertExampleTemplate(index: number) {
  const item = form.examples[index]
  if (!item) return
  const codeName = form.basicInfo.code.trim() || 'HubComponent'
  const template = item.framework === 'React'
    ? `import React from 'react'\nimport { ${codeName} } from '@/components'\n\nexport default function Demo() {\n  return <${codeName} />\n}`
    : `<template>\n  <${codeName} />\n</template>\n\n<script setup lang="ts">\n// 可在此补充交互状态与事件处理\n<` + '/script>'
  item.sourceCode = template
  markDirty()
  ElMessage.success(`已填入 ${item.framework} 示例模板`)
}

async function copyExampleCode(source: string, index: number) {
  if (await copyText(source)) {
    copiedExampleIdx.value = index
    ElMessage.success('示例代码已复制')
    setTimeout(() => {
      if (copiedExampleIdx.value === index) copiedExampleIdx.value = null
    }, 1800)
  } else {
    ElMessage.warning('复制失败，请手动选择代码')
  }
}

function onCodeKeydown(index: number, event: KeyboardEvent) {
  if (event.key !== 'Tab') return
  event.preventDefault()
  const textarea = event.target as HTMLTextAreaElement
  const start = textarea.selectionStart
  const end = textarea.selectionEnd
  const value = textarea.value
  const item = form.examples[index]
  if (!item) return
  if (event.shiftKey) {
    const lineStart = value.lastIndexOf('\n', start - 1) + 1
    if (value.slice(lineStart, lineStart + 2) === '  ') {
      item.sourceCode = value.slice(0, lineStart) + value.slice(lineStart + 2)
      markDirty()
      requestAnimationFrame(() => {
        textarea.selectionStart = Math.max(lineStart, start - 2)
        textarea.selectionEnd = Math.max(lineStart, end - 2)
      })
    }
    return
  }
  item.sourceCode = `${value.slice(0, start)}  ${value.slice(end)}`
  markDirty()
  requestAnimationFrame(() => {
    textarea.selectionStart = textarea.selectionEnd = start + 2
  })
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    // 所属系统只列登录人有权限维护的范围：管理员拿到全部，维护者只拿到本部门系统
    await loadOptions()
    const id = Number(route.params.id)
    if (id) {
      const detail = await adminApi.component(id); componentId.value = id; status.value = detail.status
      Object.assign(form.basicInfo, detail.basicInfo)
      replaceDocumentSections(form, detail)
      form.imageIds = detail.images.map(item => item.id)
      form.versionLock = detail.versionLock
      form.preview = detail.preview
      images.value = detail.images
    } else if (draftStore.aiDraft) {
      const ai = draftStore.aiDraft
      Object.assign(form.basicInfo, {
        name: ai.name, code: ai.code, componentType: ai.componentType, summary: ai.summary,
        usageGuide: ai.usageGuide, accessibilityGuide: ai.accessibilityGuide || '',
        compatibilityGuide: ai.compatibilityGuide || '', tags: ai.tags,
      })
      replaceDocumentSections(form, ai)
      form.preview = ai.preview
      saved.value = false
      draftStore.clearAiDraft()
      // AI 从可选分类里给出的 categoryName 直接带成表单分类，匹配不到就留空由维护者选择
      const system = systems.value.find(item => item.id === form.basicInfo.systemId)
      if (system) form.basicInfo.departmentId = system.departmentId
      if (!['BASE', 'BUSINESS'].includes(form.basicInfo.componentType)) form.basicInfo.componentType = 'BASE'
      form.basicInfo.categoryId = matchCategoryId(categories.value, form.basicInfo.componentType, form.basicInfo.departmentId, ai.categoryName)
    } else {
      const queryType = typeof route.query?.componentType === 'string' ? route.query.componentType : ''
      if (queryType === 'BASE' || queryType === 'BUSINESS') form.basicInfo.componentType = queryType
      const queryCatId = Number(route.query?.categoryId)
      if (Number.isSafeInteger(queryCatId) && queryCatId > 0) {
        const matched = categories.value.find((item) => item.id === queryCatId)
        if (matched) {
          form.basicInfo.departmentId = matched.departmentId
          form.basicInfo.componentType = matched.componentType
          form.basicInfo.categoryId = matched.id
        }
      }
    }
    if (!['BASE', 'BUSINESS'].includes(form.basicInfo.componentType)) form.basicInfo.componentType = 'BASE'
    reconcileCategory()
  } catch (error) {
    loadError.value = errorMessage(error, '组件信息加载失败，请重试')
  } finally { loading.value = false }
}

async function save(showMessage = true) {
  saving.value = true
  try {
    const result = componentId.value ? await adminApi.updateComponent(componentId.value, form) : await adminApi.createComponent(form)
    componentId.value = result.id; form.versionLock = result.versionLock; status.value = result.status; saved.value = true
    if (!route.params.id) await router.replace(`/admin/components/${result.id}/edit`)
    if (showMessage) ElMessage.success('草稿已保存')
    return result
  } catch (error: any) { if (!isCancel(error)) ElMessage.error(error.response?.data?.message || '保存失败'); return undefined }
  finally { saving.value = false }
}
/** 只有保存成功才可预览或发布，避免保存失败后使用旧数据。 */
async function ensureSaved() {
  if (saved.value && componentId.value) return true
  return Boolean(await save(false))
}

async function preview() {
  if (await ensureSaved()) await router.push(`/admin/components/${componentId.value}/preview`)
}

async function publish() {
  if (loading.value || optionsLoading.value || saving.value || loadError.value) return
  if (Object.values(optionErrors).some(Boolean)) { ElMessage.warning('基础选项加载失败，请重新加载后发布'); return }
  reconcileCategory()
  const required: Array<[unknown, string]> = [
    [form.basicInfo.categoryId, '请先选择组件分类'],
    [form.basicInfo.systemId, '请先选择所属系统'],
    [form.basicInfo.departmentId, '请先选择所属部门'],
    [form.basicInfo.versionNo?.trim(), '请先填写版本号'],
    [form.basicInfo.maintainerName?.trim(), '请先填写维护人'],
  ]
  const missing = required.find(([value]) => !value)
  if (missing) { ElMessage.warning(missing[1]); return }
  if (!(await ensureSaved())) return
  try {
    const result = await adminApi.publishComponent(componentId.value!, form.versionLock!)
    form.versionLock = result.versionLock; status.value = result.status; saved.value = true
    ElMessage.success('组件已发布，即将打开组件文档')
    await new Promise((resolve) => setTimeout(resolve, 500))
    await router.push({ name: 'components', params: { code: result.code } })
  } catch (error: any) { if (!isCancel(error)) ElMessage.error(error.response?.data?.message || '发布失败') }
}
/** 删除组件：逻辑删除，前台与列表都不再展示；已删除的组件编码可以重新解析生成 */
async function removeComponent() {
  if (!componentId.value) return
  const label = form.basicInfo.name || form.basicInfo.code || '该组件'
  try {
    await ElMessageBox.confirm(
      `删除后「${label}」将不再出现在组件文档与后台列表中，同名组件可以重新解析生成。确定删除吗？`,
      '删除组件',
      { type: 'warning', confirmButtonText: '确定删除', cancelButtonText: '取消', confirmButtonClass: 'el-button--danger' },
    )
  } catch {
    return
  }
  removing.value = true
  try {
    await adminApi.deleteComponent(componentId.value)
    saved.value = true
    ElMessage.success('组件已删除')
    await router.push(status.value === 'PUBLISHED' ? { name: 'components' } : { path: '/admin/auto-scan' })
  } catch (error: any) {
    if (!isCancel(error)) ElMessage.error(error.response?.data?.message || '删除失败')
  } finally {
    removing.value = false
  }
}
async function upload(event: Event) { const input = event.target as HTMLInputElement; const files = Array.from(input.files || []).slice(0, Math.max(0, 6 - images.value.length)); for (const file of files) { const item = await adminApi.uploadImage(file); images.value.push(item); form.imageIds.push(item.id) }; markDirty(); input.value = '' }
function onBeforeUnload(event: BeforeUnloadEvent) { if (!saved.value) event.preventDefault() }
onBeforeRouteLeave(() => !user.authenticated || saved.value || window.confirm('当前修改尚未保存，确定离开吗？'))
onMounted(async () => { window.addEventListener('beforeunload', onBeforeUnload); await load() })
onBeforeUnmount(() => window.removeEventListener('beforeunload', onBeforeUnload))
</script>

<template>
  <div class="editor-page admin-page" @input="markDirty" @change="markDirty">
    <header class="admin-page-head editor-head"><div><div class="breadcrumb"><RouterLink to="/admin/components">组件管理</RouterLink> / <b>{{ componentId ? '编辑组件' : '组件录入' }}</b></div><h1>{{ componentId ? '编辑组件' : '组件录入' }}</h1><p>集中维护组件说明、API、主题变量、接入依赖与示例代码，发布后同步到前台文档。</p></div><div class="completion"><strong>{{ completion }}%</strong><span>文档完整度</span></div></header>
    <div v-if="loadError" class="editor-feedback editor-feedback-error" role="alert">{{ loadError }} <button type="button" :disabled="loading" @click="load">重新加载组件</button></div>
    <div v-if="Object.values(optionErrors).some(Boolean)" class="editor-feedback editor-feedback-error" role="alert"><p v-for="(message, key) in optionErrors" v-show="message" :key="key">{{ message }}</p><button type="button" :disabled="optionsLoading" @click="loadOptions">重新加载选项</button></div>

    <section class="editor-panel">
      <div class="panel-title"><div><h2>基础信息</h2><p>标有 <i class="required-mark">*</i> 的字段为发布必填；保存草稿至少填写组件名称和英文名。</p></div><span class="status-chip">{{ status === 'PUBLISHED' ? '已发布' : '草稿' }}</span></div>
      <div class="editor-form-grid">
        <label><span class="field-label">组件名称<i class="required-mark">*</i></span><input v-model="form.basicInfo.name" placeholder="例如：Button 按钮" /></label>
        <label><span class="field-label">组件英文名<i class="required-mark">*</i></span><input v-model="form.basicInfo.code" placeholder="例如：Button" /></label>
        <label><span class="field-label">组件类型<i class="required-mark">*</i></span><el-select v-model="form.basicInfo.componentType" @change="form.basicInfo.categoryId = undefined; markDirty()"><el-option label="基础组件" value="BASE" /><el-option label="业务组件" value="BUSINESS" /></el-select></label>
        <label><span class="field-label">组件分类<i class="required-mark">*</i></span><el-select v-model="form.basicInfo.categoryId" :loading="optionsLoading" :disabled="optionsLoading || !form.basicInfo.departmentId || !!optionErrors.categories" placeholder="请选择分类" :no-data-text="categoryHint" @change="markDirty"><el-option v-for="item in availableCategories" :key="item.id" :label="item.name" :value="item.id" /></el-select><span v-if="!optionsLoading && categoryHint" class="category-hint" role="status">{{ categoryHint }}</span><span class="category-option-actions"><button type="button" :disabled="optionsLoading || creatingCategory" @click="loadOptions">刷新选项</button><button type="button" :disabled="loading || optionsLoading || creatingCategory || !form.basicInfo.departmentId || !!optionErrors.departments || !!optionErrors.categories" @click="openCategoryDialog">新增分类</button></span></label>
        <div class="status-field"><span class="field-label">发布状态</span><div class="status-readonly"><span class="status-pill" :class="status === 'PUBLISHED' ? 'published' : 'draft'"><i />{{ status === 'PUBLISHED' ? '已发布' : '草稿' }}</span><small>通过底部「发布组件」统一发布</small></div></div>
        <label><span class="field-label">版本号<i class="required-mark">*</i></span><input v-model="form.basicInfo.versionNo" placeholder="例如：v1.0.0" /></label>
        <label><span class="field-label">所属部门<i class="required-mark">*</i></span><el-select v-model="form.basicInfo.departmentId" :disabled="!user.profile?.roles.includes('ADMIN')" @change="changeDepartment"><el-option v-for="item in departments" :key="item.id" :label="item.name" :value="item.id" /></el-select></label>
        <label><span class="field-label">所属系统<i class="required-mark">*</i></span><el-select v-model="form.basicInfo.systemId" placeholder="请选择系统" @change="markDirty"><el-option v-for="item in availableSystems" :key="item.id" :label="item.name" :value="item.id" /></el-select></label>
        <label><span class="field-label">维护人<i class="required-mark">*</i></span><input v-model="form.basicInfo.maintainerName" :disabled="!user.profile?.roles.includes('ADMIN')" placeholder="请输入维护人" /></label>
        <label>关键词 / 标签<input v-model="tagsText" placeholder="操作，触发，提交" /></label>
        <label class="documentation-field">组件简介<textarea v-model="form.basicInfo.summary" rows="3" placeholder="说明组件解决的问题、适用场景和核心能力" /></label>
        <label class="documentation-field">使用说明<textarea v-model="form.basicInfo.usageGuide" rows="3" placeholder="支持 Markdown：可用 1.、2.、3. 分行说明安装、引入和使用步骤" /></label>
        <label class="documentation-field">无障碍说明<textarea v-model="form.basicInfo.accessibilityGuide" rows="3" placeholder="支持 Markdown：分条说明键盘操作、焦点管理、ARIA 属性和读屏行为" /></label>
        <label class="documentation-field">兼容性说明<textarea v-model="form.basicInfo.compatibilityGuide" rows="3" placeholder="支持 Markdown：分条说明浏览器、框架版本、SSR 和移动端兼容范围" /></label>
        <label class="resource-field">资源上传<div class="resource-grid"><label class="upload-box"><IconUpload :size="23" /><b>上传封面图</b><span>支持 jpg / png，单张不超过 5 MB</span><input type="file" accept="image/png,image/jpeg,image/webp,image/gif" @change="upload" /></label><label class="upload-box"><IconPhoto :size="23" /><b>上传组件截图</b><span>最多 6 张，用于文档展示</span><input type="file" multiple accept="image/png,image/jpeg,image/webp,image/gif" @change="upload" /></label></div><div v-if="images.length" class="image-list"><span v-for="item in images" :key="item.id">{{ item.originalName }}</span></div></label>
      </div>
    </section>

    <section class="editor-panel api-workspace">
      <aside class="api-section-nav" aria-label="组件 API 文档类型">
        <div><strong>API 文档</strong><span>结构化维护组件能力</span></div>
        <button type="button" :class="{ active: activeApiSection === 'attributes' }" @click="activeApiSection = 'attributes'"><IconAdjustments class="api-section-icon" :size="18" /><span>Attributes<small>属性参数</small></span><b>{{ form.props.length }}</b></button>
        <button type="button" :class="{ active: activeApiSection === 'events' }" @click="activeApiSection = 'events'"><IconBolt class="api-section-icon" :size="18" /><span>Events<small>交互事件</small></span><b>{{ form.events.length }}</b></button>
        <button type="button" :class="{ active: activeApiSection === 'slots' }" @click="activeApiSection = 'slots'"><IconLayoutGrid class="api-section-icon" :size="18" /><span>Slots<small>内容插槽</small></span><b>{{ form.slots.length }}</b></button>
        <button type="button" :class="{ active: activeApiSection === 'methods' }" @click="activeApiSection = 'methods'"><IconCode class="api-section-icon" :size="18" /><span>Methods<small>暴露方法</small></span><b>{{ form.methods.length }}</b></button>
        <button type="button" :class="{ active: activeApiSection === 'cssVariables' }" @click="activeApiSection = 'cssVariables'"><IconPalette class="api-section-icon" :size="18" /><span>CSS Variables<small>主题变量</small></span><b>{{ form.cssVariables.length }}</b></button>
        <button type="button" :class="{ active: activeApiSection === 'dependencies' }" @click="activeApiSection = 'dependencies'"><IconPackages class="api-section-icon" :size="18" /><span>Dependencies<small>接入依赖</small></span><b>{{ form.dependencies.length }}</b></button>
      </aside>

      <div class="api-workspace-content">
        <template v-if="activeApiSection === 'attributes'">
          <div class="panel-title"><div><h2>Attributes 属性参数 <small>定义组件接收的外部参数、类型、默认值和可选范围。</small></h2></div><button class="primary-button small-action" type="button" @click="addProp"><IconPlus :size="16" />新增 Attribute</button></div>
          <div class="edit-table props-table"><div class="edit-row header"><span>属性名</span><span>说明</span><span>类型</span><span>默认值</span><span>必填</span><span>可选值</span><span>版本</span><span>排序</span><span>操作</span></div><div v-for="(item,index) in form.props" :key="index" class="edit-row"><input v-model="item.name" /><input v-model="item.description" /><input v-model="item.dataType" /><input v-model="item.defaultValue" /><el-switch v-model="item.required" @change="markDirty" /><input v-model="item.optionalValues" /><input v-model="item.versionNo" /><input v-model.number="item.sortNo" type="number" /><button class="danger-link" @click="removeRow(form.props,index)">删除</button></div><div v-if="!form.props.length" class="edit-empty">暂无属性，点击“新增 Attribute”开始维护</div></div>
        </template>

        <template v-else-if="activeApiSection === 'events'">
          <div class="panel-title"><div><h2>Events 交互事件 <small>定义组件向外触发的事件、参数、时机和返回值。</small></h2></div><button class="primary-button small-action" type="button" @click="addEvent"><IconPlus :size="16" />新增 Event</button></div>
          <div class="edit-table events-table"><div class="edit-row header"><span>事件名</span><span>说明</span><span>回调参数</span><span>触发时机</span><span>返回值</span><span>版本</span><span>排序</span><span>操作</span></div><div v-for="(item,index) in form.events" :key="index" class="edit-row"><input v-model="item.name" /><input v-model="item.description" /><input v-model="item.callbackParams" /><input v-model="item.triggerTiming" /><input v-model="item.returnType" /><input v-model="item.versionNo" /><input v-model.number="item.sortNo" type="number" /><button class="danger-link" @click="removeRow(form.events,index)">删除</button></div><div v-if="!form.events.length" class="edit-empty">暂无事件，点击“新增 Event”开始维护</div></div>
        </template>

        <template v-else-if="activeApiSection === 'slots'">
          <div class="panel-title"><div><h2>Slots 内容插槽 <small>说明插槽用途、作用域参数和无内容时的回退展示。</small></h2></div><button class="primary-button small-action" type="button" @click="addSlot"><IconPlus :size="16" />新增 Slot</button></div>
          <div class="edit-table slots-table"><div class="edit-row header"><span>插槽名</span><span>说明</span><span>作用域参数</span><span>回退内容</span><span>版本</span><span>排序</span><span>操作</span></div><div v-for="(item,index) in form.slots" :key="index" class="edit-row"><input v-model="item.name" /><input v-model="item.description" /><input v-model="item.slotProps" placeholder="如 { row, index }" /><input v-model="item.fallbackContent" /><input v-model="item.versionNo" /><input v-model.number="item.sortNo" type="number" /><button class="danger-link" @click="removeRow(form.slots,index)">删除</button></div><div v-if="!form.slots.length" class="edit-empty">暂无插槽，点击“新增 Slot”开始维护</div></div>
        </template>

        <template v-else-if="activeApiSection === 'methods'">
          <div class="panel-title"><div><h2>Methods 暴露方法 <small>记录可由父级或实例调用的方法签名与异步行为。</small></h2></div><button class="primary-button small-action" type="button" @click="addMethod"><IconPlus :size="16" />新增 Method</button></div>
          <div class="edit-table methods-table"><div class="edit-row header"><span>方法名</span><span>说明</span><span>参数签名</span><span>返回类型</span><span>异步</span><span>版本</span><span>排序</span><span>操作</span></div><div v-for="(item,index) in form.methods" :key="index" class="edit-row"><input v-model="item.name" /><input v-model="item.description" /><input v-model="item.methodParams" placeholder="如 options?: OpenOptions" /><input v-model="item.returnType" /><el-switch v-model="item.asyncMethod" @change="markDirty" /><input v-model="item.versionNo" /><input v-model.number="item.sortNo" type="number" /><button class="danger-link" @click="removeRow(form.methods,index)">删除</button></div><div v-if="!form.methods.length" class="edit-empty">暂无暴露方法，点击“新增 Method”开始维护</div></div>
        </template>

        <template v-else-if="activeApiSection === 'cssVariables'">
          <div class="panel-title"><div><h2>CSS Variables 主题变量 <small>记录业务可覆盖的样式变量，避免依赖内部类名。</small></h2></div><button class="primary-button small-action" type="button" @click="addCssVariable"><IconPlus :size="16" />新增变量</button></div>
          <div class="edit-table css-vars-table"><div class="edit-row header"><span>变量名</span><span>说明</span><span>默认值</span><span>作用域</span><span>版本</span><span>排序</span><span>操作</span></div><div v-for="(item,index) in form.cssVariables" :key="index" class="edit-row"><input v-model="item.name" /><input v-model="item.description" /><input v-model="item.defaultValue" /><input v-model="item.scopeName" placeholder=":root / 组件根节点" /><input v-model="item.versionNo" /><input v-model.number="item.sortNo" type="number" /><button class="danger-link" @click="removeRow(form.cssVariables,index)">删除</button></div><div v-if="!form.cssVariables.length" class="edit-empty">暂无主题变量，点击“新增变量”开始维护</div></div>
        </template>

        <template v-else>
          <div class="panel-title"><div><h2>Dependencies 接入依赖 <small>明确安装包、版本范围和依赖类型，降低集成失败风险。</small></h2></div><button class="primary-button small-action" type="button" @click="addDependency"><IconPlus :size="16" />新增依赖</button></div>
          <div class="edit-table dependencies-table"><div class="edit-row header"><span>包名 / 资源</span><span>版本范围</span><span>依赖类型</span><span>必需</span><span>用途说明</span><span>排序</span><span>操作</span></div><div v-for="(item,index) in form.dependencies" :key="index" class="edit-row"><input v-model="item.packageName" placeholder="如 element-plus" /><input v-model="item.versionRange" placeholder="如 ^2.10.0" /><select v-model="item.dependencyType"><option value="RUNTIME">运行依赖</option><option value="PEER">同级依赖</option><option value="STYLE">样式资源</option></select><el-switch v-model="item.required" @change="markDirty" /><input v-model="item.description" /><input v-model.number="item.sortNo" type="number" /><button class="danger-link" @click="removeRow(form.dependencies,index)">删除</button></div><div v-if="!form.dependencies.length" class="edit-empty">暂无接入依赖；零依赖组件可以保持为空</div></div>
        </template>
      </div>
    </section>

    <section class="editor-panel code-editor-panel">
      <div class="panel-title">
        <div>
          <h2>示例代码 / 文档片段</h2>
          <p>提供可直接复用的示例，支持 Vue、React 等框架；Vue 示例可切换查看即时渲染效果。</p>
        </div>
        <button class="secondary-button small-action" type="button" @click="addExample">
          <IconPlus :size="15" />新增示例
        </button>
      </div>

      <div v-if="!form.examples.length" class="example-empty-state">
        <IconFileCode :size="26" />
        <p>暂未添加示例代码，点击下方按钮添加典型用法示例。</p>
        <button class="secondary-button small-action" type="button" @click="addExample">
          <IconPlus :size="15" />新增第一个示例
        </button>
      </div>

      <article v-for="(item, index) in form.examples" :key="index" class="example-editor">
        <header class="example-editor-head">
          <div class="example-editor-title">
            <span class="example-index-badge">示例 {{ String(index + 1).padStart(2, '0') }}</span>
            <strong>{{ item.title || '未命名示例' }}</strong>
            <span class="example-framework-pill">{{ item.framework || 'Vue' }}</span>
            <small>{{ exampleLineCount(item.sourceCode) }} 行</small>
          </div>
          <div class="example-editor-actions">
            <button
              v-if="item.framework === 'Vue'"
              type="button"
              class="example-action-btn"
              :class="{ active: exampleMode[index] === 'preview' }"
              @click="toggleExampleMode(index)"
            >
              <IconCode v-if="exampleMode[index] === 'preview'" :size="14" />
              <IconEye v-else :size="14" />
              {{ exampleMode[index] === 'preview' ? '返回源码' : '效果预览' }}
            </button>
            <button
              type="button"
              class="example-icon-btn"
              title="上移"
              aria-label="上移示例"
              :disabled="index === 0"
              @click="moveExample(index, -1)"
            >
              <IconArrowUp :size="14" />
            </button>
            <button
              type="button"
              class="example-icon-btn"
              title="下移"
              aria-label="下移示例"
              :disabled="index === form.examples.length - 1"
              @click="moveExample(index, 1)"
            >
              <IconArrowDown :size="14" />
            </button>
            <button
              type="button"
              class="example-icon-btn"
              :title="collapsedExamples[index] ? '展开' : '收起'"
              :aria-label="collapsedExamples[index] ? '展开示例' : '收起示例'"
              @click="toggleExampleCollapse(index)"
            >
              <IconChevronDown v-if="collapsedExamples[index]" :size="14" />
              <IconChevronUp v-else :size="14" />
            </button>
            <button
              type="button"
              class="example-icon-btn danger"
              title="删除示例"
              aria-label="删除示例"
              @click="removeExample(index)"
            >
              <IconTrash :size="14" />
            </button>
          </div>
        </header>

        <div v-show="!collapsedExamples[index]" class="example-editor-body">
          <div class="example-meta-grid">
            <label>
              <span>示例标题</span>
              <input v-model="item.title" placeholder="例如：基础用法" />
            </label>
            <label>
              <span>适用框架</span>
              <el-select v-model="item.framework" @change="markDirty">
                <el-option label="Vue" value="Vue" />
                <el-option label="React" value="React" />
              </el-select>
            </label>
            <label>
              <span>示例说明</span>
              <input v-model="item.description" placeholder="简述该示例演示的使用场景与交互要点" />
            </label>
          </div>

          <div v-if="exampleMode[index] === 'preview' && item.framework === 'Vue'" class="example-inline-preview">
            <ExampleStaticPreview :example="item" :component-code="form.basicInfo.code || 'Component'" :preview="form.preview" />
          </div>

          <div v-else class="code-editor-shell">
            <div class="code-editor-bar">
              <span><IconCode :size="14" />{{ item.framework || 'Vue' }} 源码</span>
              <div class="code-editor-bar-actions">
                <button type="button" @click="insertExampleTemplate(index)">插入模板</button>
                <button type="button" @click="copyExampleCode(item.sourceCode, index)">
                  <IconCheck v-if="copiedExampleIdx === index" :size="13" />
                  <IconCopy v-else :size="13" />
                  {{ copiedExampleIdx === index ? '已复制' : '复制' }}
                </button>
              </div>
            </div>
            <div class="code-editor-body">
              <div :ref="(el) => setGutterRef(index, el)" class="code-gutter" aria-hidden="true">
                <span v-for="line in exampleLineCount(item.sourceCode)" :key="line">{{ line }}</span>
              </div>
              <textarea
                v-model="item.sourceCode"
                class="source-input"
                spellcheck="false"
                placeholder="输入可直接复用的组件示例源码（支持 Tab 键 2 空格缩进）"
                @scroll="syncScroll(index, $event)"
                @keydown="onCodeKeydown(index, $event)"
              />
            </div>
          </div>
        </div>
      </article>
    </section>

    <footer class="editor-footer"><span>最后保存：{{ saved ? '已保存，所有变更均保存在当前草稿' : '有未保存修改' }}</span><div class="editor-actions"><button v-if="componentId" class="danger-button" :disabled="saving || removing" @click="removeComponent"><IconTrash :size="16" />{{ removing ? '删除中…' : '删除组件' }}</button><button class="secondary-button" :disabled="loading || !!loadError || saving || removing" @click="save()">保存草稿</button><button class="secondary-button" :disabled="loading || !!loadError || saving || removing" @click="preview">预览</button><button class="primary-button" :disabled="loading || optionsLoading || !!loadError || saving || removing" @click="publish">发布组件</button></div></footer>
    <el-dialog v-model="categoryDialogOpen" title="新增组件分类" width="480px" :close-on-click-modal="!creatingCategory" :close-on-press-escape="!creatingCategory" :show-close="!creatingCategory">
      <p>所属部门：{{ categoryDepartmentName }}；组件类型：{{ categoryForm.componentType === 'BASE' ? '基础组件' : '业务组件' }}。创建后自动选中，当前组件内容会保留。</p>
      <form id="editor-category-form" class="dialog-form" @submit.prevent="createCategory"><label>分类名称<input v-model="categoryForm.name" name="categoryName" maxlength="128" :disabled="creatingCategory" placeholder="例如：表单组件" /></label><label>分类编码<input v-model="categoryForm.code" name="categoryCode" maxlength="64" :disabled="creatingCategory" placeholder="例如：FORM" /></label></form>
      <p v-if="categoryError" class="editor-feedback editor-feedback-error" role="alert">{{ categoryError }}</p>
      <template #footer><button type="button" class="secondary-button" :disabled="creatingCategory" @click="categoryDialogOpen = false">取消</button><button type="submit" form="editor-category-form" class="primary-button" :disabled="creatingCategory">{{ creatingCategory ? '创建中…' : '创建并选中' }}</button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.editor-feedback { margin: 0 0 16px; padding: 12px 16px; border: 1px solid var(--color-danger-border); border-radius: 8px; background: var(--color-danger-soft); color: var(--color-danger); overflow-wrap: anywhere; }
.editor-feedback p { margin: 0 0 8px; }
.category-hint { color: var(--text-subtle); font-size: 12px; font-weight: 400; }
.category-option-actions { display: flex; gap: 12px; }
.category-option-actions button { border: 0; padding: 0; color: var(--color-primary); background: transparent; cursor: pointer; font-size: 12px; }
.category-option-actions button:disabled { cursor: default; opacity: .5; }
</style>
