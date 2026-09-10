<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  IconAdjustmentsHorizontal,
  IconAlertTriangle,
  IconAppWindow,
  IconArrowsLeftRight,
  IconBadge,
  IconBox,
  IconBraces,
  IconCalendar,
  IconCards,
  IconChartBar,
  IconCheckbox,
  IconChevronRight,
  IconClock,
  IconCloudUpload,
  IconCode,
  IconCopy,
  IconForms,
  IconHierarchy2,
  IconInbox,
  IconLink,
  IconList,
  IconLoader,
  IconMenu2,
  IconMessage2,
  IconRadio,
  IconRefresh,
  IconSearch,
  IconSelector,
  IconSettings,
  IconTable,
  IconTag,
  IconToggleLeft,
  IconUserCircle,
} from '@tabler/icons-vue'
import { ElMessage } from 'element-plus'
import DynamicComponentPreview from '../../components/DynamicComponentPreview.vue'
import ExampleStaticPreview from '../../components/ExampleStaticPreview.vue'
import {
  catalogApi,
  type CategoryItem,
  type ComponentDetail,
  type ComponentSummary,
  type ComponentType,
  type SystemItem,
} from '../../api/catalog'

const route = useRoute()
const router = useRouter()
const loadingList = ref(false)
const loadingDetail = ref(false)
const keyword = ref(typeof route.query.keyword === 'string' ? route.query.keyword : '')
const componentType = ref<ComponentType | undefined>()
const systemId = ref<number | undefined>()
const categoryId = ref<number | undefined>()
const systems = ref<SystemItem[]>([])
const categories = ref<CategoryItem[]>([])
const components = ref<ComponentSummary[]>([])
const total = ref(0)
const selectedCode = ref('')
const detail = ref<ComponentDetail | null>(null)
const viewed = new Set<number>()

const baseComponents = computed(() => components.value.filter((item) => item.componentType === 'BASE'))
const businessComponents = computed(() => components.value.filter((item) => item.componentType === 'BUSINESS'))
const filteredCategories = computed(() => categories.value.filter((item) => !componentType.value || item.componentType === componentType.value))

const iconMap: Record<string, typeof IconBox> = {
  button: IconBox,
  input: IconForms,
  select: IconSelector,
  table: IconTable,
  dialog: IconAppWindow,
  modal: IconAppWindow,
  upload: IconCloudUpload,
  tree: IconHierarchy2,
  timepicker: IconClock,
  tooltip: IconMessage2,
  pagination: IconArrowsLeftRight,
  datepicker: IconCalendar,
  calendar: IconCalendar,
  checkbox: IconCheckbox,
  radio: IconRadio,
  switch: IconToggleLeft,
  slider: IconAdjustmentsHorizontal,
  tag: IconTag,
  badge: IconBadge,
  list: IconList,
  menu: IconMenu2,
  card: IconCards,
  avatar: IconUserCircle,
  alert: IconAlertTriangle,
  breadcrumb: IconLink,
  progress: IconChartBar,
  loading: IconLoader,
  spinner: IconLoader,
  empty: IconInbox,
  inbox: IconInbox,
  settings: IconSettings,
}

function iconFor(code: string) {
  const key = (code || '').replace(/[^a-zA-Z]/g, '').toLowerCase()
  return iconMap[key] ?? IconBraces
}

async function loadLookups() {
  const [systemData, categoryData] = await Promise.all([catalogApi.systems(), catalogApi.categories()])
  systems.value = systemData
  categories.value = categoryData
}

async function loadComponents(preferredCode?: string) {
  loadingList.value = true
  try {
    const result = await catalogApi.components({
      keyword: keyword.value.trim() || undefined,
      componentType: componentType.value,
      systemId: systemId.value,
      categoryId: categoryId.value,
      pageNo: 1,
      pageSize: 100,
    })
    components.value = result.records
    total.value = result.total
    const target = result.records.find((item) => item.code.toLowerCase() === preferredCode?.toLowerCase()) ?? result.records[0]
    if (target) {
      await selectComponent(target, false)
    } else {
      selectedCode.value = ''
      detail.value = null
    }
  } catch {
    ElMessage.error('组件列表加载失败，请稍后重试')
  } finally {
    loadingList.value = false
  }
}

