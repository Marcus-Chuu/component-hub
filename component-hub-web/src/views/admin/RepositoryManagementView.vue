<script setup lang="ts">
import { isCancel } from 'axios'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { IconGitBranch, IconHierarchy2, IconInfoCircle, IconPlus, IconShield, IconStack2 } from '@tabler/icons-vue'
import { ElDialog, ElMessage, ElOption, ElSelect, ElSwitch } from 'element-plus'
import { adminApi, type AdminSystemItem, type RepositoryItem } from '../../api/admin'

const repositories = ref<RepositoryItem[]>([])
const systems = ref<AdminSystemItem[]>([])
const dialogOpen = ref(false)
const checking = ref(false)
const saving = ref(false)
const loadingRepositories = ref(false)
const loadingSystems = ref(false)
const loading = computed(() => loadingRepositories.value || loadingSystems.value)
const repositoryError = ref('')
const systemsError = ref('')
const formError = ref('')
const checkMessage = ref('')
const checkAvailable = ref(false)
const isAdmin = ref(false)
const editingRepository = ref<RepositoryItem>()
const form = reactive({ id: undefined as number | undefined, systemId: undefined as number | undefined, repoUrl: '', defaultBranch: 'main', pathAliases: '@=src', enabled: true, remark: '', versionLock: undefined as number | undefined, username: '', accessToken: '', hasAccessToken: false })
// 检测接口仅接收配置 ID，避免把历史配置的检测结果显示为新凭证的结果。
const connectionChanged = computed(() => {
  const saved = editingRepository.value
  return Boolean(saved && (form.repoUrl.trim() !== saved.repoUrl || form.defaultBranch.trim() !== saved.defaultBranch
    || (form.username ?? '').trim() !== (saved.username ?? '') || form.accessToken.trim()))
})
watch(connectionChanged, () => { checkMessage.value = '' })

const unconfiguredSystems = computed(() => systems.value.filter(system => !repositories.value.some(repo => repo.systemId === system.id)))
const availableSystems = computed(() => {
  if (!form.id) return unconfiguredSystems.value
  const current = systems.value.find(system => system.id === form.systemId)
  if (current) return [current]
  const item = editingRepository.value
  // 停用系统不出现在可新增列表中，但编辑已有配置仍需展示其原名称。
  return item ? [{ id: item.systemId, code: item.systemCode, name: item.systemName,
    departmentId: item.departmentId, departmentName: '' }] : []
})
const emptySystemsMessage = computed(() => {
  if (systemsError.value) return systemsError.value
  if (repositoryError.value) return '仓库列表加载失败，请重试后选择所属系统。'
  if (!systems.value.length) return isAdmin.value
    ? '暂无可用系统，请先在基础选项管理中新增并启用业务系统及所属部门。'
    : '暂无可维护的启用系统，请联系管理员配置或启用本部门的业务系统。'
  return '可维护的系统均已配置仓库，请在列表中编辑已有配置。'
})
const cannotSave = computed(() => saving.value || checking.value || loading.value ||
  !!repositoryError.value || !!systemsError.value || !availableSystems.value.length)
const icons = [IconStack2, IconShield, IconHierarchy2]

function errorMessage(cause: unknown, fallback: string) {
  const error = cause as { response?: { status?: number; data?: { message?: string } }; code?: string; message?: string }
  if (error?.response?.data?.message) return error.response.data.message
  if (error?.response?.status === 401) return '登录状态已失效，请重新登录'
  if (error?.response?.status === 403) return '没有权限执行此操作，请联系管理员'
  if (error?.code === 'ECONNABORTED' || error?.code === 'ETIMEDOUT') return `${fallback}：请求超时，请重试`
  if (error?.code === 'ERR_NETWORK') return `${fallback}：无法连接后端服务，请检查网络或服务状态`
  return error?.message || fallback
}

// 只展示登录人有权限维护的系统：管理员拿到全部，维护者只拿到本部门系统
async function loadRepositories() {
  loadingRepositories.value = true
  repositoryError.value = ''
  try {
    const items = await adminApi.repositories()
    if (!Array.isArray(items)) throw new Error('仓库列表返回数据异常，请重新加载')
    repositories.value = items
  } catch (cause) {
    repositoryError.value = errorMessage(cause, '仓库列表加载失败，请重试')
    if (!isCancel(cause)) ElMessage.error(repositoryError.value)
  } finally { loadingRepositories.value = false }
}

async function loadSystems() {
  loadingSystems.value = true
  systemsError.value = ''
  try {
    const options = await adminApi.systems()
    if (!Array.isArray(options?.items)) throw new Error('所属系统返回数据异常，请重新加载')
    systems.value = options.items
    isAdmin.value = options.admin
  } catch (cause) {
    systemsError.value = errorMessage(cause, '所属系统加载失败，请重试')
    if (!isCancel(cause)) ElMessage.error(systemsError.value)
  } finally { loadingSystems.value = false }
}

