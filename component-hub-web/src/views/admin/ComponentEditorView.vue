<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import {
  IconAdjustments,
  IconBolt,
  IconCode,
  IconLayoutGrid,
  IconPackages,
  IconPalette,
  IconPhoto,
  IconPlus,
  IconTrash,
  IconUpload,
} from '@tabler/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi, type AdminSystemItem, type CategoryItem, type ComponentDraft } from '../../api/admin'
import { authApi, type DepartmentItem } from '../../api/auth'
import { useComponentDraftStore } from '../../stores/componentDraft'
import { useUserStore } from '../../stores/user'
import { matchCategoryId } from '../../utils/categoryMatch'

const route = useRoute(); const router = useRouter(); const user = useUserStore(); const draftStore = useComponentDraftStore()
const saving = ref(false); const saved = ref(true); const componentId = ref<number | null>(null); const status = ref('DRAFT')
const removing = ref(false)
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
function addExample() { form.examples.push({ title: `示例 ${form.examples.length + 1}`, framework: 'Vue', description: '', sourceCode: '', sortNo: form.examples.length + 1 }); markDirty() }
function removeRow<T>(list: T[], index: number) { list.splice(index, 1); markDirty() }

async function load() {
  // 所属系统只列登录人有权限维护的范围：管理员拿到全部，维护者只拿到本部门系统
  const [systemOptions, categoryData, departmentData] = await Promise.all([adminApi.systems(), adminApi.categories(), authApi.departments()])
  systems.value = systemOptions.items; categories.value = categoryData; departments.value = departmentData
  const id = Number(route.params.id)
  if (id) {
    const detail = await adminApi.component(id); componentId.value = id; status.value = detail.status
    Object.assign(form.basicInfo, detail.basicInfo); form.props.splice(0, form.props.length, ...detail.props); form.events.splice(0, form.events.length, ...detail.events); form.slots.splice(0, form.slots.length, ...detail.slots); form.methods.splice(0, form.methods.length, ...detail.methods); form.cssVariables.splice(0, form.cssVariables.length, ...detail.cssVariables); form.dependencies.splice(0, form.dependencies.length, ...detail.dependencies); form.examples.splice(0, form.examples.length, ...detail.examples); form.imageIds = detail.images.map((item) => item.id); form.versionLock = detail.versionLock; form.preview = detail.preview; images.value = detail.images
  } else if (draftStore.aiDraft) {
    const ai = draftStore.aiDraft; Object.assign(form.basicInfo, { name: ai.name, code: ai.code, componentType: ai.componentType, summary: ai.summary, usageGuide: ai.usageGuide, accessibilityGuide: ai.accessibilityGuide || '', compatibilityGuide: ai.compatibilityGuide || '', tags: ai.tags }); form.props.splice(0, form.props.length, ...ai.props); form.events.splice(0, form.events.length, ...ai.events); form.slots.splice(0, form.slots.length, ...(ai.slots || [])); form.methods.splice(0, form.methods.length, ...(ai.methods || [])); form.cssVariables.splice(0, form.cssVariables.length, ...(ai.cssVariables || [])); form.dependencies.splice(0, form.dependencies.length, ...(ai.dependencies || [])); form.examples.splice(0, form.examples.length, ...ai.examples); form.preview = ai.preview; saved.value = false; draftStore.clearAiDraft()
    // AI 从可选分类里给出的 categoryName 直接带成表单分类，匹配不到就留空由维护者选择
    form.basicInfo.categoryId = matchCategoryId(categories.value, form.basicInfo.componentType, form.basicInfo.departmentId, ai.categoryName)
  }
  if (!['BASE', 'BUSINESS'].includes(form.basicInfo.componentType)) form.basicInfo.componentType = 'BASE'
}

