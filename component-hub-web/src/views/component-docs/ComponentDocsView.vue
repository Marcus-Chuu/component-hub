<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import LibraryPanelControls from '../../components/LibraryPanelControls.vue'
import { useLibraryPanels } from '../../stores/libraryPanels'
import { useRoute, useRouter } from 'vue-router'
import {
  IconAdjustmentsHorizontal,
  IconAlertTriangle,
  IconAppWindow,
  IconArrowsLeftRight,
  IconArrowUp,
  IconCategory,
  IconHistory,
  IconLayoutGrid,
  IconLayoutSidebarLeftCollapse,
  IconMaximize,
  IconMinimize,
  IconStar,
  IconStarFilled,
  IconBadge,
  IconBox,
  IconCalendar,
  IconCards,
  IconChartBar,
  IconCheck,
  IconCheckbox,
  IconChevronDown,
  IconChevronRight,
  IconChevronUp,
  IconClock,
  IconCloudUpload,
  IconCode,
  IconCopy,
  IconEdit,
  IconForms,
  IconHierarchy2,
  IconInbox,
  IconLink,
  IconList,
  IconLoader,
  IconMenu2,
  IconMessage2,
  IconPhoto,
  IconRadio,
  IconRectangle,
  IconRefresh,
  IconSearch,
  IconSelector,
  IconSettings,
  IconTable,
  IconTag,
  IconToggleLeft,
  IconUserCircle,
  IconX,
} from '@tabler/icons-vue'
import { ElMessage, ElPagination, ElSelectV2, ElSkeleton, ElSwitch } from 'element-plus'
import DynamicComponentPreview from '../../components/DynamicComponentPreview.vue'
import ExampleStaticPreview from '../../components/ExampleStaticPreview.vue'
import SourceText from '../../components/SourceText.vue'
import ApiParameter from '../../components/ApiParameter.vue'
import MarkdownContent from '../../components/MarkdownContent.vue'
import { previewVueMajor } from '../../components/previewRuntime'
import { useLibraryHistory } from '../../composables/useLibraryHistory'
import { copyText } from '../../utils/clipboard'
import { useUserStore } from '../../stores/user'
import {
  catalogApi,
  type CategoryItem,
  type ComponentDetail,
  type ComponentSummary,
  type ComponentType,
  type DepartmentItem,
  type SystemItem,
} from '../../api/catalog'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const panels = useLibraryPanels()
const canManage = computed(() => Boolean(user.canManage))

const { favorites, recent, visit, toggleFavorite } = useLibraryHistory(user.profile?.id)
const favorite = computed(() => favorites.value.some(item => item.code === selectedCode.value))
const activeShelf = ref<'favorites' | 'recent'>()
type Panel = 'categories' | 'list'
const mobilePane = ref<Panel>()
const narrowScreen = window.matchMedia?.('(max-width: 1024px)')
const compact = ref(narrowScreen?.matches ?? false)
const categoryPane = ref<HTMLElement>()
const workbench = ref<HTMLElement>()
const lookupError = ref(false)
const loadingList = ref(false)
const loadingDetail = ref(false)
const keyword = ref(typeof route.query.keyword === 'string' ? route.query.keyword : '')
function queryId(value: unknown) {
  if (typeof value !== 'string' || !/^[1-9]\d*$/.test(value)) return
  const number = Number(value)
  return Number.isSafeInteger(number) ? number : undefined
}
function queryType(value: unknown) { return value === 'BUSINESS' || value === 'BASE' ? value : undefined }

const hasDirectCode = typeof route.params.code === 'string' && Boolean(route.params.code.trim())
const hasInitialKeyword = Boolean(keyword.value.trim())
const departmentId = ref<number | undefined>(
  queryId(route.query.department) ?? (!hasDirectCode && !hasInitialKeyword && !route.query.scope && user.authenticated && user.profile?.departmentId
    ? user.profile.departmentId
    : undefined),
)
const componentType = ref<ComponentType | undefined>(queryType(route.query.type))
const systemId = ref(queryId(route.query.system))
const categoryId = ref(queryId(route.query.category))
const departments = shallowRef<DepartmentItem[]>([])
const systems = shallowRef<SystemItem[]>([])
const categories = shallowRef<CategoryItem[]>([])
const components = shallowRef<ComponentSummary[]>([])
const total = ref(0)
const pageNo = ref(queryId(route.query.page) ?? 1)
const listError = ref('')
const detailError = ref('')
let listRequest: AbortController | undefined
let detailRequest: AbortController | undefined
type Selection = 'direct' | 'filter' | 'first'
let retrySelection: Selection = 'first'
const lookupFields = { label: 'name', value: 'id' }
const selectedCode = ref('')
const detail = shallowRef<ComponentDetail | null>(null)
const viewed = new Set<number>()
let copyTimer: number | undefined
let outlineFrame = 0
function scheduleOutline() {
  if (outlineFrame) return
  outlineFrame = window.requestAnimationFrame(() => { outlineFrame = 0; updateActiveOutline() })
}

const copiedKey = ref<string | number>('')
const expandedExamples = ref<Record<string, boolean>>({})
const exampleTabs = ref<Record<string, 'preview' | 'code'>>({})
const collapsedGroups = ref<Record<string, boolean>>({})
const attrSearch = ref('')
const attrRequiredOnly = ref(false)
const activeOutlineId = ref('overview')
const showBackTop = ref(false)
const previewImage = ref<{ url: string; originalName: string } | null>(null)

const detailFramework = computed(() => {
  const current = detail.value
  if (!current) return ''
  if (current.preview && /\.(tsx|jsx)$/i.test(current.preview.entryFile)) return 'React'
  if (current.preview) {
    const major = previewVueMajor(current.preview, current.examples[0]?.framework)
    if (major === 2) return 'Vue 2'
    if (major === 3) return 'Vue 3'
  }
  const fw = current.examples.find((item) => item.framework)?.framework?.trim()
  if (!fw) return ''
  const lower = fw.toLowerCase()
  if (lower.includes('react')) return 'React'
  if (lower.includes('vue2') || lower.includes('vue 2')) return 'Vue 2'
  if (lower.includes('vue')) return 'Vue 3'
  return fw
})

