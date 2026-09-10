<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { IconAlertCircle, IconCheck, IconClock, IconFileUpload, IconGitBranch, IconRefresh, IconSparkles } from '@tabler/icons-vue'
import { ElMessage } from 'element-plus'
import { aiApi, type AiResult } from '../../api/ai'
import { adminApi, type AdminSystemItem, type RepositoryItem } from '../../api/admin'
import { useComponentDraftStore } from '../../stores/componentDraft'

const router = useRouter(); const draftStore = useComponentDraftStore()
const systems = ref<AdminSystemItem[]>([]); const repositories = ref<RepositoryItem[]>([]); const sourceMode = ref<'REPOSITORY' | 'FILE'>('REPOSITORY'); const file = ref<File | null>(null)
const modelOptions = ref<Array<{ code: string; name: string }>>([])
const running = ref(false); const taskId = ref<number>(); const progress = ref(0); const stage = ref('等待开始'); const result = ref<AiResult | null>(null); const error = ref(''); const logs = ref<string[]>([])
const form = reactive({ systemId: undefined as number | undefined, componentType: 'BASE', modelName: '', branch: 'main', entryPath: 'src/components/Button/index.vue', guidance: '' })
const repository = computed(() => repositories.value.find((item) => item.systemId === form.systemId && item.enabled))
const currentStep = computed(() => result.value ? 3 : running.value ? 2 : 1)

function chooseSystem() {
  if (repository.value) { sourceMode.value = 'REPOSITORY'; form.branch = repository.value.defaultBranch || 'main' }
  else sourceMode.value = 'FILE'
}
function pickFile(event: Event) { file.value = (event.target as HTMLInputElement).files?.[0] ?? null }
async function poll(id: number) {
  for (let index = 0; index < 65; index++) {
    const state = await aiApi.status(id); progress.value = state.progress; stage.value = state.stage
    if (state.status === 'COMPLETED') return
    if (state.status === 'FAILED' || state.status === 'CANCELLED') throw new Error(state.errorMessage || state.errorCode || '解析任务失败')
    await new Promise((resolve) => setTimeout(resolve, 2500))
  }
  throw new Error('解析超时，请稍后在任务记录中查看')
}
async function start() {
  error.value = ''; result.value = null; logs.value = []; running.value = true; progress.value = 4; stage.value = '创建解析任务'
  try {
    if (!form.systemId) throw new Error('请先选择所属系统')
    if (!form.modelName) throw new Error('请先选择解析模型')
    let created
    if (sourceMode.value === 'REPOSITORY') {
      if (!repository.value) { sourceMode.value = 'FILE'; throw new Error('该系统尚未配置可用仓库，请上传单文件兜底') }
      if (!form.entryPath.trim()) throw new Error('请输入组件路径')
      created = await aiApi.createRepository({ systemId: form.systemId, componentType: form.componentType, modelName: form.modelName, branch: form.branch, entryPath: form.entryPath, guidance: form.guidance })
    } else {
      if (!file.value) throw new Error('请选择要解析的组件文件')
      created = await aiApi.createFile({ systemId: form.systemId, componentType: form.componentType, modelName: form.modelName, guidance: form.guidance, file: file.value })
    }
    taskId.value = created.taskId
    try {
      await aiApi.stream(created.taskId, (event) => { progress.value = event.progress; stage.value = event.message || event.stage; if (event.type !== 'heartbeat') logs.value.push(event.message) })
    } catch { await poll(created.taskId) }
    const finalState = await aiApi.status(created.taskId)
    if (finalState.status === 'FAILED' || finalState.status === 'CANCELLED') throw new Error(finalState.errorMessage || finalState.errorCode || '解析任务失败')
    result.value = await aiApi.result(created.taskId); progress.value = 100; stage.value = '解析完成'
    ElMessage.success(result.value.generationMode === 'RULE_FALLBACK' ? '规则兜底解析完成，请重点人工检查' : 'AI 解析完成')
  } catch (cause: any) {
    const apiMessage = cause.response?.data?.message
    const apiCode = cause.response?.data?.code
    error.value = apiCode ? `[${apiCode}] ${apiMessage || cause.message || '解析失败'}` : (apiMessage || cause.message || '解析失败')
    ElMessage.error(error.value)
  }
  finally { running.value = false }
}
function useDraft() { if (!result.value) return; draftStore.useAiDraft(result.value.draft, form.systemId); router.push('/admin/components/create') }
async function cancel() { if (taskId.value) await aiApi.cancel(taskId.value); running.value = false; stage.value = '已取消' }
onMounted(async () => {
  const [systemOptions, repositoryData, aiConfig] = await Promise.all([adminApi.systems(), adminApi.repositories(), aiApi.config()])
  systems.value = systemOptions.items; repositories.value = repositoryData; modelOptions.value = aiConfig.models
  form.systemId = systems.value[0]?.id; form.modelName = aiConfig.defaultModel; chooseSystem()
})
</script>

