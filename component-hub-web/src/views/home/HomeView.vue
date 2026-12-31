<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getActivePinia } from 'pinia'
import { useRouter } from 'vue-router'
import {
  IconArrowRight,
  IconBook2,
  IconCode,
  IconFileCode,
  IconLayoutList,
  IconSearch,
  IconShieldCheck,
  IconSparkles,
} from '@tabler/icons-vue'
import { catalogApi, type ComponentSummary, type HomeOverview } from '../../api/catalog'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const user = getActivePinia() ? useUserStore() : null
const canManage = computed(() => Boolean(user?.canManage))

const loading = ref(true)
const failed = ref(false)
const overviewReady = ref(false)
const recentError = ref(false)
const hotError = ref(false)
const keyword = ref('')
const overview = ref<HomeOverview>({ componentCount: 0, publishedCount: 0, systemCount: 0, totalViews: 0, coverage: [] })
const recent = ref<ComponentSummary[]>([])
const hot = ref<ComponentSummary[]>([])

const maxCoverage = computed(() => Math.max(...overview.value.coverage.map((item) => item.componentCount), 1))

const metricItems = computed(() => {
  const ready = overviewReady.value && !failed.value
  return [
    { label: '组件总数', value: ready ? overview.value.componentCount.toLocaleString() : '—', unit: '个' },
    { label: '已发布组件', value: ready ? overview.value.publishedCount.toLocaleString() : '—', unit: '个' },
    { label: '覆盖业务系统', value: ready ? overview.value.systemCount.toLocaleString() : '—', unit: '个' },
    { label: '累计文档浏览', value: ready ? overview.value.totalViews.toLocaleString() : '—', unit: '次' },
  ]
})

const quickEntries = computed(() => {
  if (canManage.value) {
    return [
      {
        title: '查找组件文档',
        desc: '按类型、系统与分类检索已发布组件及 API',
        to: '/components',
        icon: IconSearch,
      },
      {
        title: 'AI 组件解析',
        desc: '读取系统 Git 仓库或上传源码自动生成文档草稿',
        to: '/admin/components/ai-import',
        icon: IconSparkles,
      },
      {
        title: '组件资产管理',
        desc: '统一管理已发布组件、待发布草稿与人工录入',
        to: '/admin/components',
        icon: IconLayoutList,
      },
    ]
  }
  return [
    {
      title: '查找组件文档',
      desc: '按类型、系统与分类检索已发布组件及 API',
      to: '/components',
      icon: IconSearch,
    },
    {
      title: '使用与接入指南',
      desc: '快速了解组件检索、在线运行验证与接入流程',
      to: '/guide',
      icon: IconBook2,
    },
    {
      title: '发布质量规范',
      desc: '查看适用场景、可复用示例、API 与版本要求',
      to: '/guide#quality',
      icon: IconShieldCheck,
    },
  ]
})

async function load() {
  if (loading.value && overviewReady.value) return
  loading.value = true
  failed.value = false
  await Promise.allSettled([
    catalogApi.overview().then((data) => { overview.value = data; overviewReady.value = true })
      .catch(() => { failed.value = true }),
    catalogApi.recent(5).then((data) => { recent.value = data; recentError.value = false })
      .catch(() => { recentError.value = true }),
    catalogApi.hot(5).then((data) => { hot.value = data; hotError.value = false })
      .catch(() => { hotError.value = true }),
  ])
  loading.value = false
}

function submitSearch() {
  void router.push({ path: '/components', query: keyword.value.trim() ? { keyword: keyword.value.trim() } : {} })
}

function openComponent(code: string) {
  void router.push(`/components/${code}`)
}

function formatDate(value: string) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleDateString('zh-CN')
}

onMounted(load)
</script>

