<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { isCancel } from 'axios'
import { ElInputNumber, ElMessage, ElSwitch } from 'element-plus'
import { IconCheck, IconRefresh, IconServer } from '@tabler/icons-vue'
import { previewSettingsApi, type PreviewSettings, type PreviewOptions } from '../../api/previewSettings'

const settings = ref<PreviewSettings>()
const form = ref<PreviewOptions>()
const busy = ref(false)
const error = ref('')
const dirty = computed(() => JSON.stringify(settings.value?.options) !== JSON.stringify(form.value))

async function run(action: 'load' | 'save' | 'retry') {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (action === 'retry') {
      await previewSettingsApi.retry()
      ElMessage.success('已清除失败记录，可重新解析组件')
      return
    }
    const result = action === 'save' ? await previewSettingsApi.save(form.value!) : await previewSettingsApi.read()
    settings.value = result
    form.value = { ...result.options }
    if (action === 'save') ElMessage.success('已保存，下次构建生效')
  } catch (cause) {
    if (!isCancel(cause)) error.value = (cause as { response?: { data?: { message?: string } } }).response?.data?.message || '预览设置请求失败，请重试'
  } finally {
    busy.value = false
  }
}
onMounted(() => run('load'))
</script>

<template>
  <div class="admin-page preview-settings">
    <header class="admin-page-head">
      <div>
        <div class="breadcrumb"><span>后台管理</span> / <b>系统配置</b></div>
        <h1>预览设置</h1>
        <p>统一配置 Vue 2、Vue 3 和 React 的预览构建。设置保存在当前服务器，下一次解析时生效。</p>
      </div>
    </header>
    <div v-if="error" class="admin-error" role="alert">{{ error }} <button v-if="!settings" @click="run('load')">重试</button></div>
    <form v-if="settings && form" @submit.prevent="run('save')">
      <section class="editor-panel">
        <h2><IconServer :size="19" />构建环境</h2>
        <div class="environment">
          <span>服务端构建<b>{{ settings.trusted ? '已启用' : '未启用' }}</b></span>
          <span>自动安装<b>{{ settings.installing ? '已启用' : '已关闭' }}</b></span>
          <span>锁文件策略<b>{{ settings.strict ? '严格' : '兼容' }}</b></span>
          <span>独立编译工具<b>{{ settings.toolsAvailable ? '已检测到' : '未检测到' }}</b></span>
        </div>
        <label for="registry">内网 npm 镜像地址</label>
        <input id="registry" v-model.trim="form.registry" required type="url" maxlength="512" placeholder="请输入内网 HTTP 或 HTTPS 地址" :disabled="busy" />
        <p>npm、Yarn 和 pnpm 共用该地址。认证信息由服务器配置，请勿填写账号或令牌。</p>
      </section>
      <section class="editor-panel">
        <h2>依赖安装与重试</h2>
        <p v-if="settings.strict">严格模式保留锁文件。按需安装和旧版依赖兼容仅在服务器启用兼容模式后生效。</p>
        <div class="setting-row">
          <div><b>按需安装</b><p>独立 npm 工程只安装组件引用的依赖。工作区与复杂工程保留原依赖清单。</p></div>
          <el-switch v-model="form.onDemand" aria-label="按需安装" :disabled="busy || settings.strict" />
        </div>
        <div class="setting-row">
          <div><b>兼容旧版 npm 依赖</b><p>使用 legacy-peer-deps 处理旧工程的同级依赖冲突。若缺少必要的同级依赖，请关闭此项重试。</p></div>
          <el-switch v-model="form.legacyPeerDeps" aria-label="兼容旧版 npm 依赖" :disabled="busy || settings.strict" />
        </div>
        <div class="setting-row">
          <div><b>Vue 第三方依赖上限</b><p>同一包的多个子路径只计一次，预览包总大小仍受服务器限制。</p></div>
          <el-input-number v-model="form.maxPackages" :min="1" :max="32" :precision="0" aria-label="Vue 第三方依赖上限" :disabled="busy" />
        </div>
        <div class="setting-row">
          <div><b>安装失败缓存时间（分钟）</b><p>同一构建环境在此期间复用相同的失败结果，填 0 可关闭。清除后需重新解析。</p></div>
          <el-input-number v-model="form.failureMinutes" :min="0" :max="30" :precision="0" aria-label="安装失败缓存时间" :disabled="busy" />
        </div>
      </section>
      <footer>
        <button type="button" class="secondary-button" :disabled="busy" @click="run('retry')"><IconRefresh :size="16" />清除失败缓存</button>
        <button class="primary-button" :disabled="busy || !dirty || form.maxPackages == null || form.failureMinutes == null"><IconCheck :size="16" />保存设置</button>
      </footer>
    </form>
    <p v-else-if="busy">正在读取预览设置…</p>
  </div>
</template>

<style scoped>
.preview-settings { max-width: 1080px; }
section { padding: 22px 24px; margin-bottom: 16px; }
h2, footer, .setting-row { display:flex; align-items:center; gap:12px; }
h2 { color: var(--text-strong); font-size: 17px; margin-bottom: 14px; }
p { font-size: 13px; line-height: 1.7; color: var(--text-muted); margin: 5px 0 0; }
label, b { color: var(--text-strong); font-size: 14px; font-weight: 600; }
.environment { display:grid; grid-template-columns: repeat(4,1fr); gap:16px; padding:16px; background:var(--surface-subtle); border-radius:10px; margin-bottom:20px; color:var(--text-muted); font-size:13px; }
.environment b { display:block; margin-top:6px; }
input { display:block; margin-top:8px; width:100%; height:42px; padding:0 12px; background:var(--surface); color:var(--text-strong); border:1px solid var(--line); border-radius:8px; }
.setting-row { justify-content: space-between; padding: 14px 0; border-top: 1px solid var(--line); }
.setting-row > :last-child { flex-shrink:0; }
footer { justify-content:flex-end; flex-wrap:wrap; }
@media(max-width: 700px) {
  .environment { grid-template-columns: repeat(2,1fr); }
  .setting-row { align-items: flex-start; flex-direction:column; }
}
</style>
