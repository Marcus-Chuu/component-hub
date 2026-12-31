<script setup lang="ts">
import { isCancel } from 'axios'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { IconExternalLink, IconFileCode, IconPlus, IconRefresh, IconSearch, IconSparkles } from '@tabler/icons-vue'
import { ElMessage, ElMessageBox, ElOption, ElSelect, ElSkeleton } from 'element-plus'
import { adminApi, type AdminComponentListItem } from '../../api/admin'

const router = useRouter()
const loading = ref(false)
const loadError = ref('')
const keyword = ref('')
const status = ref('')
const items = ref<AdminComponentListItem[]>([])
const busyId = ref<number>()

const publishedCount = computed(() => items.value.filter((item) => item.status === 'PUBLISHED').length)
const draftCount = computed(() => items.value.filter((item) => item.status !== 'PUBLISHED').length)

function errorMessage(error: unknown, fallback: string) {
  return (error as { response?: { data?: { message?: string } } })?.response?.data?.message || fallback
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    items.value = await adminApi.components({
      keyword: keyword.value.trim() || undefined,
      status: status.value || undefined,
    })
  } catch (error) {
    loadError.value = errorMessage(error, '组件列表加载失败，请重试')
  } finally {
    loading.value = false
  }
}

function resetFilters() {
  keyword.value = ''
  status.value = ''
  void load()
}

function formatDate(value?: string) {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 16)
}

async function remove(item: AdminComponentListItem) {
  const label = item.name || item.code
  try {
    await ElMessageBox.confirm(
      `删除后「${label}」将不再出现在组件文档与后台列表中，同名组件可以重新解析生成。确定删除吗？`,
      '删除组件',
      { type: 'warning', confirmButtonText: '确定删除', cancelButtonText: '取消', confirmButtonClass: 'el-button--danger' },
    )
  } catch {
    return
  }
  busyId.value = item.id
  try {
    await adminApi.deleteComponent(item.id)
    ElMessage.success('组件已删除')
    await load()
  } catch (error) {
    if (!isCancel(error)) ElMessage.error(errorMessage(error, '删除失败'))
  } finally {
    busyId.value = undefined
  }
}

onMounted(load)
</script>

<template>
  <div class="admin-page components-admin-page">
    <header class="admin-page-head">
      <div>
        <div class="breadcrumb"><span>后台管理</span> / <b>组件管理</b></div>
        <h1>组件管理</h1>
        <p>统一管理权限范围内的已发布组件与待发布草稿，支持快速编辑、预览与下线删除。</p>
      </div>
      <div class="admin-head-actions">
        <RouterLink class="secondary-button" to="/admin/components/ai-import">
          <IconSparkles :size="16" />AI 解析
        </RouterLink>
        <RouterLink class="primary-button" to="/admin/components/create">
          <IconPlus :size="16" />组件录入
        </RouterLink>
      </div>
    </header>

    <form class="admin-filter-bar editor-panel" @submit.prevent="load">
      <label class="admin-filter-keyword">
        <span>关键词</span>
        <span class="admin-input-with-icon">
          <IconSearch :size="16" />
          <input v-model="keyword" name="keyword" placeholder="搜索组件名称或英文编码" />
        </span>
      </label>
      <label class="admin-filter-select">
        <span>发布状态</span>
        <el-select v-model="status" clearable placeholder="全部状态" @change="load">
          <el-option label="已发布" value="PUBLISHED" />
          <el-option label="草稿" value="DRAFT" />
        </el-select>
      </label>
      <button class="primary-button" type="submit" :disabled="loading"><IconSearch :size="15" />查询</button>
      <button class="secondary-button" type="button" :disabled="loading" @click="resetFilters">重置</button>
    </form>

    <section class="editor-panel admin-table-panel" :aria-busy="loading">
      <div class="admin-table-head">
        <div class="admin-table-summary">
          <b>共 {{ items.length }} 个组件</b>
          <span>已发布 {{ publishedCount }} · 草稿 {{ draftCount }}</span>
        </div>
        <button class="secondary-button small-action" type="button" :disabled="loading" @click="load">
          <IconRefresh :size="15" />刷新
        </button>
      </div>

      <div v-if="loadError" class="editor-feedback editor-feedback-error" role="alert">
        {{ loadError }} <button type="button" @click="load">重试</button>
      </div>

      <el-skeleton v-if="loading && !items.length" :rows="6" animated aria-label="正在加载组件列表" />
      <div v-else-if="!loadError" class="admin-table-scroll">
        <table class="enterprise-table admin-list-table">
          <thead>
            <tr>
              <th>组件名称 / 编码</th>
              <th>类型</th>
              <th>分类</th>
              <th>所属系统</th>
              <th>版本号</th>
              <th>状态</th>
              <th>更新时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in items" :key="item.id" :data-component-id="item.id">
              <td>
                <div class="cell-main">{{ item.name || '未命名组件' }}</div>
                <div class="cell-sub mono">{{ item.code }}</div>
              </td>
              <td>
                <span class="type-pill" :class="{ business: item.componentType === 'BUSINESS' }">
                  {{ item.componentType === 'BUSINESS' ? '业务组件' : '基础组件' }}
                </span>
              </td>
              <td :class="{ 'missing-cell': !item.categoryName }">{{ item.categoryName || '未分类' }}</td>
              <td class="muted">{{ item.systemName || '—' }}</td>
              <td class="mono" :class="{ 'missing-cell': !item.versionNo }">{{ item.versionNo || '未填写' }}</td>
              <td>
                <span class="status-pill" :class="item.status === 'PUBLISHED' ? 'published' : 'draft'">
                  <i />{{ item.status === 'PUBLISHED' ? '已发布' : '草稿' }}
                </span>
              </td>
              <td class="muted">{{ formatDate(item.updatedAt) }}</td>
              <td>
                <div class="table-row-actions">
                  <button type="button" @click="router.push(`/admin/components/${item.id}/edit`)">编辑</button>
                  <button type="button" @click="router.push(`/admin/components/${item.id}/preview`)">预览</button>
                  <RouterLink
                    v-if="item.status === 'PUBLISHED'"
                    class="row-link"
                    :to="`/components/${item.code}`"
                  >
                    文档<IconExternalLink :size="13" />
                  </RouterLink>
                  <button
                    type="button"
                    class="danger"
                    :disabled="busyId === item.id"
                    @click="remove(item)"
                  >
                    删除
                  </button>
                </div>
              </td>
            </tr>
            <tr v-if="!items.length">
              <td colspan="8" class="table-empty-cell">
                <IconFileCode :size="24" />
                <p>{{ loading ? '正在加载组件列表…' : '暂无符合条件的组件，点击右上角「组件录入」或「AI 解析」开始维护。' }}</p>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>
