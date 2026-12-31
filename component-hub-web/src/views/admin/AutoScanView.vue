<script setup lang="ts">
import { isCancel } from 'axios'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { IconAlertTriangle, IconClockBolt, IconInfoCircle, IconRefresh, IconReplace } from '@tabler/icons-vue'
import { ElMessage, ElSwitch } from 'element-plus'
import { adminApi, type AdminComponentListItem, type AutoScanLog, type AutoScanSetting } from '../../api/admin'
import { useUserStore } from '../../stores/user'
import { scanFeedback } from './autoScanFeedback'

const user = useUserStore()
const setting = ref<AutoScanSetting>()
const logs = ref<AutoScanLog[]>([])
const drafts = ref<AdminComponentListItem[]>([])
const total = ref(0)
const pageNo = ref(1)
const pageSize = 10
const loading = ref(false)
const loadError = ref('')
const switching = ref(false)
const triggering = ref(false)
const savingPolicy = ref(false)
const policyError = ref('')
const busy = computed(() => loading.value || switching.value || savingPolicy.value || triggering.value)
const statuses: Record<string, string> = { SUCCESS: '成功', FAILED: '失败', SKIPPED: '已跳过' }
let poller: ReturnType<typeof setTimeout> | undefined
let disposed = false
let activeRun: { lastId: number; repositories: number } | undefined

function errorMessage(error: unknown, fallback: string) {
  const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
  return message || fallback
}

async function loadSetting() {
  setting.value = await adminApi.autoScanSetting()
}

async function loadLogs() {
  const requested = pageNo.value
  const page = await adminApi.autoScanLogs(requested, pageSize)
  if (pageNo.value !== requested) return
  logs.value = page.records
  total.value = page.total
}

async function loadDrafts() {
  drafts.value = await adminApi.components({ status: 'DRAFT' })
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    await Promise.all([loadSetting(), loadLogs(), loadDrafts()])
    if (setting.value?.running) startPolling()
  } catch (error) {
    loadError.value = errorMessage(error, '自动扫描配置加载失败')
  } finally {
    loading.value = false
  }
}

// 日志按 ID 倒序。独立读取本轮记录，用户在页面上翻页不会改变汇总范围。
async function loadRunLogs(lastId: number) {
  const rows: AutoScanLog[] = []
  for (let page = 1; ; page++) {
    const { records, total, pageSize } = await adminApi.autoScanLogs(page, 100)
    rows.push(...records)
    if (!records.length || records.some(item => item.id <= lastId) || page * pageSize >= total) return rows
  }
}

/** 上一轮请求完成后再安排下次轮询，避免内网请求慢时重复弹出结果。 */
function startPolling() {
  if (poller || disposed) return
  poller = setTimeout(async () => {
    try {
      await loadSetting()
      await loadLogs()
      if (disposed) return
      if (!setting.value?.running) {
        const run = activeRun
        activeRun = undefined
        const feedback = run ? scanFeedback(await loadRunLogs(run.lastId), run.lastId, run.repositories) : undefined
        if (disposed) return
        if (feedback) ElMessage[feedback.type](feedback.message)
        else ElMessage.info('扫描已结束，请查看执行日志。')
        await loadDrafts()
      }
      poller = undefined
      if (setting.value?.running) startPolling()
    } catch (error) {
      poller = undefined
      if (!isCancel(error)) loadError.value = errorMessage(error, '扫描结果刷新失败，请重试')
    }
  }, 5000)
}

async function toggleOverwrite(enabled: boolean) {
  savingPolicy.value = true
  policyError.value = ''
  try {
    setting.value = await adminApi.updateAutoScanOverwrite(enabled ? 'OVERWRITE' : 'SKIP')
    ElMessage.success(enabled ? '下次扫描将覆盖符合条件的自动草稿' : '下次扫描将跳过已有组件')
  } catch (error) {
    if (!isCancel(error)) policyError.value = errorMessage(error, '覆盖策略保存失败，请刷新后重试')
    await loadSetting().catch(() => undefined)
  } finally {
    savingPolicy.value = false
  }
}

async function toggle(enabled: boolean) {
  switching.value = true
  try {
    setting.value = await adminApi.updateAutoScanSetting(enabled)
    ElMessage.success(enabled ? '定时扫描已启用' : '定时扫描已停用')
  } catch (error) {
    if (!isCancel(error)) ElMessage.error(errorMessage(error, '开关更新失败'))
    await loadSetting().catch(() => undefined)
  } finally {
    switching.value = false
  }
}