<template>
  <div class="home-page">
    <div class="page-container workbench-shell">
      <header class="workbench-head">
        <div>
          <div class="breadcrumb"><span>工作台</span> / <b>组件资产总览</b></div>
          <h1>企业组件资产总览</h1>
          <p>统一沉淀企业级组件文档、交互示例与 API 契约，支持在线预览与持续治理。</p>
        </div>
        <div class="workbench-actions">
          <RouterLink v-if="canManage" class="button secondary" to="/admin/components/create">
            <IconFileCode :size="16" />新建组件
          </RouterLink>
          <RouterLink v-else class="button secondary" to="/guide">
            <IconBook2 :size="16" />使用指南
          </RouterLink>
          <RouterLink class="button primary" to="/components">
            浏览全部组件<IconArrowRight :size="16" />
          </RouterLink>
        </div>
      </header>

      <section class="workbench-search-bar panel">
        <form class="workbench-search-form" @submit.prevent="submitSearch">
          <IconSearch :size="18" />
          <input v-model="keyword" aria-label="搜索组件" placeholder="输入组件名称、英文编码或标签关键词进行检索…" />
          <button type="submit">搜索组件</button>
        </form>
      </section>

      <section class="asset-metrics kpi-grid" :class="{ loading }" aria-label="组件资产关键指标">
        <article v-for="item in metricItems" :key="item.label" class="kpi-card panel">
          <span class="kpi-label">{{ item.label }}</span>
          <div class="kpi-value">
            <strong>{{ item.value }}</strong>
            <small>{{ item.unit }}</small>
          </div>
        </article>
      </section>

      <section v-if="failed || overview.coverage.length" class="panel coverage-panel">
        <div class="panel-head">
          <div>
            <h2>系统资产覆盖分布</h2>
            <p>各业务系统已沉淀的组件数量分布</p>
          </div>
          <RouterLink class="link-more" to="/components">按系统筛选 <IconArrowRight :size="14" /></RouterLink>
        </div>
        <div class="coverage-list">
          <div v-for="item in overview.coverage" :key="item.systemId" class="coverage-item">
            <div><span>{{ item.systemName }}</span><b>{{ item.componentCount }} 个组件</b></div>
            <div class="coverage-track"><i :style="{ width: `${Math.max((item.componentCount / maxCoverage) * 100, 8)}%` }" /></div>
          </div>
          <div v-if="failed" class="overview-retry">
            <span>概览统计暂未获取，请检查服务后重试。</span>
            <button class="text-button" type="button" @click="load">重新加载</button>
          </div>
        </div>
      </section>

      <section class="quick-row" aria-label="常用工作入口">
        <RouterLink v-for="entry in quickEntries" :key="entry.title" class="quick-card panel" :to="entry.to">
          <span class="quick-icon"><component :is="entry.icon" :size="18" /></span>
          <span class="quick-copy">
            <b>{{ entry.title }}</b>
            <span>{{ entry.desc }}</span>
          </span>
          <IconArrowRight class="quick-arrow" :size="16" />
        </RouterLink>
      </section>

      <section class="data-grid">
        <article class="data-card panel">
          <header class="panel-head">
            <div class="panel-title-inline">
              <span class="table-icon"><IconCode :size="17" /></span>
              <div>
                <h2>最近更新</h2>
                <p>持续维护的组件文档</p>
              </div>
            </div>
            <RouterLink class="link-more" to="/components">查看全部 <IconArrowRight :size="14" /></RouterLink>
          </header>
          <div class="data-table-wrap">
            <p v-if="recentError" class="table-feedback" role="alert">
              最近更新加载失败 <button type="button" @click="load">重试</button>
            </p>
            <p v-else-if="!loading && !recent.length" class="table-feedback">暂无最近更新的组件</p>
            <table v-else class="enterprise-table">
              <thead>
                <tr>
                  <th>组件</th>
                  <th>版本</th>
                  <th>所属系统</th>
                  <th class="num">更新时间</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in recent" :key="item.id" tabindex="0" @click="openComponent(item.code)" @keydown.enter="openComponent(item.code)">
                  <td>
                    <div class="cell-with-glyph">
                      <i>{{ item.code.slice(0, 1).toUpperCase() }}</i>
                      <div>
                        <span class="cell-main">{{ item.name }}</span>
                        <span class="cell-sub">{{ item.code }}</span>
                      </div>
                    </div>
                  </td>
                  <td class="mono">{{ item.versionNo || '—' }}</td>
                  <td class="muted">{{ item.systemName || '—' }}</td>
                  <td class="muted num">{{ formatDate(item.updatedAt) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </article>

        <article class="data-card panel">
          <header class="panel-head">
            <div class="panel-title-inline">
              <span class="table-icon"><IconBook2 :size="17" /></span>
              <div>
                <h2>热门组件</h2>
                <p>团队最常查阅的资产</p>
              </div>
            </div>
            <RouterLink class="link-more" to="/components">查看全部 <IconArrowRight :size="14" /></RouterLink>
          </header>
          <div class="data-table-wrap">
            <p v-if="hotError" class="table-feedback" role="alert">
              热门组件加载失败 <button type="button" @click="load">重试</button>
            </p>
            <p v-else-if="!loading && !hot.length" class="table-feedback">暂无热门组件</p>
            <table v-else class="enterprise-table">
              <thead>
                <tr>
                  <th style="width: 44px">#</th>
                  <th>组件</th>
                  <th>所属系统</th>
                  <th class="num">浏览量</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(item, index) in hot" :key="item.id" tabindex="0" @click="openComponent(item.code)" @keydown.enter="openComponent(item.code)">
                  <td class="rank-cell">{{ String(index + 1).padStart(2, '0') }}</td>
                  <td>
                    <div class="cell-with-glyph">
                      <i>{{ item.code.slice(0, 1).toUpperCase() }}</i>
                      <div>
                        <span class="cell-main">{{ item.name }}</span>
                        <span class="cell-sub">{{ item.code }}</span>
                      </div>
                    </div>
                  </td>
                  <td class="muted">{{ item.systemName || '—' }}</td>
                  <td class="muted num">{{ item.viewCount.toLocaleString() }} 次</td>
                </tr>
              </tbody>
            </table>
          </div>
        </article>
      </section>
    </div>
  </div>
</template>