<template>
  <div class="ai-page admin-page">
    <header class="admin-page-head"><div><h1>AI 组件解析</h1><p>优先读取系统仓库依赖上下文，没有可用仓库时可使用文件上传兜底。</p></div></header>
    <section class="ai-source-panel editor-panel">
      <ol class="ai-steps"><li v-for="item in [1,2,3]" :key="item" :class="{ active: currentStep >= item }"><span>{{ currentStep > item ? '✓' : item }}</span><b>{{ item === 1 ? '选择解析来源' : item === 2 ? 'AI 解析代码' : '查看结果' }}</b></li></ol>
      <div class="ai-field"><label>所属系统</label><el-select v-model="form.systemId" @change="chooseSystem"><el-option v-for="item in systems" :key="item.id" :label="item.name" :value="item.id" /></el-select></div>
      <div v-if="repository && sourceMode === 'REPOSITORY'" class="repo-connected"><span><IconCheck :size="17" /></span><div><b>已连接系统仓库</b><p><IconGitBranch :size="14" />{{ repository.repoUrl.split('/').pop() }} <i /> {{ form.branch }} 分支</p></div><button type="button" @click="router.push('/admin/system-repositories')">切换仓库</button></div>
      <div v-else class="repo-missing"><IconAlertCircle :size="18" /><div><b>当前系统没有可用仓库</b><p>已自动切换为单文件上传模式，解析仍可继续。</p></div></div>
    </section>

    <section class="editor-panel ai-locator">
      <div class="panel-title"><div><h2>组件定位</h2><p>输入组件入口信息，AI 将自动分析组件结构和依赖关系。</p></div><div class="mode-switch"><button :class="{ active: sourceMode === 'REPOSITORY' }" :disabled="!repository" @click="sourceMode='REPOSITORY'"><IconGitBranch :size="15" />仓库解析</button><button :class="{ active: sourceMode === 'FILE' }" @click="sourceMode='FILE'"><IconFileUpload :size="15" />单文件上传</button></div></div>
      <div class="ai-form-grid">
        <label>组件类型<el-select v-model="form.componentType" popper-class="ai-form-select-popper"><el-option label="基础组件" value="BASE" /><el-option label="业务组件" value="BUSINESS" /></el-select></label>
        <label>解析模型<el-select v-model="form.modelName" placeholder="请选择模型" popper-class="ai-form-select-popper"><el-option v-for="item in modelOptions" :key="item.code" :label="item.name" :value="item.code" /></el-select></label>
        <label v-if="sourceMode === 'REPOSITORY'">分支<input v-model="form.branch" /></label>
        <label v-if="sourceMode === 'REPOSITORY'" class="wide">组件路径<input v-model="form.entryPath" placeholder="src/components/Button/index.vue" /></label>
        <label v-else class="wide">组件文件<label class="file-drop"><IconFileUpload :size="24" /><b>{{ file?.name || '选择 Vue / TS / JS / 文档文件' }}</b><span>单文件不超过 10 MB</span><input type="file" accept=".vue,.ts,.tsx,.js,.jsx,.md,.txt,.json,.doc,.docx,.pdf" @change="pickFile" /></label></label>
        <label class="wide">补充说明<textarea v-model="form.guidance" rows="3" placeholder="可补充组件用途、重点说明范围或特殊工程约定" /></label>
      </div>
      <div class="ai-actions"><button v-if="running" class="secondary-button" @click="cancel">取消任务</button><button class="primary-button" :disabled="running" @click="start"><IconRefresh v-if="running" class="spin" :size="17" /><IconSparkles v-else :size="17" />{{ running ? '正在解析' : error ? '重新解析' : '开始解析' }}</button></div>
    </section>

    <section v-if="running || result || error" class="editor-panel ai-progress-panel">
      <div class="progress-head"><div><h2>{{ result ? '解析结果' : error ? '解析未完成' : 'AI 正在解析' }}</h2><p>{{ result ? `已生成 ${result.draft.props.length} 个属性、${result.draft.events.length} 个事件、${result.draft.slots.length} 个插槽、${result.draft.methods.length} 个方法和 ${result.draft.examples.length} 个示例` : error || stage }}</p></div><strong>{{ progress }}%</strong></div>
      <el-progress :percentage="progress" :status="error ? 'exception' : result ? 'success' : undefined" />
      <div v-if="result" class="ai-result-card"><div><span :class="['mode-badge', result.generationMode === 'RULE_FALLBACK' ? 'warning' : 'success']">{{ result.generationMode === 'RULE_FALLBACK' ? '规则兜底' : result.modelName }}</span><h3>{{ result.draft.name }} <small>{{ result.draft.code }}</small></h3><p>{{ result.draft.summary }}</p><ul v-if="result.warnings.length"><li v-for="warning in result.warnings" :key="warning">{{ warning }}</li></ul></div><button class="primary-button" @click="useDraft">带入组件录入</button></div>
      <div v-else-if="logs.length" class="progress-logs"><span v-for="(item,index) in logs.slice(-5)" :key="index"><IconClock :size="14" />{{ item }}</span></div>
    </section>
    <p class="last-run"><IconClock :size="15" />解析结果会保存为可编辑草稿，发布前请人工检查全部字段。</p>
  </div>
</template>