async function load() {
  if (loading.value) return
  // 分别处理失败，避免仓库请求异常时丢弃已成功获取的系统选项。
  await Promise.all([loadRepositories(), loadSystems()])
  if (dialogOpen.value && !form.id && !unconfiguredSystems.value.some(system => system.id === form.systemId)) {
    form.systemId = unconfiguredSystems.value[0]?.id
  }
}

function openCreate() {
  editingRepository.value = undefined
  Object.assign(form, { id: undefined, systemId: unconfiguredSystems.value[0]?.id, repoUrl: '',
    defaultBranch: 'main', pathAliases: '@=src', enabled: true, remark: '', versionLock: undefined,
    username: '', accessToken: '', hasAccessToken: false })
  formError.value = ''; checkMessage.value = ''; dialogOpen.value = true
}

function openEdit(item: RepositoryItem) {
  editingRepository.value = item
  Object.assign(form, item)
  form.accessToken = ''
  formError.value = ''; checkMessage.value = ''; dialogOpen.value = true
}

async function save() {
  if (cannotSave.value) return
  formError.value = ''
  if (!form.systemId || !availableSystems.value.some(system => system.id === form.systemId)) {
    formError.value = '请选择所属系统'
  } else if (!form.repoUrl.trim()) {
    formError.value = '请填写 Git 仓库地址'
  } else if (!form.defaultBranch.trim()) {
    formError.value = '请填写默认分支'
  }
  if (formError.value) { ElMessage.error(formError.value); return }
  saving.value = true
  try {
    const payload = { systemId: form.systemId, repoUrl: form.repoUrl.trim(), defaultBranch: form.defaultBranch.trim(),
      pathAliases: form.pathAliases, enabled: form.enabled, remark: form.remark,
      versionLock: form.versionLock, username: form.username, accessToken: form.accessToken }
    if (form.id) await adminApi.updateRepository(form.id, payload)
    else await adminApi.createRepository(payload)
    ElMessage.success(form.id ? '仓库配置已更新' : '仓库配置已创建')
    dialogOpen.value = false
    form.accessToken = ''
    await load()
  } catch (cause) {
    formError.value = errorMessage(cause, '仓库配置保存失败，请重试')
    if (!isCancel(cause)) ElMessage.error(formError.value)
  } finally { saving.value = false }
}

async function check() {
  if (!form.id || checking.value || saving.value || connectionChanged.value) return
  checking.value = true
  checkMessage.value = ''
  checkAvailable.value = false
  try {
    const result = await adminApi.checkRepository(form.id)
    checkAvailable.value = result.available
    checkMessage.value = result.message || (result.available ? '仓库连接正常' : '仓库连接不可用')
    if (result.available) ElMessage.success(checkMessage.value)
    else ElMessage.error(checkMessage.value)
  } catch (cause) {
    checkMessage.value = errorMessage(cause, '仓库连接检测失败，请重试')
    if (!isCancel(cause)) ElMessage.error(checkMessage.value)
  } finally { checking.value = false }
}
onMounted(load)
</script>