async function run() {
  triggering.value = true
  try {
    const { records } = await adminApi.autoScanLogs(1, 1)
    const lastId = records[0]?.id ?? 0
    const result = await adminApi.runAutoScan()
    if (result.started) {
      activeRun = { lastId, repositories: setting.value?.repositories ?? 0 }
      pageNo.value = 1
      if (setting.value) setting.value = { ...setting.value, running: true }
      ElMessage.success(result.message)
      startPolling()
    } else {
      ElMessage.warning(result.message)
      await loadSetting()
      if (setting.value?.running) startPolling()
    }
  } catch (error) {
    if (!isCancel(error)) ElMessage.error(errorMessage(error, '触发扫描失败'))
  } finally {
    triggering.value = false
  }
}

async function goto(page: number) {
  pageNo.value = page
  try {
    await loadLogs()
  } catch (error) {
    if (!isCancel(error)) ElMessage.error(errorMessage(error, '执行日志加载失败'))
  }
}

onMounted(load)
onBeforeUnmount(() => {
  disposed = true
  clearTimeout(poller)
})
</script>

<template>
  <div class="scan-page admin-page">
    <header class="admin-page-head">
      <div>
        <div class="breadcrumb"><span>后台管理</span> / <b>自动扫描</b></div>
        <h1>自动扫描</h1>
        <p>按 import 关系扫描启用仓库并生成组件草稿；先按规则挑出组件候选（页面、示例与测试文件会被跳过），再由模型复核候选并给出组件名。</p>
      </div>
      <button class="primary-button" :disabled="!user.isAdmin || busy || !setting || setting.running || !setting.repositories" title="忽略提交号强制重扫，定时任务仍按增量跳过无新提交的仓库" @click="run">
        <IconRefresh :size="18" :class="{ spin: setting?.running }" />{{ setting?.running ? '扫描中…' : '立即扫描一次' }}
      </button>
    </header>
    <div v-if="loadError" role="alert" class="admin-error">{{ loadError }} <button @click="load">重试</button></div>

    <section class="scan-help scan-help-info">
      <IconInfoCircle :size="22" />
      <div>
        <strong>自动扫描产出的是草稿</strong>
        <span>在下方「待发布草稿」打开组件，核对分类、版本号和预览效果，发布后即可在组件文档中查看。</span>
      </div>
    </section>

    <section v-if="setting" class="scan-switch editor-panel">
      <div class="scan-switch-copy">
        <span :class="['scan-switch-icon', setting.enabled ? 'on' : 'off']"><IconClockBolt :size="24" /></span>
        <div>
          <h2>定时扫描{{ setting.enabled ? '已启用' : '已停用' }}</h2>
          <p v-if="setting.enabled">按 <code>{{ setting.cron }}</code> 周期扫描 {{ setting.repositories }} 个启用仓库，只处理有新提交的仓库。</p>
          <p v-else>定时任务不会执行；需要时可用右上角「立即扫描一次」手动触发。</p>
        </div>
      </div>
      <el-switch
        :model-value="setting.enabled"
        :loading="switching"
        :disabled="!user.isAdmin || busy"
        aria-label="定时扫描"
        active-text="启用"
        inactive-text="停用"
        @change="toggle($event === true)"
      />
    </section>

    <section v-if="setting" class="scan-switch scan-overwrite editor-panel">
      <div class="scan-switch-copy">
        <span :class="['scan-switch-icon', setting.overwrite === 'OVERWRITE' ? 'on' : 'off']"><IconReplace :size="24" /></span>
        <div>
          <h2>覆盖已扫描组件</h2>
          <p>关闭时跳过已有组件。开启后只更新同系统、同编码、从未发布且未经人工修改的自动草稿，并递增版本号。</p>
          <p>定时扫描仍跳过无新提交的仓库。要重新处理相同提交，请点击「立即扫描一次」。</p>
          <p v-if="policyError" role="alert" class="scan-policy-error">{{ policyError }}</p>
        </div>
      </div>
      <el-switch
        :model-value="setting.overwrite === 'OVERWRITE'"
        :loading="savingPolicy"
        :disabled="!user.isAdmin || busy || setting.running"
        aria-label="覆盖已扫描组件"
        active-text="覆盖"
        inactive-text="跳过"
        @change="toggleOverwrite($event === true)"
      />
    </section>

    <section v-if="setting" class="scan-meta">
      <span><small>调度表达式</small><b>{{ setting.cron }}</b></span>
      <span><small>已有组件</small><b>{{ setting.overwrite === 'OVERWRITE' ? '覆盖草稿' : '跳过不覆盖' }}</b></span>
      <span><small>单仓库上限</small><b>{{ setting.maxComponents }} 个组件 / {{ setting.maxScanResults }} 个候选文件</b></span>
      <span><small>使用模型</small><b>{{ setting.model }}</b></span>
      <span><small>启用仓库</small><b>{{ setting.repositories }} 个</b></span>
    </section>

    <section class="scan-log editor-panel">
      <div class="scan-log-head">
        <div><h2>执行日志</h2><p>每个仓库单独记录结果。单个仓库失败后继续扫描其他仓库。</p></div>
        <button class="secondary-button" :disabled="busy" @click="load"><IconRefresh :size="16" />刷新</button>
      </div>
      <div class="scan-row header">
        <span>执行时间</span><span>所属系统</span><span>提交号</span><span>状态</span><span>生成</span><span>跳过非组件</span><span>说明 / 失败原因</span>
      </div>
      <div v-for="item in logs" :key="item.id" class="scan-row">
        <span>{{ item.createdAt }}</span>
        <span>{{ item.systemName || '—' }}</span>
        <code>{{ item.commitId ? item.commitId.slice(0, 7) : '—' }}</code>
        <span :class="['scan-status', item.status]">{{ statuses[item.status] || item.status }}</span>
        <span>{{ item.componentCount }}</span>
        <span>{{ item.skippedCount }}</span>
        <span class="scan-error" :title="item.errorMessage || ''">{{ item.errorMessage || '—' }}</span>
      </div>
      <div v-if="!logs.length" class="scan-empty">
        <IconInfoCircle :size="26" />
        <p>还没有扫描记录。点击右上角「立即扫描一次」可以立即验证配置是否生效。</p>
      </div>
      <div v-if="total > pageSize" class="scan-pager">
        <button class="secondary-button" :disabled="pageNo <= 1" @click="goto(pageNo - 1)">上一页</button>
        <span>第 {{ pageNo }} 页 · 共 {{ total }} 条</span>
        <button class="secondary-button" :disabled="pageNo * pageSize >= total" @click="goto(pageNo + 1)">下一页</button>
      </div>
    </section>

    <section class="scan-log editor-panel scan-drafts">
      <div class="scan-log-head">
        <div><h2>待发布草稿</h2><p>这里列出所有待发布的草稿，请在发布前补齐分类与版本号。</p></div>
        <span class="scan-drafts-count">{{ drafts.length }} 个</span>
      </div>
      <div class="scan-row scan-draft-row header">
        <span>组件名称</span><span>编码</span><span>所属系统</span><span>分类</span><span>版本号</span><span>所属部门</span><span>操作</span>
      </div>
      <div v-for="item in drafts" :key="item.id" class="scan-row scan-draft-row">
        <span class="scan-draft-name">{{ item.name }}</span>
        <code>{{ item.code }}</code>
        <span>{{ item.systemName || '—' }}</span>
        <span :class="{ 'scan-missing': !item.categoryName }">{{ item.categoryName || '未分类（发布前必填）' }}</span>
        <span :class="{ 'scan-missing': !item.versionNo }">{{ item.versionNo || '未填写' }}</span>
        <span>{{ item.departmentName || '—' }}</span>
        <RouterLink class="scan-draft-link" :to="`/admin/components/${item.id}/edit`">编辑 / 发布</RouterLink>
      </div>
      <div v-if="!drafts.length" class="scan-empty">
        <IconInfoCircle :size="26" />
        <p>当前没有待发布的草稿。</p>
      </div>
    </section>

    <section v-if="setting && !user.isAdmin" class="scan-help scan-help-warn">
      <IconAlertTriangle :size="22" />
      <div><strong>当前身份只能查看</strong><span>启停定时扫描、修改覆盖策略和手动触发需要管理员权限；维护者可以查看本部门系统的执行日志。</span></div>
    </section>
  </div>
</template>
