<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  IconArrowRight,
  IconBook2,
  IconCode,
  IconFileCode,
  IconSearch,
  IconSparkles,
  IconStack2,
} from '@tabler/icons-vue'
import { ElMessage } from 'element-plus'
import { catalogApi, type ComponentSummary, type HomeOverview } from '../../api/catalog'
import homeHeroReference from '../../assets/home-hero-reference.png'

const router = useRouter()
const loading = ref(true)
const failed = ref(false)
const keyword = ref('')
const overview = ref<HomeOverview>({ componentCount: 0, publishedCount: 0, systemCount: 0, totalViews: 0, coverage: [] })
const recent = ref<ComponentSummary[]>([])
const hot = ref<ComponentSummary[]>([])

const maxCoverage = computed(() => Math.max(...overview.value.coverage.map((item) => item.componentCount), 1))

async function load() {
  loading.value = true
  failed.value = false
  try {
    const [overviewData, recentData, hotData] = await Promise.all([
      catalogApi.overview(),
      catalogApi.recent(5),
      catalogApi.hot(5),
    ])
    overview.value = overviewData
    recent.value = recentData
    hot.value = hotData
  } catch {
    failed.value = true
    ElMessage.error('首页数据加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function submitSearch() {
  router.push({ path: '/components', query: keyword.value.trim() ? { keyword: keyword.value.trim() } : {} })
}

function openComponent(code: string) {
  router.push(`/components/${code}`)
}

onMounted(load)
</script>

<template>
  <div class="home-page">
    <section class="home-hero page-container">
      <div class="hero-copy">
        <span class="hero-badge"><IconStack2 :size="15" />企业组件资产平台</span>
          <h1>企业组件资产中心</h1>
        <p>统一沉淀企业组件文档、示例与 API，让开发者更快找到可靠组件，让维护者更轻松地持续更新。</p>
        <form class="hero-search" @submit.prevent="submitSearch">
          <IconSearch :size="20" />
          <input v-model="keyword" aria-label="搜索组件" placeholder="搜索组件名称、英文名或标签" />
          <button type="submit">搜索组件</button>
        </form>
        <div class="hero-actions">
          <RouterLink class="button primary" to="/components">浏览全部组件<IconArrowRight :size="17" /></RouterLink>
          <RouterLink class="button secondary" to="/guide">查看使用指南</RouterLink>
        </div>
      </div>

      <div class="asset-card" :class="{ loading }">
        <div class="asset-card-head">
          <div>
            <p class="eyebrow">ASSET OVERVIEW</p>
            <h2>组件资产概览</h2>
          </div>
          <span class="asset-cube"><img :src="homeHeroReference" alt="蓝色组件立方体" /></span>
        </div>
        <div class="asset-metrics">
          <div><strong>{{ overview.componentCount }}</strong><span>组件总数</span></div>
          <div><strong>{{ overview.publishedCount }}</strong><span>已发布</span></div>
          <div><strong>{{ overview.systemCount }}</strong><span>覆盖系统</span></div>
        </div>
        <div class="coverage-list">
          <div v-for="item in overview.coverage" :key="item.systemId" class="coverage-item">
            <div><span>{{ item.systemName }}</span><b>{{ item.componentCount }} 个组件</b></div>
            <div class="coverage-track"><i :style="{ width: `${Math.max((item.componentCount / maxCoverage) * 100, 12)}%` }" /></div>
          </div>
          <button v-if="failed" class="text-button" type="button" @click="load">重新加载数据</button>
        </div>
      </div>
    </section>

    <section class="feature-section page-container">
      <div class="section-heading">
        <div><p class="eyebrow">QUICK START</p><h2>从这里开始</h2></div>
        <p>查找、生成或人工维护组件文档，选择最适合当前任务的入口。</p>
      </div>
      <div class="feature-list">
        <RouterLink class="feature-entry" to="/components">
          <span class="feature-icon blue"><IconSearch :size="23" /></span>
          <div><h3>查找组件</h3><p>按类型、系统和分类快速定位组件，集中阅读示例与 API。</p></div>
          <span class="entry-link">进入组件文档<IconArrowRight :size="17" /></span>
        </RouterLink>
        <RouterLink class="feature-entry" to="/admin/components/ai-import">
          <span class="feature-icon purple"><IconSparkles :size="23" /></span>
          <div><h3>AI 组件解析</h3><p>优先读取系统 Git 仓库生成草稿；没有仓库时支持上传一个组件文件。</p></div>
          <span class="entry-link">开始 AI 解析<IconArrowRight :size="17" /></span>
        </RouterLink>
        <RouterLink class="feature-entry" to="/admin/components/create">
          <span class="feature-icon green"><IconFileCode :size="23" /></span>
          <div><h3>人工录入</h3><p>结构化维护 Attributes、Events、Slots、Methods、主题变量、依赖与示例。</p></div>
          <span class="entry-link">新建组件<IconArrowRight :size="17" /></span>
        </RouterLink>
      </div>
    </section>

    <section class="data-grid page-container">
      <article class="data-card">
        <header><div><span class="table-icon blue"><IconCode :size="18" /></span><div><h2>最近更新</h2><p>持续维护的组件文档</p></div></div><RouterLink to="/components">查看全部</RouterLink></header>
        <div class="data-table">
          <button v-for="item in recent" :key="item.id" type="button" @click="openComponent(item.code)">
            <span class="component-cell"><i>{{ item.code.slice(0, 1) }}</i><span><b>{{ item.name }}</b><small>{{ item.systemName }}</small></span></span>
            <span>{{ item.versionNo }}</span><span>{{ new Date(item.updatedAt).toLocaleDateString('zh-CN') }}</span><IconArrowRight :size="16" />
          </button>
        </div>
      </article>
      <article class="data-card">
        <header><div><span class="table-icon amber"><IconBook2 :size="18" /></span><div><h2>热门组件</h2><p>团队最常查看的资产</p></div></div><RouterLink to="/components">查看全部</RouterLink></header>
        <div class="data-table hot-table">
          <button v-for="(item, index) in hot" :key="item.id" type="button" @click="openComponent(item.code)">
            <em>{{ String(index + 1).padStart(2, '0') }}</em>
            <span class="component-cell"><i>{{ item.code.slice(0, 1) }}</i><span><b>{{ item.name }}</b><small>{{ item.systemName }}</small></span></span>
            <span>{{ item.viewCount.toLocaleString() }} 次</span><IconArrowRight :size="16" />
          </button>
        </div>
      </article>
    </section>
  </div>
</template>