<template>
  <div class="repo-page admin-page">
    <header class="admin-page-head repo-page-head"><div><div class="breadcrumb"><span>后台管理</span> / <b>系统仓库配置</b></div><h1>系统仓库配置</h1><p>维护系统与 Git 仓库的映射，为 AI 组件解析提供更准确的代码来源与分析上下文。</p></div><button class="primary-button repo-add-button" :disabled="loading" @click="openCreate"><IconPlus :size="18" />新增配置</button></header>
    <div v-if="repositoryError || systemsError" class="repo-feedback repo-feedback-error" role="alert"><p v-if="repositoryError">{{ repositoryError }}</p><p v-if="systemsError">{{ systemsError }}</p><button class="secondary-button" :disabled="loading" @click="load">重新加载</button></div>
    <p v-if="loading" role="status">正在加载仓库和系统选项…</p>
    <div v-else-if="!repositoryError && !systemsError && !unconfiguredSystems.length" class="repo-feedback"><p>{{ emptySystemsMessage }}</p><RouterLink v-if="isAdmin && !systems.length" to="/admin/options">前往基础选项管理</RouterLink></div>
    <section class="repo-table editor-panel">
      <div class="repo-row header"><span>所属系统</span><span>Git 仓库地址</span><span>默认分支</span><span>路径别名</span><span>状态</span><span>操作</span></div>
      <div v-for="(item,index) in repositories" :key="item.id" class="repo-row"><div class="repo-system"><span :class="['repo-system-icon', ['blue','green','purple'][index%3]]"><component :is="icons[index%3]" :size="22" /></span><strong>{{ item.systemName }}</strong></div><span class="repo-url" :title="item.repoUrl">{{ item.repoUrl }}</span><code>{{ item.defaultBranch }}</code><span class="repo-alias">{{ item.pathAliases || '—' }}</span><span :class="['repo-status', item.enabled ? 'enabled' : 'disabled']">{{ item.enabled ? '已启用' : '已停用' }}</span><button @click="openEdit(item)">编辑</button></div>
      <div v-if="!loadingRepositories && !repositoryError && !repositories.length" class="repo-empty"><IconGitBranch :size="30" /><h2>尚未配置系统仓库</h2><p>新增仓库后，AI 解析会优先读取仓库上下文；未配置时仍可使用单文件上传。</p><button class="primary-button" :disabled="loading" @click="openCreate"><IconPlus :size="17" />新增第一条配置</button></div>
    </section>
    <section class="repo-help"><IconInfoCircle :size="24" /><div><strong>仓库不可用时如何处理？</strong><span>AI 解析页会优先提示检查配置，并允许维护者明确切换到单文件上传兜底。</span></div></section>

    <el-dialog v-model="dialogOpen" :title="form.id ? '编辑仓库配置' : '新增仓库配置'" width="620px" class="repository-dialog" :close-on-click-modal="!saving && !checking" :close-on-press-escape="!saving && !checking" :show-close="!saving && !checking" @closed="form.accessToken = ''">
      <div v-if="repositoryError || systemsError" class="repo-feedback repo-feedback-error" role="alert"><p v-if="repositoryError">{{ repositoryError }}</p><p v-if="systemsError">{{ systemsError }}</p><button class="secondary-button" :disabled="loading" @click="load">重新加载</button></div>
      <div v-else-if="!form.id && !loading && !availableSystems.length" class="repo-feedback" role="status"><p>{{ emptySystemsMessage }}</p><RouterLink v-if="isAdmin && !systems.length" to="/admin/options">前往基础选项管理</RouterLink></div>
      <form id="repository-config-form" class="dialog-form" @submit.prevent="save">
        <label>所属系统<el-select v-model="form.systemId" :disabled="Boolean(form.id) || loading || saving || checking || !availableSystems.length" :loading="loadingSystems" placeholder="请选择所属系统" :no-data-text="emptySystemsMessage"><el-option v-for="item in availableSystems" :key="item.id" :label="item.name || item.code || `系统 ${item.id}`" :value="item.id" /></el-select></label>
        <label class="wide">Git 仓库地址<input v-model="form.repoUrl" name="repoUrl" maxlength="1000" placeholder="https://git.company.local/team/repo.git" /></label>
        <label>默认分支<input v-model="form.defaultBranch" name="defaultBranch" maxlength="255" /></label>
        <label>路径别名<input v-model="form.pathAliases" maxlength="2000" placeholder="@=src, ~=src/components" /></label>
        <label>认证用户名<input v-model="form.username" maxlength="128" autocomplete="off" placeholder="私有仓库建议填写实际 Git 登录名" /></label>
        <label>访问令牌<input v-model="form.accessToken" type="password" maxlength="500" autocomplete="new-password" :placeholder="form.hasAccessToken ? '已配置，留空保持不变' : '个人访问令牌（Personal Access Token）'" /></label>
        <label class="wide">备注<textarea v-model="form.remark" maxlength="1000" rows="3" /></label>
        <label class="switch-field"><el-switch v-model="form.enabled" /><span>{{ form.enabled ? '已启用' : '已停用' }}</span></label>
      </form>
      <p v-if="formError" class="repo-feedback repo-feedback-error" role="alert">{{ formError }}</p>
      <p v-if="connectionChanged" class="repo-feedback" role="status">连接信息已修改。请先保存配置，再重新打开编辑窗口检测连接。</p>
      <p v-else-if="checkMessage" class="repo-feedback" :class="{ 'repo-feedback-error': !checkAvailable }" :role="checkAvailable ? 'status' : 'alert'">{{ checkMessage }}</p>
      <template #footer><button v-if="form.id" class="secondary-button" :disabled="checking || saving || connectionChanged" @click="check">{{ checking ? '检测中…' : '检测连接' }}</button><span class="dialog-spacer" /><button class="secondary-button" :disabled="saving || checking" @click="dialogOpen=false">取消</button><button type="submit" form="repository-config-form" class="primary-button" :disabled="cannotSave">{{ saving ? '保存中…' : '保存配置' }}</button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.repo-feedback { margin: 0 0 16px; padding: 12px 16px; border: 1px solid var(--line-strong); border-radius: 8px; background: var(--surface-subtle); color: var(--text-muted); font-size: 13px; overflow-wrap: anywhere; }
.repo-feedback p { margin: 0 0 8px; }
.repo-feedback p:last-child { margin-bottom: 0; }
.repo-feedback-error { border-color: var(--color-danger-border); background: var(--color-danger-soft); color: var(--color-danger); }
</style>