async function save(showMessage = true) {
  saving.value = true
  try {
    const result = componentId.value ? await adminApi.updateComponent(componentId.value, form) : await adminApi.createComponent(form)
    componentId.value = result.id; form.versionLock = result.versionLock; status.value = result.status; saved.value = true
    if (!route.params.id) await router.replace(`/admin/components/${result.id}/edit`)
    if (showMessage) ElMessage.success('草稿已保存')
    return result
  } catch (error: any) { ElMessage.error(error.response?.data?.message || '保存失败'); throw error }
  finally { saving.value = false }
}
async function preview() { if (!saved.value || !componentId.value) await save(false); await router.push(`/admin/components/${componentId.value}/preview`) }
async function publish() {
  const required: Array<[unknown, string]> = [
    [form.basicInfo.categoryId, '请先选择组件分类'],
    [form.basicInfo.systemId, '请先选择所属系统'],
    [form.basicInfo.departmentId, '请先选择所属部门'],
    [form.basicInfo.versionNo?.trim(), '请先填写版本号'],
    [form.basicInfo.maintainerName?.trim(), '请先填写维护人'],
  ]
  const missing = required.find(([value]) => !value)
  if (missing) { ElMessage.warning(missing[1]); return }
  if (!componentId.value || !saved.value) await save(false)
  try {
    const result = await adminApi.publishComponent(componentId.value!, form.versionLock!)
    form.versionLock = result.versionLock; status.value = result.status; saved.value = true
    ElMessage.success('组件已发布，即将打开组件文档')
    await new Promise((resolve) => setTimeout(resolve, 500))
    await router.push({ name: 'components', params: { code: result.code } })
  } catch (error: any) { ElMessage.error(error.response?.data?.message || '发布失败') }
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
    ElMessage.error(error.response?.data?.message || '删除失败')
  } finally {
    removing.value = false
  }
}
async function upload(event: Event) { const input = event.target as HTMLInputElement; const files = Array.from(input.files || []).slice(0, Math.max(0, 6 - images.value.length)); for (const file of files) { const item = await adminApi.uploadImage(file); images.value.push(item); form.imageIds.push(item.id) }; markDirty(); input.value = '' }
function onBeforeUnload(event: BeforeUnloadEvent) { if (!saved.value) event.preventDefault() }
onBeforeRouteLeave(() => saved.value || window.confirm('当前修改尚未保存，确定离开吗？'))
onMounted(async () => { window.addEventListener('beforeunload', onBeforeUnload); await load() })
onBeforeUnmount(() => window.removeEventListener('beforeunload', onBeforeUnload))
</script>

<template>
  <div class="editor-page admin-page" @input="markDirty" @change="markDirty">
    <header class="admin-page-head editor-head"><div><h1>{{ componentId ? '编辑组件' : '组件录入' }}</h1><p>集中维护组件说明、API、主题变量、接入依赖与示例代码，发布后同步到前台文档。</p></div><div class="completion"><strong>{{ completion }}%</strong><span>文档完整度</span></div></header>

    <section class="editor-panel">
      <div class="panel-title"><div><h2>基础信息</h2><p>标有 <i class="required-mark">*</i> 的字段为发布必填；保存草稿至少填写组件名称和英文名。</p></div><span class="status-chip">{{ status === 'PUBLISHED' ? '已发布' : '草稿' }}</span></div>
      <div class="editor-form-grid">
        <label><span class="field-label">组件名称<i class="required-mark">*</i></span><input v-model="form.basicInfo.name" placeholder="例如：Button 按钮" /></label>
        <label><span class="field-label">组件英文名<i class="required-mark">*</i></span><input v-model="form.basicInfo.code" placeholder="例如：Button" /></label>
        <label><span class="field-label">组件类型<i class="required-mark">*</i></span><el-select v-model="form.basicInfo.componentType" @change="form.basicInfo.categoryId = undefined; markDirty()"><el-option label="基础组件" value="BASE" /><el-option label="业务组件" value="BUSINESS" /></el-select></label>
        <label><span class="field-label">组件分类<i class="required-mark">*</i></span><el-select v-model="form.basicInfo.categoryId" placeholder="请选择分类" @change="markDirty"><el-option v-for="item in availableCategories" :key="item.id" :label="item.name" :value="item.id" /></el-select></label>
        <label class="status-field">状态<div class="radio-line"><label><input v-model="status" value="DRAFT" type="radio" />草稿</label><label><input v-model="status" value="PUBLISHED" type="radio" disabled />已发布</label></div></label>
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
      <div class="panel-title"><div><h2>示例代码 / 文档片段 <small>提供可直接复用的示例，支持 Vue、React 等框架。</small></h2></div><button class="secondary-button small-action" type="button" @click="addExample"><IconPlus :size="16" />新增示例</button></div>
      <article v-for="(item,index) in form.examples" :key="index" class="example-editor"><div class="code-toolbar"><input v-model="item.title" /><el-select v-model="item.framework" @change="markDirty"><el-option label="Vue" value="Vue" /><el-option label="React" value="React" /></el-select><input v-model="item.description" placeholder="示例说明" /><button @click="removeRow(form.examples,index)"><IconTrash :size="15" /></button></div><textarea v-model="item.sourceCode" class="source-input" spellcheck="false" /></article>
    </section>

    <footer class="editor-footer"><span>最后保存：{{ saved ? '已保存，所有变更均保存在当前草稿' : '有未保存修改' }}</span><div class="editor-actions"><button v-if="componentId" class="danger-button" :disabled="saving || removing" @click="removeComponent"><IconTrash :size="16" />{{ removing ? '删除中…' : '删除组件' }}</button><button class="secondary-button" :disabled="saving" @click="save()">保存草稿</button><button class="secondary-button" @click="preview">预览</button><button class="primary-button" :disabled="saving" @click="publish">发布组件</button></div></footer>
  </div>
</template>