async function selectComponent(item: ComponentSummary, updateRoute = true) {
  if (selectedCode.value === item.code && detail.value) return
  selectedCode.value = item.code
  loadingDetail.value = true
  if (updateRoute) {
    await router.replace({ name: 'components', params: { code: item.code }, query: route.query })
  }
  try {
    detail.value = await catalogApi.detail(item.code)
    if (!viewed.has(item.id)) {
      viewed.add(item.id)
      catalogApi.recordView(item.id).catch(() => undefined)
    }
  } catch {
    detail.value = null
    ElMessage.error('组件详情加载失败')
  } finally {
    loadingDetail.value = false
  }
}

async function applyFilters() {
  categoryId.value = filteredCategories.value.some((item) => item.id === categoryId.value) ? categoryId.value : undefined
  const query = keyword.value.trim() ? { keyword: keyword.value.trim() } : {}
  await router.replace({ path: '/components', query })
  await loadComponents()
}

async function clearFilters() {
  keyword.value = ''
  componentType.value = undefined
  systemId.value = undefined
  categoryId.value = undefined
  await router.replace('/components')
  await loadComponents()
}

async function copyCode(source: string) {
  try {
    await navigator.clipboard.writeText(source)
    ElMessage.success('示例代码已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择代码')
  }
}

onMounted(async () => {
  try {
    await loadLookups()
    await loadComponents(typeof route.params.code === 'string' ? route.params.code : undefined)
  } catch {
    ElMessage.error('组件文档初始化失败')
  }
})

watch(
  () => route.query.keyword,
  (value) => {
    const next = typeof value === 'string' ? value : ''
    if (next !== keyword.value) {
      keyword.value = next
      loadComponents(typeof route.params.code === 'string' ? route.params.code : undefined)
    }
  },
)
</script>

