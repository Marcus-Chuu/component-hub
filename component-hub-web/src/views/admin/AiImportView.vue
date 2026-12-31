<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { IconAlertCircle, IconCheck, IconClock, IconFileUpload, IconGitBranch, IconRefresh, IconSparkles, IconX } from '@tabler/icons-vue'
import { ElMessage, ElOption, ElProgress, ElSelect } from 'element-plus'
import { aiApi, type AiStatus } from '../../api/ai'
import { adminApi, type AdminSystemItem, type RepositoryItem } from '../../api/admin'
import { useComponentDraftStore } from '../../stores/componentDraft'
import { useAiTask, taskLabel, stageLabel } from '../../composables/useAiTask'

const router = useRouter(); const draftStore = useComponentDraftStore()
const route = useRoute()
const recentTasks = ref<AiStatus[]>([])
const recentError = ref('')
/** 独立读取最近任务，列表失败不影响新任务创建。 */
async function loadRecent() {
  try { recentTasks.value = await aiApi.recent(); recentError.value = '' }
  catch { recentError.value = '最近任务加载失败，请重试' }
}
const systems = ref<AdminSystemItem[]>([]); const repositories = ref<RepositoryItem[]>([]); const sourceMode = ref<'REPOSITORY' | 'FILE'>('FILE'); const file = ref<File | null>(null)
const fileInput = ref<HTMLInputElement>()
const acceptedExtensions = ['vue', 'ts', 'tsx', 'js', 'jsx', 'md', 'txt', 'json', 'doc', 'docx', 'pdf']
const repositoryExtensions = ['vue', 'ts', 'tsx', 'js', 'jsx', 'md', 'txt', 'json']
const allowedExtensions = computed(() => sourceMode.value === 'REPOSITORY' ? repositoryExtensions : acceptedExtensions)
const fileAccept = computed(() => allowedExtensions.value.map((extension) => `.${extension}`).join(','))
const fileSize = computed(() => file.value ? `${(file.value.size / 1024).toFixed(1)} KB` : '')
const modelOptions = ref<Array<{ code: string; name: string }>>([])
const pollBudgetMs = ref(75 * 60 * 1000)
let disposed = false
const { running, taskId, progress, stage, phase, result, error, logs, run, cancel } = useAiTask({
  waitBudgetMs: pollBudgetMs,
  onCreated: id => router.replace({ query: { ...route.query, taskId: String(id) } }),
  onSettled: loadRecent,
})
const form = reactive({ systemId: undefined as number | undefined, componentType: 'BASE', modelName: '', branch: 'main', guidance: '' })
const repository = computed(() => repositories.value.find((item) => item.systemId === form.systemId && item.enabled))
const currentStep = computed(() => result.value ? 3 : running.value ? 2 : 1)
const phases = [
  { title: '排队', codes: ['pending', 'starting'] },
  { title: '读取源码', codes: ['repository-config', 'repository-sync', 'locate-entry', 'dependency-analysis', 'file-upload', 'text-extraction'] },
  { title: '模型生成', codes: ['ai-generation', 'model-queued', 'model-running', 'model-streaming', 'rule-fallback'] },
  { title: '校验结果', codes: ['result-validation'] },
  { title: '完成', codes: ['completed'] },
]
const progressPanel = ref<HTMLElement>()
watch(taskId, id => {
  if (id) progressPanel.value?.scrollIntoView?.({ behavior: 'smooth', block: 'nearest' })
}, { flush: 'post' })
const phaseIndex = computed(() => phases.findIndex(item => item.codes.includes(phase.value)))
const optionErrors = reactive({ systems: '', repositories: '', models: '' })
const optionsLoading = ref(false)