const filteredProps = computed(() => {
  const list = detail.value?.props ?? []
  const query = attrSearch.value.trim().toLowerCase()
  return list.filter((prop) => {
    if (attrRequiredOnly.value && !prop.required) return false
    if (!query) return true
    return (prop.name || '').toLowerCase().includes(query)
      || (prop.description || '').toLowerCase().includes(query)
      || (prop.dataType || '').toLowerCase().includes(query)
  })
})

const categoryGroups = [
  { label: '基础组件', type: 'BASE' },
  { label: '业务组件', type: 'BUSINESS' },
] as const
const categoryRows = computed(() => categoryGroups.map(group => ({
  ...group,
  items: categories.value.filter(item => item.componentType === group.type),
})))
const filteredCategories = computed(() => categories.value.filter(item => !componentType.value || item.componentType === componentType.value))

const outlineItems = computed(() => {
  const items = []
  if (detail.value?.preview) items.push({ id: 'live-preview', label: '动态预览' })
  items.push({ id: 'examples', label: '示例代码' }, { id: 'overview', label: '使用说明' })
  if (detail.value?.images?.length) items.push({ id: 'gallery', label: '视觉截图' })
  items.push({ id: 'attributes', label: '属性' })
  if (detail.value?.events.length) items.push({ id: 'events', label: '事件' })
  if (detail.value?.slots.length) items.push({ id: 'slots', label: '插槽' })
  if (detail.value?.methods.length) items.push({ id: 'methods', label: '方法' })
  if (detail.value?.cssVariables.length) items.push({ id: 'css-variables', label: '样式变量' })
  items.push({ id: 'dependencies', label: '依赖' })
  return items
})

