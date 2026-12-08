<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { IconAlertTriangle, IconClockBolt, IconInfoCircle, IconRefresh } from '@tabler/icons-vue'
import { ElMessage } from 'element-plus'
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
const switching = ref(false)
const triggering = ref(false)
let poller: ReturnType<typeof setInterval> | undefined
let lastLogId = 0

function errorMessage(error: unknown, fallback: string) {
  const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
  return message || fallback
}

async function loadSetting() {
  setting.value = await adminApi.autoScanSetting()
}

async function loadLogs() {
  const page = await adminApi.autoScanLogs(pageNo.value, pageSize)
  logs.value = page.records
  total.value = page.total
}

/** 扫描产出的是草稿，且这些草稿没有分类，不会出现在分类管理和组件文档里，需要单独列出来 */
async function loadDrafts() {
  drafts.value = await adminApi.components({ status: 'DRAFT' })
}

async function load() {
  loading.value = true
  try {
    await Promise.all([loadSetting(), loadLogs(), loadDrafts()])
    if (setting.value?.running) startPolling()
  } catch (error) {
    ElMessage.error(errorMessage(error, '自动扫描配置加载失败'))
  } finally {
    loading.value = false
  }
}

function stopPolling() {
  if (!poller) return
  clearInterval(poller)
  poller = undefined
}

/** 扫描在后台线程执行，触发后轮询运行状态，结束后按最新日志说明本次结果 */
function startPolling() {
  if (poller) return
  poller = setInterval(async () => {
    try {
      await loadSetting()
      await loadLogs()
      if (setting.value && !setting.value.running) {
        stopPolling()
        await loadDrafts().catch(() => undefined)
        const feedback = scanFeedback(logs.value, lastLogId)
        if (feedback.type === 'success') {
          ElMessage.success(feedback.message)
        } else {
          ElMessage.warning(feedback.message)
        }
      }
    } catch {
      stopPolling()
    }
  }, 5000)
}

async function toggle(enabled: boolean) {
  switching.value = true
  try {
    setting.value = await adminApi.updateAutoScanSetting(enabled)
    ElMessage.success(enabled ? '定时扫描已启用' : '定时扫描已停用')
  } catch (error) {
    ElMessage.error(errorMessage(error, '开关更新失败'))
    await loadSetting().catch(() => undefined)
  } finally {
    switching.value = false
  }
}

async function run() {
  triggering.value = true
  try {
    // 手动触发会忽略提交号强制重扫，因此一定会产生新的执行记录
    lastLogId = logs.value.reduce((max, item) => Math.max(max, item.id), 0)
    pageNo.value = 1
    const result = await adminApi.runAutoScan()
    if (result.started) {
      ElMessage.success(result.message)
      await loadSetting()
      startPolling()
    } else {
      ElMessage.warning(result.message)
    }
  } catch (error) {
    ElMessage.error(errorMessage(error, '触发扫描失败'))
  } finally {
    triggering.value = false
  }
}

async function goto(page: number) {
  pageNo.value = page
  try {
    await loadLogs()
  } catch (error) {
    ElMessage.error(errorMessage(error, '执行日志加载失败'))
  }
}

onMounted(load)
onBeforeUnmount(stopPolling)
</script>

<template>
  <div class="scan-page admin-page">
    <header class="admin-page-head">
      <div>
        <h1>自动扫描</h1>
        <p>按 import 关系扫描启用仓库并生成组件草稿；先按规则挑出组件候选（页面、示例与测试文件会被跳过），再由模型复核候选并给出组件名。</p>
      </div>
      <button class="primary-button" :disabled="!user.isAdmin || triggering || setting?.running" title="忽略提交号强制重扫，定时任务仍按增量跳过无新提交的仓库" @click="run">
        <IconRefresh :size="18" :class="{ spin: setting?.running }" />{{ setting?.running ? '扫描中…' : '立即扫描一次' }}
      </button>
    </header>

    <section class="scan-help scan-help-info">
      <IconInfoCircle :size="22" />
      <div>
        <strong>自动扫描产出的是草稿</strong>
        <span>草稿默认没有分类，所以不会出现在分类管理和组件文档里；在下方「待发布草稿」打开编辑页补充分类与版本号并发布后，才会进入组件文档。同名组件已存在时按配置的 SKIP 策略跳过，不会覆盖已有数据。</span>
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
        :disabled="!user.isAdmin || loading"
        active-text="启用"
        inactive-text="停用"
        @change="toggle"
      />
    </section>

    <section v-if="setting" class="scan-meta">
      <span><small>调度表达式</small><b>{{ setting.cron }}</b></span>
      <span><small>同名组件</small><b>{{ setting.overwrite === 'OVERWRITE' ? '覆盖草稿' : '跳过不覆盖' }}</b></span>
      <span><small>单仓库上限</small><b>{{ setting.maxComponents }} 个组件 / {{ setting.maxScanResults }} 个候选文件</b></span>
      <span><small>使用模型</small><b>{{ setting.model }}</b></span>
      <span><small>启用仓库</small><b>{{ setting.repositories }} 个</b></span>
    </section>

    <section class="scan-log editor-panel">
      <div class="scan-log-head">
        <div><h2>执行日志</h2><p>每次扫描按仓库记录生成数量与被跳过的非组件文件数量。</p></div>
        <button class="secondary-button" :disabled="loading" @click="load"><IconRefresh :size="16" />刷新</button>
      </div>
      <div class="scan-row header">
        <span>执行时间</span><span>所属系统</span><span>提交号</span><span>状态</span><span>生成</span><span>跳过非组件</span><span>说明 / 失败原因</span>
      </div>
      <div v-for="item in logs" :key="item.id" class="scan-row">
        <span>{{ item.createdAt }}</span>
        <span>{{ item.systemName || '—' }}</span>
        <code>{{ item.commitId ? item.commitId.slice(0, 7) : '—' }}</code>
        <span :class="['scan-status', item.status === 'SUCCESS' ? 'ok' : 'failed']">{{ item.status === 'SUCCESS' ? '成功' : '失败' }}</span>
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
        <div><h2>待发布草稿</h2><p>状态为「草稿」的组件都在这里，自动扫描生成的草稿默认没有分类，需要打开编辑页补充分类与版本号后发布。</p></div>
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
      <div><strong>当前身份只能查看</strong><span>启停定时扫描与手动触发需要管理员权限；维护者可以查看本部门系统的执行日志。</span></div>
    </section>
  </div>
</template>