/** 并行读取互不依赖的配置，保留各项错误与已经选中的来源参数。 */
async function loadOptions() {
  if (optionsLoading.value) return
  optionsLoading.value = true
  await Promise.allSettled([
    adminApi.systems().then((data) => {
      systems.value = data.items
      optionErrors.systems = ''
      if (!form.systemId) form.systemId = systems.value[0]?.id
    }).catch(() => { optionErrors.systems = '所属系统加载失败，请重试' }),
    adminApi.repositories().then((data) => {
      repositories.value = data
      optionErrors.repositories = ''
    }).catch(() => { optionErrors.repositories = '仓库配置加载失败，仍可使用单文件上传' }),
    aiApi.config().then((data) => {
      modelOptions.value = data.models
      optionErrors.models = data.models.length ? '' : '未配置可用模型，请联系管理员'
      if (!data.models.some((item) => item.code === form.modelName)) form.modelName = data.defaultModel
      if (typeof data.maxWaitSeconds === 'number' && Number.isFinite(data.maxWaitSeconds) && data.maxWaitSeconds > 0)
        pollBudgetMs.value = Math.min(data.maxWaitSeconds, 24 * 3600) * 1000
    }).catch(() => { optionErrors.models = '模型列表加载失败，请重试' }),
  ])
  chooseSystem()
  optionsLoading.value = false
}

/** 切换系统时采用仓库默认分支，没有可用仓库则切回单文件来源。 */
function chooseSystem() {
  if (repository.value) form.branch = repository.value.defaultBranch || 'main'
  else sourceMode.value = 'FILE'
}
/** 按当前来源模式检查文件类型和大小，不读取或修改文件内容。 */
function fileValidation(selected: File) {
  const extension = selected.name.split('.').pop()?.toLowerCase() ?? ''
  if (!allowedExtensions.value.includes(extension)) return sourceMode.value === 'REPOSITORY'
    ? '仓库解析请选择 Vue / TS / JS / JSON / MD / TXT 文件'
    : '请选择 Vue / TS / JS / 文档文件'
  if (selected.size === 0) return '文件内容为空，请选择有效的组件文件'
  if (selected.size > 10 * 1024 * 1024) return '单文件不能超过 10 MB'
  return ''
}
/** 接收选择结果，取消选择时保留原文件，合法新文件会清除上次解析结果。 */
function pickFile(event: Event) {
  const input = event.target as HTMLInputElement
  const selected = input.files?.[0]
  // 取消文件选择时保留已有文件。
  if (!selected) return
  const validationMessage = fileValidation(selected)
  if (validationMessage) {
    input.value = ''
    ElMessage.error(validationMessage)
    return
  }
  file.value = selected
  error.value = ''
  result.value = null
}
/** 同时清理文件状态与原生输入框，允许再次选择同名文件。 */
function removeFile() {
  file.value = null
  if (fileInput.value) fileInput.value.value = ''
}
/** 校验来源并创建任务，执行、恢复及取消状态由 useAiTask 统一管理。 */
async function start(resumeId?: number, retry = false) {
  if (!resumeId && (optionErrors.models || !form.modelName)) {
    ElMessage.error(optionErrors.models || '请选择解析模型')
    return
  }
  await run(async current => {
    if (resumeId) {
      const created = retry ? await aiApi.retry(resumeId) : { taskId: resumeId }
      const state = await aiApi.status(created.taskId)
      if (current()) {
        form.systemId = state.systemId
        form.componentType = state.componentType || 'BASE'
        form.modelName = state.modelName || form.modelName
      }
      return created
    }
    if (sourceMode.value === 'REPOSITORY' && !form.systemId) throw new Error('请先选择所属系统')
    if (!file.value) throw new Error('请选择要解析的组件文件')
    const message = fileValidation(file.value)
    if (message) throw new Error(message)
    const payload = { ...form, file: file.value }
    if (sourceMode.value === 'FILE') return aiApi.createFile(payload)
    if (!repository.value) {
      sourceMode.value = 'FILE'
      throw new Error('该系统尚未配置可用仓库，请上传单文件兜底')
    }
    return aiApi.createRepositoryUpload({ ...payload, systemId: form.systemId! })
  })
}
/** 将解析结果交给组件编辑页，系统归属随草稿一起传递。 */
function useDraft() { if (!result.value) return; draftStore.useAiDraft(result.value.draft, form.systemId); router.push('/admin/components/create') }
onBeforeUnmount(() => { disposed = true })
onMounted(async () => {
  await Promise.all([loadOptions(), loadRecent()])
  if (disposed) return
  const id = Number(route.query.taskId)
  if (Number.isSafeInteger(id) && id > 0) void start(id)
})
watch(() => route.query.taskId, (value) => {
  const id = Number(value)
  if (Number.isSafeInteger(id) && id > 0 && id !== taskId.value) void start(id)
})
</script>

