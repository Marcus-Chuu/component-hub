<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { IconGitBranch, IconHierarchy2, IconInfoCircle, IconPlus, IconShield, IconStack2 } from '@tabler/icons-vue'
import { ElMessage } from 'element-plus'
import { adminApi, type AdminSystemItem, type RepositoryItem } from '../../api/admin'

const repositories = ref<RepositoryItem[]>([]); const systems = ref<AdminSystemItem[]>([]); const dialogOpen = ref(false); const checking = ref(false)
const form = reactive({ id: undefined as number | undefined, systemId: undefined as number | undefined, repoUrl: '', defaultBranch: 'main', pathAliases: '@=src', enabled: true, remark: '', versionLock: undefined as number | undefined, username: '', accessToken: '', hasAccessToken: false })
const availableSystems = computed(() => systems.value.filter((system) => !repositories.value.some((repo) => repo.systemId === system.id) || system.id === form.systemId))
const icons = [IconStack2, IconShield, IconHierarchy2]

// 只展示登录人有权限维护的系统：管理员拿到全部，维护者只拿到本部门系统
async function load() { const [repositoryData, systemOptions] = await Promise.all([adminApi.repositories(), adminApi.systems()]); repositories.value = repositoryData; systems.value = systemOptions.items }
function openCreate() { Object.assign(form, { id: undefined, systemId: availableSystems.value[0]?.id, repoUrl: '', defaultBranch: 'main', pathAliases: '@=src', enabled: true, remark: '', versionLock: undefined, username: '', accessToken: '', hasAccessToken: false }); dialogOpen.value = true }
function openEdit(item: RepositoryItem) { Object.assign(form, item); form.accessToken = ''; dialogOpen.value = true }
async function save() { try { const result = form.id ? await adminApi.updateRepository(form.id, form) : await adminApi.createRepository(form); ElMessage.success(form.id ? '仓库配置已更新' : '仓库配置已创建'); dialogOpen.value = false; await load(); if (!form.id) form.id = result.id } catch (error: any) { ElMessage.error(error.response?.data?.message || '保存失败') } }
async function check() { if (!form.id) { ElMessage.info('请先保存配置后再检测连接'); return } checking.value = true; try { const result = await adminApi.checkRepository(form.id); (result.available ? ElMessage.success : ElMessage.error)(result.message) } finally { checking.value = false } }
onMounted(load)
</script>

<template>
  <div class="repo-page admin-page">
    <header class="admin-page-head repo-page-head"><div><h1>系统仓库配置</h1><p>维护系统与 Git 仓库的映射，为 AI 组件解析提供更准确的代码来源与分析上下文。</p></div><button class="primary-button repo-add-button" @click="openCreate"><IconPlus :size="20" />新增配置</button></header>
    <section class="repo-table editor-panel">
      <div class="repo-row header"><span>所属系统</span><span>Git 仓库地址</span><span>默认分支</span><span>路径别名</span><span>状态</span><span>操作</span></div>
      <div v-for="(item,index) in repositories" :key="item.id" class="repo-row"><div class="repo-system"><span :class="['repo-system-icon', ['blue','green','purple'][index%3]]"><component :is="icons[index%3]" :size="22" /></span><strong>{{ item.systemName }}</strong></div><span class="repo-url" :title="item.repoUrl">{{ item.repoUrl }}</span><code>{{ item.defaultBranch }}</code><span class="repo-alias">{{ item.pathAliases || '—' }}</span><span :class="['repo-status', item.enabled ? 'enabled' : 'disabled']">{{ item.enabled ? '已启用' : '已停用' }}</span><button @click="openEdit(item)">编辑</button></div>
      <div v-if="!repositories.length" class="repo-empty"><IconGitBranch :size="30" /><h2>尚未配置系统仓库</h2><p>新增仓库后，AI 解析会优先读取仓库上下文；未配置时仍可使用单文件上传。</p><button class="primary-button" @click="openCreate"><IconPlus :size="17" />新增第一条配置</button></div>
    </section>
    <section class="repo-help"><IconInfoCircle :size="24" /><div><strong>仓库不可用时如何处理？</strong><span>AI 解析页会优先提示检查配置，并允许维护者明确切换到单文件上传兜底。</span></div></section>

    <el-dialog v-model="dialogOpen" :title="form.id ? '编辑仓库配置' : '新增仓库配置'" width="620px" class="repository-dialog">
      <div class="dialog-form"><label>所属系统<el-select v-model="form.systemId" :disabled="Boolean(form.id)"><el-option v-for="item in availableSystems" :key="item.id" :label="item.name" :value="item.id" /></el-select></label><label class="wide">Git 仓库地址<input v-model="form.repoUrl" placeholder="https://git.company.local/team/repo.git" /></label><label>默认分支<input v-model="form.defaultBranch" /></label><label>路径别名<input v-model="form.pathAliases" placeholder="@=src, ~=src/components" /></label><label>认证用户名<input v-model="form.username" placeholder="内网 Git 账号（可留空）" /></label><label>访问令牌<input v-model="form.accessToken" type="password" :placeholder="form.hasAccessToken ? '已配置，留空保持不变' : '个人访问令牌（Personal Access Token）'" /></label><label class="wide">备注<textarea v-model="form.remark" rows="3" /></label><label class="switch-field"><el-switch v-model="form.enabled" /><span>{{ form.enabled ? '已启用' : '已停用' }}</span></label></div>
      <template #footer><button v-if="form.id" class="secondary-button" :disabled="checking" @click="check">{{ checking ? '检测中…' : '检测连接' }}</button><span class="dialog-spacer" /><button class="secondary-button" @click="dialogOpen=false">取消</button><button class="primary-button" @click="save">保存配置</button></template>
    </el-dialog>
  </div>
</template>