const iconMap: Record<string, typeof IconBox> = {
  button: IconRectangle,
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

/** 中文关键字：组件按中文命名时同样能命中语义图标 */
const iconAliasMap: Record<string, typeof IconBox> = {
  按钮: IconRectangle,
  输入框: IconForms,
  表单: IconForms,
  下拉: IconSelector,
  选择器: IconSelector,
  表格: IconTable,
  列表: IconList,
  卡片: IconCards,
  标签: IconTag,
  徽标: IconBadge,
  角标: IconBadge,
  头像: IconUserCircle,
  用户: IconUserCircle,
  弹窗: IconAppWindow,
  对话框: IconAppWindow,
  抽屉: IconAppWindow,
  上传: IconCloudUpload,
  下载: IconCloudUpload,
  树: IconHierarchy2,
  层级: IconHierarchy2,
  分页: IconArrowsLeftRight,
  翻页: IconArrowsLeftRight,
  日期: IconCalendar,
  日历: IconCalendar,
  时间: IconClock,
  时钟: IconClock,
  倒计时: IconClock,
  提示: IconMessage2,
  气泡: IconMessage2,
  开关: IconToggleLeft,
  单选: IconRadio,
  复选: IconCheckbox,
  滑块: IconAdjustmentsHorizontal,
  过滤: IconAdjustmentsHorizontal,
  筛选: IconAdjustmentsHorizontal,
  进度: IconChartBar,
  图表: IconChartBar,
  统计: IconChartBar,
  加载: IconLoader,
  空状态: IconInbox,
  设置: IconSettings,
  面包屑: IconLink,
  链接: IconLink,
  警告: IconAlertTriangle,
  提醒: IconAlertTriangle,
  菜单: IconMenu2,
  导航: IconMenu2,
  侧边栏: IconMenu2,
}

/** 关键字按长度倒序，保证 datepicker 先于 date 命中 */
const iconKeywords = Object.entries({ ...iconMap, ...iconAliasMap })
  .sort((left, right) => right[0].length - left[0].length)

interface ComponentGlyph {
  icon?: typeof IconBox
  text: string
}

/**
 * description : 生成组件字形，优先语义图标，取不到时退回首字徽标
 * 编码与名称命中任意关键字即可，避免整列组件都是同一个 {} 占位图标
 *
 * @param item 组件编码与名称
 * @return 语义图标或首字
 */
function glyphFor(item: { code?: string; name?: string }): ComponentGlyph {
  const sources = [item.code ?? '', item.name ?? '']
    .map((value) => value.toLowerCase().replace(/[^a-z0-9\u4e00-\u9fa5]/g, ''))
  const hit = iconKeywords.find(([kw]) => sources.some((source) => source.includes(kw)))
  const label = (item.name || item.code || '').trim()
  return { icon: hit ? hit[1] : undefined, text: label ? label.slice(0, 1).toUpperCase() : '#' }
}

/** 底色只区分组件类型，不区分单个组件 */
const typeGlyphClass = (type?: ComponentType) => (type === 'BUSINESS' ? 'glyph-business' : 'glyph-base')

const toGlyphRow = (item: ComponentSummary) => ({ item, glyph: glyphFor(item) })
const railGroups = computed(() => categoryGroups.map(group => ({
  ...group,
  rows: components.value.filter(item => item.componentType === group.type).map(toGlyphRow),
})).filter(group => group.rows.length))
const detailGlyph = computed(() => glyphFor(detail.value?.basicInfo ?? {}))

async function loadLookups() {
  lookupError.value = false
  await Promise.all([
    catalogApi.departments().then(data => { departments.value = data }),
    catalogApi.systems().then(data => { systems.value = data }),
    catalogApi.categories().then(data => { categories.value = data }),
  ].map(task => task.catch(() => { lookupError.value = true })))
}

async function chooseCategory(type?: ComponentType, id?: number) {
  componentType.value = type
  categoryId.value = id
  revealList()
  await applyFilters()
}

// 抽屉只对当前窄屏生效，跨断点时恢复桌面布局。
function syncViewport() {
  compact.value = narrowScreen?.matches ?? false
  mobilePane.value = undefined
}

function panelOpen(panel: Panel) {
  return compact.value ? mobilePane.value === panel : panels[panel]
}

async function togglePanel(panel: Panel) {
  const opening = !panelOpen(panel)
  if (compact.value) mobilePane.value = opening ? panel : undefined
  else panels[panel] = opening

  // 被点击的按钮可能消失，把键盘焦点移到对应的开关上。
  await nextTick()
  const container = opening ? '#library-' + panel : '.library-controls'
  workbench.value?.querySelector<HTMLButtonElement>(container + ' [aria-controls="library-' + panel + '"]')
    ?.focus({ preventScroll: true })
}

async function openShelf(shelf: 'favorites' | 'recent') {
  if (panelOpen('categories') && activeShelf.value === shelf) {
    activeShelf.value = undefined
    return
  }
  activeShelf.value = shelf
  if (compact.value) mobilePane.value = 'categories'
  else panels.categories = true
  await nextTick()
  // 分类栏可能停在分类树底部，快捷入口要让记录立即可见。
  if (categoryPane.value) categoryPane.value.scrollTop = 0
  categoryPane.value?.querySelector<HTMLButtonElement>('[data-shelf="' + shelf + '"]')?.focus({ preventScroll: true })
}

function revealList() {
  if (compact.value) mobilePane.value = 'list'
  else panels.list = true
}

/** 只复用当前已加载、同一记录且未更新的详情。删除后复用编码或重新发布都要重新获取。 */
function sameRevision(item: ComponentSummary) {
  const current = detail.value?.basicInfo
  return current && current.id === item.id && current.code === item.code && current.versionNo === item.versionNo
    && Boolean(item.updatedAt) && current.updatedAt === item.updatedAt
}

/** 直达链接不受列表分页限制。筛选优先保留已选组件，新搜索和翻页从首条开始。 */
async function loadComponents(selection: Selection) {
  listRequest?.abort()
  const request = new AbortController()
  listRequest = request
  retrySelection = selection
  if (selection !== 'direct' && !detail.value) resetDetail()
  const previousDetail = detailRequest
  loadingList.value = true
  listError.value = ''
  try {
    const result = await catalogApi.components({
      keyword: keyword.value.trim() || undefined,
      componentType: componentType.value,
      departmentId: departmentId.value || undefined,
      systemId: systemId.value,
      categoryId: categoryId.value,
      pageNo: pageNo.value,
      pageSize: 30,
    }, request.signal)
    if (request.signal.aborted) return
    components.value = result.records
    total.value = result.total
    // 请求期间从收藏或最近浏览打开的详情，优先于自动选中。
    if (selection === 'direct' || previousDetail !== detailRequest) return
    const retained = selection === 'filter' && result.records.find(item => item.code === selectedCode.value)
    const target = retained || result.records[0]
    if (!target) resetDetail()
    else if (!sameRevision(target)) void loadDetail(target.code, true)
  } catch {
    if (!request.signal.aborted) listError.value = '组件列表加载失败，请重试'
  } finally {
    if (!request.signal.aborted) loadingList.value = false
  }
}

async function selectComponent(item: { code: string }) {
  mobilePane.value = undefined
  const request = loadDetail(item.code)
  await router.replace({ name: 'components', params: { code: item.code },
    query: { ...route.query, department: departmentId.value?.toString() } })
  await request
}

async function loadDetail(code: string, reload = false) {
  if (!reload && selectedCode.value === code && (loadingDetail.value || detail.value)) return
  detailRequest?.abort()
  const request = new AbortController()
  detailRequest = request
  selectedCode.value = code
  detail.value = null
  detailError.value = ''
  loadingDetail.value = true
  expandedExamples.value = {}
  exampleTabs.value = {}
  attrSearch.value = ''
  attrRequiredOnly.value = false
  activeOutlineId.value = ''
  try {
    const value = await catalogApi.detail(code, request.signal)
    if (request.signal.aborted) return
    detail.value = value
    visit(value.basicInfo)
    if (value.basicInfo.id && !viewed.has(value.basicInfo.id)) {
      viewed.add(value.basicInfo.id)
      catalogApi.recordView(value.basicInfo.id).catch(() => undefined)
    }
    await nextTick()
    if (request.signal.aborted) return
    const anchor = route.hash?.slice(1)
    if (anchor && outlineItems.value.some(item => item.id === anchor)) scrollToSection(anchor, false)
    else updateActiveOutline()
  } catch {
    if (!request.signal.aborted) detailError.value = '无法打开该组件，可能已下架、无权访问或服务暂不可用。请检查链接后重试。'
  } finally {
    if (!request.signal.aborted) loadingDetail.value = false
  }
}

function resetDetail() {
  detailRequest?.abort()
  detailRequest = undefined
  selectedCode.value = ''
  detail.value = null
  detailError.value = ''
  loadingDetail.value = false
}

async function applyFilters(action: 'filter' | 'search' | 'page' = 'filter') {
  if (action !== 'page') pageNo.value = 1
  categoryId.value = filteredCategories.value.some((item) => item.id === categoryId.value) ? categoryId.value : undefined
  keyword.value = keyword.value.trim()
  const query = {
    keyword: keyword.value || undefined,
    department: departmentId.value?.toString(),
    system: systemId.value?.toString(),
    category: categoryId.value?.toString(),
    type: componentType.value,
    page: pageNo.value > 1 ? String(pageNo.value) : undefined,
    scope: departmentId.value ? undefined : 'all',
  }
  void router.replace({ path: '/components', query })
  await loadComponents(action === 'filter' ? 'filter' : 'first')
}

async function clearFilters() {
  keyword.value = ''
  departmentId.value = undefined
  componentType.value = undefined
  systemId.value = undefined
  categoryId.value = undefined
  await applyFilters()
}

async function copySectionLink() {
  if (!selectedCode.value) return
  const hash = activeOutlineId.value && window.scrollY > 220 ? '#' + activeOutlineId.value : ''
  const link = router.resolve({ name: 'components', params: { code: selectedCode.value }, hash })
  if (await copyText(new URL(link.href, window.location.href).href)) ElMessage.success('组件链接已复制')
  else ElMessage.warning('复制失败，请检查浏览器剪贴板权限')
}

async function copyCode(source: string, key: string | number) {
  // 局域网 IP + http 属于非安全上下文，剪贴板 API 不可用，统一走兼容复制
  if (await copyText(source)) {
    copiedKey.value = key
    ElMessage.success('示例代码已复制')
    window.clearTimeout(copyTimer)
    copyTimer = window.setTimeout(() => {
      if (copiedKey.value === key) copiedKey.value = ''
    }, 2000)
  } else {
    ElMessage.warning('复制失败，请手动选择代码')
  }
}

function isLongCode(source: string) {
  return (source || '').split('\n').length > 16
}

function exampleKey(example: { id?: number; title: string }, index: number) {
  return `${detail.value?.basicInfo.code ?? 'doc'}-${example.id ?? index}`
}

function toggleCodeExpand(key: string) {
  expandedExamples.value[key] = !expandedExamples.value[key]
}

function getExampleTab(key: string): 'preview' | 'code' {
  return exampleTabs.value[key] ?? (detailFramework.value === 'React' ? 'code' : 'preview')
}

function setExampleTab(key: string, tab: 'preview' | 'code') {
  exampleTabs.value[key] = tab
}

function toggleRailGroup(group: string) {
  collapsedGroups.value[group] = !collapsedGroups.value[group]
}

function updateActiveOutline() {
  if (typeof window === 'undefined') return
  showBackTop.value = window.scrollY > 360
  const offset = 132
  let current = outlineItems.value[0]?.id || 'overview'
  for (const item of outlineItems.value) {
    const el = document.getElementById(item.id)
    if (!el) continue
    if (el.getBoundingClientRect().top > offset) break
    current = item.id
  }
  activeOutlineId.value = current
}

function scrollToSection(id: string, smooth = true) {
  activeOutlineId.value = id
  const el = document.getElementById(id)
  if (el) el.scrollIntoView({ behavior: smooth && !window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'smooth' : 'instant', block: 'start' })
}

function scrollToTop() {
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

onMounted(async () => {
  narrowScreen?.addEventListener('change', syncViewport)
  window.addEventListener('scroll', scheduleOutline, { passive: true })
  void loadLookups()
  const code = typeof route.params.code === 'string' ? route.params.code : undefined
  if (code) void loadDetail(code)
  else if (hasInitialKeyword) revealList()
  await loadComponents(code ? 'direct' : 'first')
})

onBeforeUnmount(() => {
  listRequest?.abort()
  detailRequest?.abort()
  narrowScreen?.removeEventListener('change', syncViewport)
  window.removeEventListener('scroll', scheduleOutline)
  if (outlineFrame) window.cancelAnimationFrame(outlineFrame)
  window.clearTimeout(copyTimer)
})

// 筛选项随地址恢复。页面自身更新地址时已发起请求，只处理真正发生变化的外部导航。
watch([() => route.params.code, () => route.query], ([code, query]) => {
  if (route.name !== 'components') return
  const text = typeof query.keyword === 'string' ? query.keyword : ''
  const direct = typeof code === 'string' && code
  if (direct) void loadDetail(code)
  const department = queryId(query.department)
  const system = queryId(query.system)
  const category = queryId(query.category)
  const type = queryType(query.type)
  const page = queryId(query.page) ?? 1
  if (text === keyword.value.trim() && departmentId.value === department && systemId.value === system &&
      categoryId.value === category && componentType.value === type && pageNo.value === page) return
  if (!direct) revealList()
  keyword.value = text
  departmentId.value = department
  systemId.value = system
  categoryId.value = category
  componentType.value = type
  pageNo.value = page
  void loadComponents(direct ? 'direct' : 'first')
})
</script>

<template>
  <div class="docs-page" @keydown.esc="mobilePane = undefined">
    <button v-if="mobilePane" class="library-dismiss" aria-label="收起侧栏" @click="mobilePane = undefined" />
    <section ref="workbench" class="docs-workbench page-container" :data-layout="panels.layout">
      <LibraryPanelControls v-if="compact || panels.layout !== 'both'"
        :categories="panelOpen('categories')" :list="panelOpen('list')" :shelf="activeShelf"
        @toggle="togglePanel" @open-shelf="openShelf" />
      <aside id="library-categories" ref="categoryPane" class="library-nav" :class="{ expanded: mobilePane === 'categories' }" aria-label="组件分类与个人记录">
        <div class="category-head">
          <button :class="{ active: !componentType && !categoryId }" @click="chooseCategory()"><IconLayoutGrid :size="16" />全部分类</button>
          <button type="button" class="panel-action" title="收起分类栏" aria-label="收起分类栏"
            aria-controls="library-categories" aria-expanded="true" @click="togglePanel('categories')">
            <IconLayoutSidebarLeftCollapse :size="16" />
          </button>
        </div>
        <button data-shelf="favorites" :aria-expanded="activeShelf === 'favorites'" @click="activeShelf = activeShelf === 'favorites' ? undefined : 'favorites'">
          <IconStar :size="17" />我的收藏<small>{{ favorites.length }}</small>
        </button>
        <button data-shelf="recent" :aria-expanded="activeShelf === 'recent'" @click="activeShelf = activeShelf === 'recent' ? undefined : 'recent'">
          <IconHistory :size="17" />最近浏览<small>{{ recent.length }}</small>
        </button>
        <div v-if="activeShelf" class="shelf">
          <p v-if="activeShelf === 'favorites' && !favorites.length">点击组件标题旁的星标收藏</p>
          <p v-if="activeShelf === 'recent' && !recent.length">暂无浏览记录</p>
          <div v-for="item in activeShelf === 'favorites' ? favorites : recent" :key="item.code">
            <button :class="{ active: selectedCode === item.code }" :title="item.code" @click="selectComponent(item)">{{ item.name }}</button>
            <button v-if="activeShelf === 'favorites'" :aria-label="'取消收藏' + item.name" @click="toggleFavorite(item)"><IconX :size="14" /></button>
          </div>
        </div>
        <div v-for="group in categoryRows" :key="group.type" class="library-group">
          <button :class="{ active: group.type === componentType && !categoryId }" @click="chooseCategory(group.type)">
            <IconCategory :size="16" />{{ group.label }}
          </button>
          <button v-for="item in group.items" :key="item.id"
            :class="{ active: item.id === categoryId }" @click="chooseCategory(group.type, item.id)">{{ item.name }}</button>
        </div>
      </aside>

      <aside id="library-list" class="component-rail" :class="{ expanded: mobilePane === 'list' }" :aria-busy="loadingList">
        <div class="filter-bar">
          <form class="filter-search" @submit.prevent="applyFilters('search')">
            <IconSearch :size="17" />
            <input v-model="keyword" type="search" aria-label="搜索组件" placeholder="名称、编码或标签" />
            <button type="submit">搜索</button>
          </form>
          <el-select-v2 v-model="departmentId" :options="departments" :props="lookupFields" :fit-input-width="240" popper-class="library-filter-popup"
            clearable filterable aria-label="部门" placeholder="全部部门" no-data-text="暂无部门" no-match-text="没有匹配的部门" @change="applyFilters()" />
          <el-select-v2 v-model="systemId" :options="systems" :props="lookupFields" :fit-input-width="240" popper-class="library-filter-popup"
            clearable filterable aria-label="系统" placeholder="全部系统" no-data-text="暂无系统" no-match-text="没有匹配的系统" @change="applyFilters()" />
          <p v-if="lookupError" class="rail-error" role="alert">部分筛选项加载失败 <button @click="loadLookups">重试</button></p>
        </div>
        <div class="rail-head">
          <h2>组件列表 <span>{{ total }}</span></h2>
          <button class="clear-filter" type="button" @click="clearFilters"><IconRefresh :size="14" />清空筛选</button>
          <button type="button" class="panel-action" title="收起列表栏" aria-label="收起列表栏"
            aria-controls="library-list" aria-expanded="true" @click="togglePanel('list')">
            <IconLayoutSidebarLeftCollapse :size="16" />
          </button>
        </div>
        <p v-if="listError" class="rail-error" role="alert">{{ listError }} <button type="button" @click="loadComponents(retrySelection)">重试</button></p>

        <el-skeleton v-if="loadingList" :rows="7" animated />
        <template v-else-if="!listError">
          <div v-for="{ label, type, rows } in railGroups" :key="type" class="rail-group" :class="{ collapsed: collapsedGroups[type] }">
            <header class="rail-group-header" role="button" tabindex="0" :aria-expanded="!collapsedGroups[type]" @keydown.space.prevent="toggleRailGroup(type)" @click="toggleRailGroup(type)" @keydown.enter.prevent="toggleRailGroup(type)">
              <span class="rail-group-label">
                <IconChevronRight v-if="collapsedGroups[type]" :size="14" />
                <IconChevronDown v-else :size="14" />
                {{ label }}
              </span>
              <b>{{ rows.length }}</b>
            </header>
            <div v-show="!collapsedGroups[type]" class="rail-group-items">
              <button
                v-for="{ item, glyph } in rows"
                :key="item.id"
                type="button"
                :class="{ active: selectedCode === item.code }"
                :aria-current="selectedCode === item.code ? 'true' : undefined"
                :title="`${item.name} · ${item.code} · ${item.categoryName}`"
                @click="selectComponent(item)"
              >
                <span class="rail-icon" :class="typeGlyphClass(item.componentType)">
                  <component :is="glyph.icon" v-if="glyph.icon" :size="16" />
                  <b v-else class="glyph-letter">{{ glyph.text }}</b>
                </span>
                <span class="rail-item-copy">
                  <b>{{ item.name }}</b>
                  <small>{{ item.code }}</small>
                </span>
                <IconChevronRight :size="15" />
              </button>
            </div>
          </div>

          <div v-if="!components.length && !loadingList" class="rail-empty">
            <IconSearch :size="24" />
            <p>没有匹配的组件</p>
            <button type="button" @click="clearFilters">清空筛选</button>
          </div>

          <div v-if="total > 30" class="rail-pagination">
            <el-pagination
              v-model:current-page="pageNo"
              small
              layout="prev, pager, next"
              :pager-count="5"
              :page-size="30"
              :total="total"
              @current-change="applyFilters('page')"
            />
          </div>
        </template>
      </aside>

      <article class="document-canvas" :aria-busy="loadingDetail">
        <template v-if="detail">
          <section class="doc-hero-card">
            <header class="component-title">
              <div class="title-left">
                <div class="title-icon" :class="typeGlyphClass(detail.basicInfo.componentType)">
                  <component :is="detailGlyph.icon" v-if="detailGlyph.icon" :size="24" />
                  <b v-else class="glyph-letter">{{ detailGlyph.text }}</b>
                </div>
                <div class="title-copy">
                  <div class="title-badges">
                    <h1>{{ detail.basicInfo.name }}</h1>
                    <code class="title-code-tag">{{ detail.basicInfo.code }}</code>
                    <span class="version-pill">{{ detail.basicInfo.versionNo || '版本未标注' }}</span>
                    <span v-if="detailFramework" class="framework-pill">{{ detailFramework }}</span>
                  </div>
                  <p class="title-summary">{{ detail.basicInfo.summary || '暂无组件简介' }}</p>
                </div>
              </div>
              <div class="title-actions">
                <button class="favorite-btn" title="复制组件链接" aria-label="复制组件链接" @click="copySectionLink"><IconLink :size="17" /></button>
                <button v-if="!compact" type="button" class="panel-action" aria-controls="library-categories library-list"
                  :title="panels.detailOnly ? '展开两栏' : '仅看详情'" :aria-label="panels.detailOnly ? '展开两栏' : '仅看详情'"
                  :aria-expanded="!panels.detailOnly" @click="panels.toggleBoth">
                  <IconMinimize v-if="panels.detailOnly" :size="16" /><IconMaximize v-else :size="16" />
                </button>
                <button class="favorite-btn" :aria-pressed="favorite" :aria-label="favorite ? '取消收藏' : '收藏组件'" @click="toggleFavorite(detail.basicInfo)">
                  <IconStarFilled v-if="favorite" :size="17" /><IconStar v-else :size="17" />{{ favorite ? '已收藏' : '收藏' }}
                </button>
                <RouterLink v-if="canManage && detail.basicInfo.id" class="button secondary small-btn" :to="`/admin/components/${detail.basicInfo.id}/edit`">
                  <IconEdit :size="15" />编辑组件
                </RouterLink>
              </div>
            </header>

            <div class="meta-strip">
              <span><small>维护人</small><b>{{ detail.basicInfo.maintainerName || '—' }}</b></span>
              <span><small>所属系统</small><b>{{ detail.basicInfo.systemName || '—' }}</b></span>
              <span><small>组件分类</small><b>{{ detail.basicInfo.categoryName || '—' }}</b></span>
              <span><small>所属部门</small><b>{{ detail.basicInfo.departmentName || '—' }}</b></span>
            </div>

            <div v-if="detail.tags?.length" class="doc-tags">
              <span v-for="tag in detail.tags" :key="tag">{{ tag }}</span>
            </div>
          </section>

          <nav class="section-links" aria-label="本页目录">
            <a
              v-for="item in outlineItems"
              :key="item.id"
              :href="`#${item.id}`"
              :class="{ active: activeOutlineId === item.id }"
              :aria-current="activeOutlineId === item.id ? 'location' : undefined"
              @click.prevent="scrollToSection(item.id)"
            >
              {{ item.label }}
            </a>
            <button v-if="showBackTop" class="section-copy" type="button" title="复制当前章节链接" aria-label="复制当前章节链接" @click="copySectionLink"><IconLink :size="16" /></button>
            <button v-if="showBackTop" type="button" class="outline-back-top" aria-label="回到顶部" title="回到顶部" @click="scrollToTop">
              <IconArrowUp :size="14" /><span>回到顶部</span>
            </button>
          </nav>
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
            <div class="doc-section-head">
              <div>
                <h2>基础用法</h2>
                <p>{{ detailFramework === 'React' ? '复制示例代码，在上方动态预览中调整组件参数。' : '查看示例效果，或切换到源码后复制用法。' }}</p>
              </div>
              <span>{{ detail.examples.length }} 个</span>
            </div>
            <article v-for="(example, idx) in detail.examples" :key="exampleKey(example, idx)" class="example-card">
              <header class="example-card-head">
                <div class="example-card-title">
                  <div class="example-title-row">
                    <h3>{{ example.title }}</h3>
                    <span class="example-fw-pill">{{ example.framework }}</span>
                  </div>
                  <p v-if="example.description">{{ example.description }}</p>
                </div>
                <div class="example-card-toolbar">
                  <div class="example-view-tabs" role="tablist" aria-label="示例视图切换">
                    <button
                      type="button"
                      role="tab"
                      :aria-selected="getExampleTab(exampleKey(example, idx)) === 'preview'"
                      :class="{ active: getExampleTab(exampleKey(example, idx)) === 'preview' }"
                      @click="detailFramework === 'React' && detail.preview ? scrollToSection('live-preview') : setExampleTab(exampleKey(example, idx), 'preview')"
                    >
                      {{ detailFramework === 'React' && detail.preview ? '动态预览' : '效果' }}
                    </button>
                    <button
                      type="button"
                      role="tab"
                      :aria-selected="getExampleTab(exampleKey(example, idx)) === 'code'"
                      :class="{ active: getExampleTab(exampleKey(example, idx)) === 'code' }"
                      @click="setExampleTab(exampleKey(example, idx), 'code')"
                    >
                      源码
                    </button>
                  </div>
                  <button
                    type="button"
                    class="example-copy-btn"
                    @click="copyCode(example.sourceCode, exampleKey(example, idx))"
                  >
                    <IconCheck v-if="copiedKey === exampleKey(example, idx)" :size="14" />
                    <IconCopy v-else :size="14" />
                    {{ copiedKey === exampleKey(example, idx) ? '已复制' : '复制' }}
                  </button>
                </div>
              </header>

              <div v-if="detailFramework !== 'React' || !detail.preview" v-show="getExampleTab(exampleKey(example, idx)) === 'preview'" class="example-pane-preview">
                <ExampleStaticPreview :example="example" :component-code="detail.basicInfo.code" :preview="detail.preview" />
              </div>

              <div v-if="getExampleTab(exampleKey(example, idx)) === 'code'" class="code-block">
                <div>
                  <span><IconCode :size="15" />{{ example.framework || 'Vue' }} 源码</span>
                  <div class="code-actions">
                    <button
                      v-if="isLongCode(example.sourceCode)"
                      type="button"
                      @click="toggleCodeExpand(exampleKey(example, idx))"
                    >
                      <IconChevronUp v-if="expandedExamples[exampleKey(example, idx)]" :size="14" />
                      <IconChevronDown v-else :size="14" />
                      {{ expandedExamples[exampleKey(example, idx)] ? '收起代码' : '展开全部' }}
                    </button>
                  </div>
                </div>
                <pre :class="{ expanded: expandedExamples[exampleKey(example, idx)] }"><SourceText :source="example.sourceCode" /></pre>
              </div>
            </article>
            <p v-if="!detail.examples.length" class="doc-empty">当前组件暂无示例代码。</p>
          </section>

          <section id="overview" class="doc-section">
            <h2>使用说明</h2>
            <div class="usage-note">
              <b>使用建议</b>
              <MarkdownContent :source="detail.basicInfo.usageGuide" empty-text="暂无使用说明" />
            </div>
            <div v-if="detail.basicInfo.accessibilityGuide || detail.basicInfo.compatibilityGuide" class="documentation-notes">
              <article v-if="detail.basicInfo.accessibilityGuide">
                <b>无障碍说明</b>
                <MarkdownContent :source="detail.basicInfo.accessibilityGuide" />
              </article>
              <article v-if="detail.basicInfo.compatibilityGuide">
                <b>兼容性说明</b>
                <MarkdownContent :source="detail.basicInfo.compatibilityGuide" />
              </article>
            </div>
          </section>

          <section v-if="detail.images?.length" id="gallery" class="doc-section">
            <div class="doc-section-head">
              <div>
                <h2>视觉截图</h2>
                <p>组件封面及交互效果截图，点击可放大查看。</p>
              </div>
              <span>{{ detail.images.length }} 张</span>
            </div>
            <div class="doc-gallery">
              <button
                v-for="img in detail.images"
                :key="img.id"
                type="button"
                class="doc-gallery-item"
                @click="previewImage = img"
              >
                <img :src="img.url" :alt="img.originalName" loading="lazy" />
                <span><IconPhoto :size="13" />{{ img.originalName }}</span>
              </button>
            </div>
          </section>

          <section id="attributes" class="doc-section">
            <div class="doc-section-head api-head-row">
              <div><h2>属性 <small lang="en">Attributes</small></h2><p>组件可接收的属性参数。</p></div>
              <div v-if="detail.props.length" class="api-filter-tools">
                <label class="api-required-toggle">
                  <el-switch v-model="attrRequiredOnly" size="small" />
                  <span>仅显示必填</span>
                </label>
                <div class="api-inline-search">
                  <IconSearch :size="14" />
                  <input v-model="attrSearch" aria-label="筛选属性" placeholder="筛选属性或说明…" />
                </div>
              </div>
              <span v-else>{{ detail.props.length }} 项</span>
            </div>
            <div class="api-table-wrap">
              <table class="api-table">
                <thead><tr><th>名称</th><th>说明</th><th>类型</th><th>可选值</th><th>默认值</th><th>必填</th><th>版本</th></tr></thead>
                <tbody>
                  <tr v-for="prop in filteredProps" :key="prop.id">
                    <td><code>{{ prop.name }}</code></td>
                    <td>{{ prop.description }}</td>
                    <td><code>{{ prop.dataType }}</code></td>
                    <td>{{ prop.optionalValues || '—' }}</td>
                    <td><code>{{ prop.defaultValue || '—' }}</code></td>
                    <td><span class="api-req-badge" :class="{ required: prop.required }">{{ prop.required ? '是' : '否' }}</span></td>
                    <td>{{ prop.versionNo || '—' }}</td>
                  </tr>
                  <tr v-if="!filteredProps.length"><td colspan="7" class="table-empty">{{ detail.props.length ? '没有匹配的属性参数' : '暂无属性' }}</td></tr>
                </tbody>
              </table>
            </div>
          </section>

          <section v-if="detail.events.length" id="events" class="doc-section">
            <div class="doc-section-head"><div><h2>事件 <small lang="en">Events</small></h2><p>组件向外触发的事件。</p></div><span>{{ detail.events.length }} 项</span></div>
            <div class="api-table-wrap">
              <table class="api-table">
                <thead><tr><th>名称</th><th>说明</th><th>参数</th><th>触发时机</th><th>返回值</th><th>版本</th></tr></thead>
                <tbody>
                  <tr v-for="event in detail.events" :key="event.id">
                    <td><code>{{ event.name }}</code></td>
                    <td>{{ event.description }}</td>
                    <td><ApiParameter :value="event.callbackParams" /></td>
                    <td>{{ event.triggerTiming || '—' }}</td>
                    <td><code>{{ event.returnType || 'void' }}</code></td>
                    <td>{{ event.versionNo || '—' }}</td>
                  </tr>
                  <tr v-if="!detail.events.length"><td colspan="6" class="table-empty">暂无事件</td></tr>
                </tbody>
              </table>
            </div>
          </section>

          <section v-if="detail.slots.length" id="slots" class="doc-section">
            <div class="doc-section-head"><div><h2>插槽 <small lang="en">Slots</small></h2><p>组件开放的内容插槽与作用域参数。</p></div><span>{{ detail.slots.length }} 项</span></div>
            <div class="api-table-wrap">
              <table class="api-table">
                <thead><tr><th>名称</th><th>说明</th><th>作用域参数</th><th>回退内容</th><th>版本</th></tr></thead>
                <tbody>
                  <tr v-for="slot in detail.slots" :key="slot.id">
                    <td><code>{{ slot.name }}</code></td>
                    <td>{{ slot.description }}</td>
                    <td><ApiParameter :value="slot.slotProps" /></td>
                    <td>{{ slot.fallbackContent || '—' }}</td>
                    <td>{{ slot.versionNo || '—' }}</td>
                  </tr>
                  <tr v-if="!detail.slots.length"><td colspan="5" class="table-empty">暂无插槽</td></tr>
                </tbody>
              </table>
            </div>
          </section>

          <section v-if="detail.methods.length" id="methods" class="doc-section">
            <div class="doc-section-head"><div><h2>方法 <small lang="en">Methods</small></h2><p>组件实例向外暴露的可调用方法。</p></div><span>{{ detail.methods.length }} 项</span></div>
            <div class="api-table-wrap">
              <table class="api-table">
                <thead><tr><th>名称</th><th>说明</th><th>参数</th><th>返回类型</th><th>异步</th><th>版本</th></tr></thead>
                <tbody>
                  <tr v-for="method in detail.methods" :key="method.id">
                    <td><code>{{ method.name }}</code></td>
                    <td>{{ method.description }}</td>
                    <td><ApiParameter :value="method.methodParams" /></td>
                    <td><code>{{ method.returnType || 'void' }}</code></td>
                    <td>{{ method.asyncMethod ? '是' : '否' }}</td>
                    <td>{{ method.versionNo || '—' }}</td>
                  </tr>
                  <tr v-if="!detail.methods.length"><td colspan="6" class="table-empty">暂无方法</td></tr>
                </tbody>
              </table>
            </div>
          </section>

          <section v-if="detail.cssVariables.length" id="css-variables" class="doc-section">
            <div class="doc-section-head"><div><h2>样式变量 <small lang="en">CSS Variables</small></h2><p>业务侧可安全覆盖的主题与样式变量。</p></div><span>{{ detail.cssVariables.length }} 项</span></div>
            <div class="api-table-wrap">
              <table class="api-table">
                <thead><tr><th>变量名</th><th>说明</th><th>默认值</th><th>作用域</th><th>版本</th></tr></thead>
                <tbody>
                  <tr v-for="variable in detail.cssVariables" :key="variable.id">
                    <td><code>{{ variable.name }}</code></td>
                    <td>{{ variable.description }}</td>
                    <td><code>{{ variable.defaultValue || '—' }}</code></td>
                    <td><code>{{ variable.scopeName || '—' }}</code></td>
                    <td>{{ variable.versionNo || '—' }}</td>
                  </tr>
                  <tr v-if="!detail.cssVariables.length"><td colspan="5" class="table-empty">暂无样式变量</td></tr>
                </tbody>
              </table>
            </div>
          </section>

          <section id="dependencies" class="doc-section">
            <div class="doc-section-head"><div><h2>依赖 <small lang="en">Dependencies</small></h2><p>安装、运行和样式接入所需的外部依赖。</p></div><span>{{ detail.dependencies.length }} 项</span></div>
            <div class="api-table-wrap">
              <table class="api-table">
                <thead><tr><th>包名 / 资源</th><th>版本范围</th><th>类型</th><th>必需</th><th>用途说明</th></tr></thead>
                <tbody>
                  <tr v-for="dependency in detail.dependencies" :key="dependency.id">
                    <td><code>{{ dependency.packageName }}</code></td>
                    <td><code>{{ dependency.versionRange || '—' }}</code></td>
                    <td>{{ dependency.dependencyType }}</td>
                    <td>{{ dependency.required ? '是' : '否' }}</td>
                    <td>{{ dependency.description || '—' }}</td>
                  </tr>
                  <tr v-if="!detail.dependencies.length"><td colspan="5" class="table-empty">无额外依赖</td></tr>
                </tbody>
              </table>
            </div>
          </section>
        </template>

        <div v-else-if="loadingDetail || (!selectedCode && loadingList)" class="document-skeleton" aria-label="正在加载组件详情">
          <i class="skeleton-title" /><i class="skeleton-meta" /><i class="skeleton-line wide" /><i class="skeleton-line" /><i class="skeleton-block" />
        </div>
        <div v-else-if="detailError" class="document-empty" role="alert"><IconAlertTriangle :size="30" /><h2>组件无法打开</h2><p>{{ detailError }}</p><button class="button secondary small-btn" type="button" @click="loadDetail(selectedCode)">重试</button></div>
        <div v-else class="document-empty"><IconSearch :size="30" /><h2>请选择一个组件</h2><p>请从组件列表选择，或清空筛选条件重新查找。</p><button v-if="!panelOpen('list')" type="button" class="secondary-button" @click="revealList">展开列表栏</button></div>
      </article>

    </section>

    <div v-if="previewImage" class="lightbox-backdrop" @click.self="previewImage = null">
      <div class="lightbox-dialog">
        <button type="button" class="icon-close" aria-label="关闭大图" @click="previewImage = null"><IconX :size="18" /></button>
        <img :src="previewImage.url" :alt="previewImage.originalName" />
        <p>{{ previewImage.originalName }}</p>
      </div>
    </div>
  </div>
</template>

<style scoped>
.document-canvas { padding: 20px 22px 42px; }
.component-title { gap: 10px; }
.title-left { gap: 12px; flex: 1 1 290px; }
.title-actions { gap: 6px; }
.title-summary { margin-top: 5px; line-height: 1.65; }
.title-icon { width: 42px; height: 42px; flex-basis: 42px; }
.title-copy .title-code-tag { font-size: 14px; background: var(--surface-subtle); font-weight: 400; }
.title-copy .version-pill, .title-copy .framework-pill { font: 500 13px/1.5 var(--font-ui); padding: 1px 7px; }
.document-canvas .meta-strip { display: flex; flex-wrap: wrap; gap: 5px 18px; margin-top: 12px; border: none; border-radius: 0; }
.document-canvas .meta-strip span { padding: 0; gap: 6px; border: none; flex-direction: row; align-items: baseline; }
.meta-strip b { font-size: 13px; font-weight: 500; color: var(--text-muted); }
.section-links { margin-top: 9px; gap: 19px; }
.section-links a { padding-block: 11px; font-size: 14px; font-weight: 500; }
.section-links a.active { font-weight: 600; }
.section-copy { display: inline-flex; padding: 6px; border: 0; margin-left: auto; color: var(--text-subtle); background: transparent; cursor: pointer; }
.section-copy:hover { color: var(--color-primary); }
.section-copy + .outline-back-top { margin-left: 0; }
.rail-item-copy small { font: 13px/1.5 var(--font-mono); }
.rail-item-copy b, .library-nav button { font-size: 14px; }
.rail-group button { min-height: 50px; }
.library-nav, .component-rail { overscroll-behavior: contain; }
.rail-group button.active { background: var(--color-primary-soft); }
@media (max-width: 760px) {
  .document-canvas { padding: 15px 12px 32px; }
  .document-canvas .meta-strip { gap: 3px 14px; }
  .title-copy h1 { font-size: 21px; }
  .section-links { gap: 16px; }
  .title-left { flex-basis: 100%; }
}
</style>