<template>
  <div class="ai-page admin-page">
    <header class="admin-page-head"><div><div class="breadcrumb"><span>后台管理</span> / <b>AI 组件解析</b></div><h1>AI 组件解析</h1><p>点击上传组件文件即可解析，无需手动输入组件路径；也可切换为仓库解析。</p></div></header>
    <div v-if="Object.values(optionErrors).some(Boolean)" class="editor-panel" role="alert"><p v-for="message in Object.values(optionErrors).filter(Boolean)" :key="message">{{ message }}</p><button type="button" :disabled="optionsLoading || running" @click="loadOptions">重新加载配置</button></div>
    <p v-else-if="!optionsLoading && !systems.length">暂无可选系统，请管理员在基础选项管理中配置。单文件仍可独立解析。</p>
    <details class="editor-panel recent-tasks">
      <summary>我最近的解析 · 最近 {{ recentTasks.length }} 条</summary>
      <div class="recent-tasks-body">
        <div class="panel-title">
          <div><h2>我最近的解析</h2><p>可以离开页面，稍后从任务记录或当前链接继续查看。仓库重试会读取所选分支当前代码。</p></div>
          <button type="button" class="secondary-button small-action" @click="loadRecent">刷新记录</button>
        </div>
        <p v-if="recentError" class="recent-tasks-error" role="alert">{{ recentError }}</p>
        <p v-else-if="!recentTasks.length" class="recent-tasks-empty">暂无解析任务</p>
        <ul v-else class="recent-tasks-list">
          <li v-for="task in recentTasks" :key="task.id">
            <div class="recent-task-main">
              <code>#{{ task.id }}</code>
              <span class="recent-task-path">{{ task.entryPath }}</span>
              <span class="recent-task-status">{{ taskLabel(task.status) }}<template v-if="['PENDING', 'RUNNING'].includes(task.status)"> · {{ stageLabel(task.stage) }} {{ task.progress }}%</template></span>
            </div>
            <div class="recent-task-actions">
              <button type="button" :disabled="running" @click="start(task.id)">查看</button>
              <button v-if="['FAILED', 'CANCELLED'].includes(task.status)" type="button" :disabled="running" @click="start(task.id, true)">重试</button>
            </div>
            <p v-if="task.errorMessage" class="recent-task-error">{{ task.errorMessage }}</p>
          </li>
        </ul>
      </div>
    </details>
    <section class="ai-source-panel editor-panel">
      <ol class="ai-steps"><li v-for="item in [1,2,3]" :key="item" :class="{ active: currentStep >= item }"><span>{{ currentStep > item ? '✓' : item }}</span><b>{{ item === 1 ? '选择解析来源' : item === 2 ? 'AI 解析代码' : '查看结果' }}</b></li></ol>
      <div class="ai-field"><label>所属系统</label><el-select v-model="form.systemId" :disabled="running" @change="chooseSystem"><el-option v-for="item in systems" :key="item.id" :label="item.name" :value="item.id" /></el-select></div>
      <div v-if="repository && sourceMode === 'REPOSITORY'" class="repo-connected"><span><IconCheck :size="17" /></span><div><b>已连接系统仓库</b><p><IconGitBranch :size="14" />{{ repository.repoUrl.split('/').pop() }} <i /> {{ form.branch }} 分支</p></div><button type="button" @click="router.push('/admin/system-repositories')">切换仓库</button></div>
      <div v-else-if="!repository" class="repo-missing"><IconAlertCircle :size="18" /><div><b>当前系统没有可用仓库</b><p>可以直接上传组件文件进行解析。</p></div></div>
    </section>

    <section class="editor-panel ai-locator">
      <div class="panel-title"><div><h2>组件上传</h2><p>{{ sourceMode === 'FILE' ? '选择本地组件文件，AI 将分析文件内容并生成组件文档。单文件解析不包含本地关联依赖。' : '上传所选分支中的组件文件，自动定位仓库入口并分析关联依赖。请确保本地文件内容与该分支一致。' }}</p></div><div class="mode-switch"><button type="button" :class="{ active: sourceMode === 'FILE' }" :disabled="running" @click="sourceMode='FILE'"><IconFileUpload :size="15" />单文件上传</button><button type="button" :class="{ active: sourceMode === 'REPOSITORY' }" :disabled="running || !repository" @click="sourceMode='REPOSITORY'"><IconGitBranch :size="15" />仓库解析</button></div></div>
      <div class="ai-form-grid">
        <label>组件类型<el-select v-model="form.componentType" :disabled="running" popper-class="ai-form-select-popper"><el-option label="基础组件" value="BASE" /><el-option label="业务组件" value="BUSINESS" /></el-select></label>
        <label>解析模型<el-select v-model="form.modelName" :disabled="running" placeholder="请选择模型" popper-class="ai-form-select-popper"><el-option v-for="item in modelOptions" :key="item.code" :label="item.name" :value="item.code" /></el-select></label>
        <label v-if="sourceMode === 'REPOSITORY'">分支<input v-model="form.branch" :disabled="running" /></label>
        <div class="wide ai-upload-field"><span id="ai-component-file-label">组件文件</span><label class="file-drop" :class="{ 'is-disabled': running }"><IconFileUpload :size="24" /><b>{{ file?.name || '点击上传组件文件' }}</b><span>{{ file ? `${fileSize} · 点击重新选择` : sourceMode === 'REPOSITORY' ? '支持 Vue / TS / JS / JSON / MD / TXT 文件，单文件不超过 10 MB' : '支持 Vue / TS / JS / 文档文件，单文件不超过 10 MB' }}</span><input ref="fileInput" type="file" :accept="fileAccept" :disabled="running" aria-labelledby="ai-component-file-label" @change="pickFile" /></label><button v-if="file" type="button" class="ai-remove-file" :disabled="running" @click="removeFile"><IconX :size="14" />移除文件</button></div>
        <label class="wide">补充说明<textarea v-model="form.guidance" :disabled="running" rows="3" placeholder="可补充组件用途、重点说明范围或特殊工程约定" /></label>
      </div>
      <div class="ai-actions"><button v-if="running" class="secondary-button" @click="cancel">取消任务</button><button class="primary-button" :disabled="running || optionsLoading || !!optionErrors.models" @click="start()"><IconRefresh v-if="running" class="spin" :size="17" /><IconSparkles v-else :size="17" />{{ running ? '正在解析' : error ? '新建解析' : '开始解析' }}</button></div>
    </section>

    <section v-if="running || result || error" ref="progressPanel" class="editor-panel ai-progress-panel">
      <ol v-if="!error && phaseIndex >= 0" class="task-phases" aria-label="解析进度">
        <li v-for="(item, i) in phases" :key="item.title" :aria-current="i === phaseIndex ? 'step' : undefined" :class="{ done: i < phaseIndex }">
          <IconCheck v-if="i < phaseIndex" :size="14" />{{ item.title }}
        </li>
      </ol>
      <div class="progress-head" aria-live="polite"><div><h2>{{ result ? '解析结果' : error ? '解析未完成' : 'AI 正在解析' }}</h2><p>{{ result ? `已生成 ${result.draft.props.length} 个属性、${result.draft.events.length} 个事件、${result.draft.slots.length} 个插槽、${result.draft.methods.length} 个方法和 ${result.draft.examples.length} 个示例` : error || stage }}</p></div><strong>{{ progress }}%</strong></div>
      <el-progress :show-text="false" :percentage="progress" :status="error ? 'exception' : result ? 'success' : undefined" />
      <div v-if="result" class="ai-result-card"><div><span :class="['mode-badge', result.generationMode === 'RULE_FALLBACK' ? 'warning' : 'success']">{{ result.generationMode === 'RULE_FALLBACK' ? '规则兜底' : result.modelName }}</span><h3>{{ result.draft.name }} <small>{{ result.draft.code }}</small></h3><p>{{ result.draft.summary }}</p><ul v-if="result.warnings.length"><li v-for="warning in result.warnings" :key="warning">{{ warning }}</li></ul></div><button class="primary-button" @click="useDraft">带入组件录入</button></div>
      <div v-else-if="logs.length" class="progress-logs"><span v-for="(item,index) in logs.slice(-5)" :key="index"><IconClock :size="14" />{{ item }}</span></div>
    </section>
    <p class="last-run"><IconClock :size="15" />解析完成后点击“带入组件录入”，复核内容并保存草稿。</p>
  </div>
</template>