<template>
  <div class="docs-page">
    <section class="docs-header">
      <div class="page-container docs-heading-row">
        <div><p class="eyebrow">COMPONENT DOCUMENTATION</p><h1>组件文档</h1><p>集中查找组件、阅读示例并核对 API 参数。</p></div>
        <span class="published-note"><i />当前仅展示已发布组件</span>
      </div>
      <div class="page-container filter-bar">
        <form class="filter-search" @submit.prevent="applyFilters">
          <IconSearch :size="19" />
          <input v-model="keyword" aria-label="搜索组件" placeholder="搜索组件名称、英文名或标签" />
          <button type="submit">搜索</button>
        </form>
        <el-select v-model="componentType" clearable placeholder="全部类型" @change="applyFilters">
          <el-option label="基础组件" value="BASE" />
          <el-option label="业务组件" value="BUSINESS" />
        </el-select>
        <el-select v-model="systemId" clearable placeholder="全部系统" @change="applyFilters">
          <el-option v-for="item in systems" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
        <el-select v-model="categoryId" clearable placeholder="全部分类" @change="applyFilters">
          <el-option v-for="item in filteredCategories" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
        <button class="clear-filter" type="button" @click="clearFilters"><IconRefresh :size="17" />清空筛选</button>
      </div>
    </section>

    <section class="docs-workbench page-container">
      <aside class="component-rail" :class="{ loading: loadingList }">
        <div class="rail-head"><div><h2>组件列表</h2><p>{{ total }} 个结果</p></div></div>
        <div v-if="baseComponents.length" class="rail-group">
          <header><span>基础组件</span><b>{{ baseComponents.length }}</b></header>
          <button
            v-for="item in baseComponents"
            :key="item.id"
            type="button"
            :class="{ active: selectedCode === item.code }"
            @click="selectComponent(item)"
          >
            <span class="rail-icon"><component :is="iconFor(item.code)" :size="17" /></span>
            <span>{{ item.name }}</span>
            <IconChevronRight :size="15" />
          </button>
        </div>
        <div v-if="businessComponents.length" class="rail-group">
          <header><span>业务组件</span><b>{{ businessComponents.length }}</b></header>
          <button
            v-for="item in businessComponents"
            :key="item.id"
            type="button"
            :class="{ active: selectedCode === item.code }"
            @click="selectComponent(item)"
          >
            <span class="rail-icon business"><component :is="iconFor(item.code)" :size="17" /></span>
            <span>{{ item.name }}</span>
            <IconChevronRight :size="15" />
          </button>
        </div>
        <div v-if="!components.length && !loadingList" class="rail-empty"><IconSearch :size="25" /><p>没有匹配的组件</p><button type="button" @click="clearFilters">清空筛选</button></div>
      </aside>

      <article class="document-canvas">
        <template v-if="detail">
          <header class="component-title">
            <div class="title-icon"><component :is="iconFor(detail.basicInfo.code)" :size="28" /></div>
            <div class="title-copy">
              <div><h1>{{ detail.basicInfo.name }}</h1><span class="type-pill">{{ detail.basicInfo.componentType === 'BASE' ? '基础组件' : '业务组件' }}</span><span class="status-pill">已发布</span></div>
              <p>{{ detail.basicInfo.code }} · {{ detail.basicInfo.versionNo }}</p>
            </div>
          </header>
          <div class="meta-strip">
            <span><small>所属系统</small><b>{{ detail.basicInfo.systemName }}</b></span>
            <span><small>组件分类</small><b>{{ detail.basicInfo.categoryName }}</b></span>
            <span><small>所属部门</small><b>{{ detail.basicInfo.departmentName }}</b></span>
            <span><small>维护人</small><b>{{ detail.basicInfo.maintainerName }}</b></span>
          </div>

          <section id="overview" class="doc-section"><h2>组件简介</h2><p>{{ detail.basicInfo.summary }}</p><div class="usage-note"><b>使用建议</b><span>{{ detail.basicInfo.usageGuide }}</span></div><div v-if="detail.basicInfo.accessibilityGuide || detail.basicInfo.compatibilityGuide" class="documentation-notes"><article v-if="detail.basicInfo.accessibilityGuide"><b>无障碍说明</b><p>{{ detail.basicInfo.accessibilityGuide }}</p></article><article v-if="detail.basicInfo.compatibilityGuide"><b>兼容性说明</b><p>{{ detail.basicInfo.compatibilityGuide }}</p></article></div></section>

          <DynamicComponentPreview
            v-if="detail.preview"
            id="live-preview"
            :component-code="detail.basicInfo.code"
            :preview="detail.preview"
            :attributes="detail.props"
            :events="detail.events"
            :slots="detail.slots"
          />

          <section id="examples" class="doc-section">
            <div class="doc-section-head"><div><h2>基础用法</h2><p>经过维护者确认的静态示例与源码。</p></div></div>
            <article v-for="example in detail.examples" :key="`${detail.basicInfo.code}-${example.id ?? example.title}`" class="example-card">
              <header><div><h3>{{ example.title }}</h3><p>{{ example.description }}</p></div><span>{{ example.framework }}</span></header>
              <ExampleStaticPreview :example="example" :component-code="detail.basicInfo.code" :preview="detail.preview" />
              <div class="code-block"><div><span><IconCode :size="16" />源码</span><button type="button" @click="copyCode(example.sourceCode)"><IconCopy :size="16" />复制</button></div><pre><code>{{ example.sourceCode }}</code></pre></div>
            </article>
            <p v-if="!detail.examples.length" class="doc-empty">当前组件暂无示例代码。</p>
          </section>

          <section id="attributes" class="doc-section">
            <div class="doc-section-head"><div><h2>Attributes</h2><p>组件可接收的属性参数。</p></div><span>{{ detail.props.length }} 项</span></div>
            <div class="api-table-wrap"><table class="api-table"><thead><tr><th>名称</th><th>说明</th><th>类型</th><th>可选值</th><th>默认值</th><th>必填</th><th>版本</th></tr></thead><tbody><tr v-for="prop in detail.props" :key="prop.id"><td><code>{{ prop.name }}</code></td><td>{{ prop.description }}</td><td><code>{{ prop.dataType }}</code></td><td>{{ prop.optionalValues || '—' }}</td><td><code>{{ prop.defaultValue || '—' }}</code></td><td>{{ prop.required ? '是' : '否' }}</td><td>{{ prop.versionNo || '—' }}</td></tr><tr v-if="!detail.props.length"><td colspan="7" class="table-empty">暂无 Attributes</td></tr></tbody></table></div>
          </section>

          <section id="events" class="doc-section">
            <div class="doc-section-head"><div><h2>Events</h2><p>组件向外触发的事件。</p></div><span>{{ detail.events.length }} 项</span></div>
            <div class="api-table-wrap"><table class="api-table"><thead><tr><th>名称</th><th>说明</th><th>参数</th><th>触发时机</th><th>返回值</th><th>版本</th></tr></thead><tbody><tr v-for="event in detail.events" :key="event.id"><td><code>{{ event.name }}</code></td><td>{{ event.description }}</td><td><code>{{ event.callbackParams || '—' }}</code></td><td>{{ event.triggerTiming || '—' }}</td><td><code>{{ event.returnType || 'void' }}</code></td><td>{{ event.versionNo || '—' }}</td></tr><tr v-if="!detail.events.length"><td colspan="6" class="table-empty">暂无 Events</td></tr></tbody></table></div>
          </section>

          <section id="slots" class="doc-section">
            <div class="doc-section-head"><div><h2>Slots</h2><p>组件开放的内容插槽与作用域参数。</p></div><span>{{ detail.slots.length }} 项</span></div>
            <div class="api-table-wrap"><table class="api-table"><thead><tr><th>名称</th><th>说明</th><th>作用域参数</th><th>回退内容</th><th>版本</th></tr></thead><tbody><tr v-for="slot in detail.slots" :key="slot.id"><td><code>{{ slot.name }}</code></td><td>{{ slot.description }}</td><td><code>{{ slot.slotProps || '—' }}</code></td><td>{{ slot.fallbackContent || '—' }}</td><td>{{ slot.versionNo || '—' }}</td></tr><tr v-if="!detail.slots.length"><td colspan="5" class="table-empty">暂无 Slots</td></tr></tbody></table></div>
          </section>

          <section id="methods" class="doc-section">
            <div class="doc-section-head"><div><h2>Methods</h2><p>组件实例向外暴露的可调用方法。</p></div><span>{{ detail.methods.length }} 项</span></div>
            <div class="api-table-wrap"><table class="api-table"><thead><tr><th>名称</th><th>说明</th><th>参数</th><th>返回类型</th><th>异步</th><th>版本</th></tr></thead><tbody><tr v-for="method in detail.methods" :key="method.id"><td><code>{{ method.name }}</code></td><td>{{ method.description }}</td><td><code>{{ method.methodParams || '—' }}</code></td><td><code>{{ method.returnType || 'void' }}</code></td><td>{{ method.asyncMethod ? '是' : '否' }}</td><td>{{ method.versionNo || '—' }}</td></tr><tr v-if="!detail.methods.length"><td colspan="6" class="table-empty">暂无 Methods</td></tr></tbody></table></div>
          </section>

          <section id="css-variables" class="doc-section">
            <div class="doc-section-head"><div><h2>CSS Variables</h2><p>业务侧可安全覆盖的主题与样式变量。</p></div><span>{{ detail.cssVariables.length }} 项</span></div>
            <div class="api-table-wrap"><table class="api-table"><thead><tr><th>变量名</th><th>说明</th><th>默认值</th><th>作用域</th><th>版本</th></tr></thead><tbody><tr v-for="variable in detail.cssVariables" :key="variable.id"><td><code>{{ variable.name }}</code></td><td>{{ variable.description }}</td><td><code>{{ variable.defaultValue || '—' }}</code></td><td><code>{{ variable.scopeName || '—' }}</code></td><td>{{ variable.versionNo || '—' }}</td></tr><tr v-if="!detail.cssVariables.length"><td colspan="5" class="table-empty">暂无 CSS Variables</td></tr></tbody></table></div>
          </section>

          <section id="dependencies" class="doc-section">
            <div class="doc-section-head"><div><h2>Dependencies</h2><p>安装、运行和样式接入所需的外部依赖。</p></div><span>{{ detail.dependencies.length }} 项</span></div>
            <div class="api-table-wrap"><table class="api-table"><thead><tr><th>包名 / 资源</th><th>版本范围</th><th>类型</th><th>必需</th><th>用途说明</th></tr></thead><tbody><tr v-for="dependency in detail.dependencies" :key="dependency.id"><td><code>{{ dependency.packageName }}</code></td><td><code>{{ dependency.versionRange || '—' }}</code></td><td>{{ dependency.dependencyType }}</td><td>{{ dependency.required ? '是' : '否' }}</td><td>{{ dependency.description || '—' }}</td></tr><tr v-if="!detail.dependencies.length"><td colspan="5" class="table-empty">无额外依赖</td></tr></tbody></table></div>
          </section>
        </template>
        <div v-else-if="loadingDetail" class="document-skeleton" aria-label="正在加载组件详情">
          <i class="skeleton-title" /><i class="skeleton-meta" /><i class="skeleton-line wide" /><i class="skeleton-line" /><i class="skeleton-block" />
        </div>
        <div v-else class="document-empty"><IconSearch :size="32" /><h2>请选择一个组件</h2><p>从左侧列表选择组件后查看完整文档。</p></div>
      </article>

      <aside class="page-outline">
        <p>本页目录</p>
        <a href="#overview">组件简介</a><a v-if="detail?.preview" href="#live-preview">动态预览</a><a href="#examples">基础用法</a><a href="#attributes">Attributes</a><a href="#events">Events</a><a href="#slots">Slots</a><a href="#methods">Methods</a><a href="#css-variables">CSS Variables</a><a href="#dependencies">Dependencies</a>
      </aside>
    </section>
  </div>
</template>
